package com.jiawa.lyw.controller.web;

import com.jiawa.lyw.config.SpringMvcConfig;
import com.jiawa.lyw.config.StorageProperties;
import com.jiawa.lyw.identity.infrastructure.IdentityConfiguration;
import com.jiawa.lyw.identity.infrastructure.IdentityMailGateway;
import com.jiawa.lyw.identity.infrastructure.JwtAccessTokenService;
import com.jiawa.lyw.interceptor.AdminLoginInterceptor;
import com.jiawa.lyw.interceptor.LogInterceptor;
import com.jiawa.lyw.interceptor.WebLoginInterceptor;
import com.jiawa.lyw.mapper.*;
import com.jiawa.lyw.service.*;
import com.jiawa.lyw.support.MySqlIntegrationDatabase;
import org.apache.ibatis.session.SqlSessionFactory;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mybatis.spring.SqlSessionFactoryBean;
import org.mybatis.spring.SqlSessionTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.*;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.test.context.*;
import org.springframework.test.context.junit.jupiter.SpringExtension;
import org.springframework.test.context.web.WebAppConfiguration;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;

import javax.sql.DataSource;
import java.net.URI;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@ExtendWith(SpringExtension.class)
@WebAppConfiguration
@ContextConfiguration(classes = PostDeleteAuthorizationIT.Config.class)
@TestPropertySource(properties = "jwt.secret=integration-test-signing-key-at-least-32-bytes")
class PostDeleteAuthorizationIT {
    private static final MySqlIntegrationDatabase DATABASE = new MySqlIntegrationDatabase();
    private static final List<Long> COMMITTED_EVENTS = new CopyOnWriteArrayList<>();
    @Autowired WebApplicationContext context;
    @Autowired DataSource dataSource;
    @Autowired DataSourceTransactionManager transactionManager;
    @Autowired JwtAccessTokenService tokens;
    @Autowired Clock clock;
    private JdbcTemplate jdbc;
    private MockMvc mvc;

    @BeforeEach void setup() {
        jdbc = new JdbcTemplate(dataSource);
        mvc = MockMvcBuilders.webAppContextSetup(context).build();
        COMMITTED_EVENTS.clear();
        jdbc.update("INSERT INTO member (id, name, account_status, email_verified_at) VALUES (42, 'IT-TEST-POST-DELETE-owner', 'ACTIVE', CURRENT_TIMESTAMP), (84, 'IT-TEST-POST-DELETE-other', 'ACTIVE', CURRENT_TIMESTAMP)");
        jdbc.update("INSERT INTO post (id, user_id, title, status) VALUES (100, 42, 'IT-TEST-POST-DELETE-post', '1')");
    }

    @AfterEach void cleanup() {
        jdbc.update("DELETE FROM post WHERE id = 100 AND title = 'IT-TEST-POST-DELETE-post'");
        jdbc.update("DELETE FROM member WHERE id IN (42, 84) AND name LIKE 'IT-TEST-POST-DELETE-%'");
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM post WHERE id = 100", Integer.class));
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM member WHERE name LIKE 'IT-TEST-POST-DELETE-%'", Integer.class));
    }

    @AfterAll static void closeDatabase() { DATABASE.close(); }

    @Test void authorizationAndCommittedEvent() throws Exception {
        mvc.perform(post("/web/post/post-del").contentType("application/json").content("{\"postId\":100}"))
                .andExpect(status().isUnauthorized());
        delete(84, 100).andExpect(status().isOk()).andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.message").value("帖子不存在或无权操作"));
        delete(84, 999).andExpect(status().isOk()).andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.message").value("帖子不存在或无权操作"));
        assertEquals("1", postStatus());
        assertTrue(COMMITTED_EVENTS.isEmpty());
        delete(42, 100).andExpect(status().isOk()).andExpect(jsonPath("$.success").value(true));
        assertEquals("2", postStatus());
        assertEquals(List.of(100L), COMMITTED_EVENTS);
    }

    @Test void rollbackLeavesPostAndSuppressesAfterCommitEvent() {
        new TransactionTemplate(transactionManager).executeWithoutResult(tx -> {
            try {
                delete(42, 100).andExpect(status().isOk()).andExpect(jsonPath("$.success").value(true));
            } catch (Exception e) { throw new RuntimeException(e); }
            assertEquals("2", postStatus());
            assertTrue(COMMITTED_EVENTS.isEmpty());
            tx.setRollbackOnly();
        });
        assertEquals("1", postStatus());
        assertTrue(COMMITTED_EVENTS.isEmpty());
    }

    private String postStatus() { return jdbc.queryForObject("SELECT status FROM post WHERE id = 100", String.class); }
    private org.springframework.test.web.servlet.ResultActions delete(long memberId, long postId) throws Exception {
        Instant now = clock.instant();
        String token = tokens.issue(memberId, now, now.plusSeconds(600));
        return mvc.perform(post("/web/post/post-del").header("Authorization", "Bearer " + token)
                .contentType("application/json").content("{\"postId\":" + postId + "}"));
    }

    @Configuration @EnableWebMvc @EnableTransactionManagement
    @Import({IdentityConfiguration.class, SpringMvcConfig.class, WebLoginInterceptor.class,
            LogInterceptor.class, AdminLoginInterceptor.class, PostController.class, PostService.class})
    static class Config {
        @Bean Object eventListener() { return new Object() {
            @TransactionalEventListener public void deleted(PublicPostDeleted event) { COMMITTED_EVENTS.add(event.postId()); }
        }; }
        @Bean DataSource dataSource() { return new DriverManagerDataSource(DATABASE.jdbcUrl(), DATABASE.username(), DATABASE.password()); }
        @Bean DataSourceTransactionManager transactionManager(DataSource ds) { return new DataSourceTransactionManager(ds); }
        @Bean SqlSessionFactoryBean sqlSessionFactory(DataSource ds) throws Exception {
            var factory = new SqlSessionFactoryBean();
            factory.setDataSource(ds);
            factory.setMapperLocations(new PathMatchingResourcePatternResolver().getResources("classpath:mapper/identity/*.xml"));
            var configuration = new org.apache.ibatis.session.Configuration();
            configuration.setMapUnderscoreToCamelCase(true);
            configuration.addMapper(PostMapperCust.class);
            factory.setConfiguration(configuration);
            return factory;
        }
        @Bean PostMapperCust postMapperCust(SqlSessionFactory factory) { return new SqlSessionTemplate(factory).getMapper(PostMapperCust.class); }
        @Bean IdentityMailGateway mail() { return new IdentityMailGateway() {
            public void sendVerificationLink(String email, URI link) { }
            public void sendPasswordResetLink(String email, URI link) { }
        }; }
        @Bean PostMapper postMapper() { return mock(PostMapper.class); }
        @Bean PostImageMapper postImageMapper() { return mock(PostImageMapper.class); }
        @Bean tagsMapper tagsMapper() { return mock(tagsMapper.class); }
        @Bean postTagMapper postTagMapper() { return mock(postTagMapper.class); }
        @Bean StorageProperties storageProperties() { return mock(StorageProperties.class); }
        @Bean StringRedisTemplate stringRedisTemplate() { return mock(StringRedisTemplate.class, org.mockito.Mockito.RETURNS_DEEP_STUBS); }
        @Bean static org.springframework.beans.factory.config.BeanFactoryPostProcessor mocks() {
            return factory -> {
                factory.registerSingleton("userFollowService", mock(UserFollowService.class));
                factory.registerSingleton("postCategoryService", mock(PostCategoryService.class));
                factory.registerSingleton("postDetailService", mock(PostDetailService.class));
                factory.registerSingleton("postModerationService", mock(PostModerationService.class));
            };
        }
    }
}
