package com.jiawa.lyw.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jiawa.lyw.identity.application.MemberPublicationAuthorization;
import com.jiawa.lyw.mapper.CommentMapper;
import com.jiawa.lyw.mapper.CommentMapperCust;
import com.jiawa.lyw.moderation.application.ModerationReviewService;
import com.jiawa.lyw.moderation.application.ModerationVisibility;
import com.jiawa.lyw.moderation.infrastructure.ModerationConfiguration;
import com.jiawa.lyw.support.MySqlIntegrationDatabase;
import org.apache.ibatis.session.SqlSessionFactory;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mybatis.spring.SqlSessionFactoryBean;
import org.mybatis.spring.SqlSessionTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;
import org.springframework.transaction.annotation.EnableTransactionManagement;

import javax.sql.DataSource;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = CommentModerationMySqlIT.Config.class)
class CommentModerationMySqlIT {
    private static final MySqlIntegrationDatabase DATABASE = new MySqlIntegrationDatabase();
    @Autowired CommentModerationService comments;
    @Autowired ModerationReviewService review;
    @Autowired ModerationVisibility visibility;
    @Autowired JdbcTemplate jdbc;

    @AfterAll static void cleanup() { DATABASE.close(); }

    @Test
    void pendingApprovalRevisionAndRestrictionUseExactVersion() {
        jdbc.update("INSERT INTO member (id,email,email_verified_at,password_hash,password_algorithm,account_status,password,name) VALUES (42,'comment-29@example.invalid',CURRENT_TIMESTAMP(3),'test','LEGACY_DOUBLE_MD5','ACTIVE','test','测试数据-评论作者')");
        jdbc.update("INSERT INTO `user` (id,login_name,password) VALUES (7,'test-comment-admin','test')");
        jdbc.update("INSERT INTO post(id,user_id,title,content,status) VALUES(70,42,'测试数据-帖子','正文','1')");
        UUID create = UUID.randomUUID();
        var pending = comments.submit(42, create, null, 70L, "测试数据-原评论");
        assertTrue(pending.pendingReview());
        var concurrentId = UUID.randomUUID();
        var executor = java.util.concurrent.Executors.newFixedThreadPool(2);
        try {
            var start = new java.util.concurrent.CountDownLatch(1);
            java.util.concurrent.Callable<CommentModerationService.Outcome> request = () -> {
                start.await(); return comments.submit(42, concurrentId, null, 70L, "测试数据-并发评论");
            };
            var first = executor.submit(request); var second = executor.submit(request); start.countDown();
            assertEquals(concurrentId, first.get().reviewId());
            assertEquals(concurrentId, second.get().reviewId());
            assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM content_moderation_case WHERE id=?", Integer.class, concurrentId.toString()));
        } catch (Exception error) { throw new AssertionError(error); }
        finally { executor.shutdownNow(); }
        assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM comment", Integer.class));
        review.decide(7, UUID.randomUUID(), create, ModerationReviewService.Action.APPROVE, "测试数据-批准");
        long commentId = jdbc.queryForObject("SELECT id FROM comment WHERE post_id=70", Long.class);
        UUID edit = UUID.randomUUID();
        assertTrue(comments.submit(42, edit, commentId, null, "测试数据-待审修改").pendingReview());
        assertEquals("测试数据-原评论", jdbc.queryForObject("SELECT content FROM comment WHERE id=?", String.class, commentId));
        review.decide(7, UUID.randomUUID(), edit, ModerationReviewService.Action.APPROVE, "测试数据-批准");
        assertEquals(1L, jdbc.queryForObject("SELECT moderation_version FROM comment WHERE id=?", Long.class, commentId));
        review.decide(7, UUID.randomUUID(), edit, ModerationReviewService.Action.RESTRICT, "测试数据-限制");
        assertTrue(visibility.hiddenComments(Map.of(Long.toString(commentId), new ModerationVisibility.CommentVersion("测试数据-待审修改", 1))).contains(Long.toString(commentId)));
        review.decide(7, UUID.randomUUID(), edit, ModerationReviewService.Action.APPROVE, "测试数据-恢复");
        assertTrue(visibility.hiddenComments(Map.of(Long.toString(commentId), new ModerationVisibility.CommentVersion("测试数据-待审修改", 1))).isEmpty());
        UUID stale = UUID.randomUUID();
        assertTrue(comments.submit(42, stale, commentId, null, "测试数据-过期候选").pendingReview());
        jdbc.update("UPDATE comment SET content='测试数据-中间修改', moderation_version=moderation_version+1 WHERE id=?", commentId);
        jdbc.update("UPDATE comment SET content='测试数据-待审修改', moderation_version=moderation_version+1 WHERE id=?", commentId);
        assertThrows(IllegalStateException.class, () -> review.decide(7, UUID.randomUUID(), stale, ModerationReviewService.Action.APPROVE, "测试数据-过期"));
        assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM content_moderation_decision WHERE case_id=?", Integer.class, stale.toString()));
        UUID current = UUID.randomUUID();
        assertTrue(comments.submit(42, current, commentId, null, "测试数据-最终评论").pendingReview());
        review.decide(7, UUID.randomUUID(), current, ModerationReviewService.Action.APPROVE, "测试数据-批准");
        long version = jdbc.queryForObject("SELECT moderation_version FROM comment WHERE id=?", Long.class, commentId);
        UUID queuedEdit = UUID.randomUUID();
        assertTrue(comments.submit(42, queuedEdit, commentId, null, "测试数据-删除前已送审").pendingReview());
        jdbc.update("INSERT INTO comment(id,post_id,user_id,parent_id,content,moderation_version) VALUES(999,70,42,?,'测试数据-回复',0)", commentId);
        review.decide(7, UUID.randomUUID(), current, ModerationReviewService.Action.DELETE, "测试数据-删除");
        assertEquals(2, jdbc.queryForObject("SELECT COUNT(*) FROM comment WHERE id IN (?,999)", Integer.class, commentId));
        assertTrue(visibility.hiddenComments(Map.of(Long.toString(commentId), new ModerationVisibility.CommentVersion("测试数据-最终评论", version))).contains(Long.toString(commentId)));
        assertThrows(IllegalStateException.class, () -> comments.submit(42, UUID.randomUUID(), commentId, null, "测试数据-绕过删除"));

        UUID secondCreate = UUID.randomUUID();
        assertTrue(comments.submit(42, secondCreate, null, 70L, "测试数据-并行初稿").pendingReview());
        review.decide(7, UUID.randomUUID(), secondCreate, ModerationReviewService.Action.APPROVE, "测试数据-批准");
        long secondId = jdbc.queryForObject("SELECT id FROM comment WHERE content='测试数据-并行初稿'", Long.class);
        UUID published = UUID.randomUUID(); UUID neverPublished = UUID.randomUUID();
        assertTrue(comments.submit(42, published, secondId, null, "测试数据-相同候选").pendingReview());
        assertTrue(comments.submit(42, neverPublished, secondId, null, "测试数据-相同候选").pendingReview());
        review.decide(7, UUID.randomUUID(), neverPublished, ModerationReviewService.Action.RESTRICT, "测试数据-拒绝候选");
        review.decide(7, UUID.randomUUID(), published, ModerationReviewService.Action.APPROVE, "测试数据-批准候选");
        assertTrue(visibility.hiddenComments(Map.of(Long.toString(secondId), new ModerationVisibility.CommentVersion("测试数据-相同候选", 1))).isEmpty());
        assertEquals("测试数据-相同候选", comments.submit(42, published, secondId, null, "测试数据-相同候选").comment().getCommentContent());
        assertAll("已删除评论不能重放或以待审编辑重新公开，失效候选仍可结案",
                () -> assertThrows(IllegalStateException.class, () -> comments.submit(42, create, null, 70L, "测试数据-原评论")),
                () -> assertThrows(IllegalStateException.class, () -> review.decide(7, UUID.randomUUID(), queuedEdit, ModerationReviewService.Action.APPROVE, "测试数据-已删")),
                () -> review.decide(7, UUID.randomUUID(), stale, ModerationReviewService.Action.RESTRICT, "测试数据-限制过期编辑"),
                () -> review.decide(7, UUID.randomUUID(), neverPublished, ModerationReviewService.Action.DELETE, "测试数据-移除未发布修改"));
        assertTrue(visibility.hiddenComments(Map.of(Long.toString(secondId), new ModerationVisibility.CommentVersion("测试数据-相同候选", 1))).isEmpty());
        jdbc.update("UPDATE post SET status=? WHERE id=70", com.jiawa.lyw.enums.PostStatusEnum.DELETE.getCode());
        assertThrows(IllegalStateException.class, () -> comments.submit(42, published, secondId, null, "测试数据-相同候选"));
        review.decide(7, UUID.randomUUID(), stale, ModerationReviewService.Action.DELETE, "测试数据-帖子已删除");
        review.decide(7, UUID.randomUUID(), concurrentId, ModerationReviewService.Action.DELETE, "测试数据-移除待审评论");
    }

    @Configuration
    @EnableTransactionManagement(proxyTargetClass = true)
    @Import({ModerationConfiguration.class, CommentModerationService.class})
    static class Config {
        @Bean DataSource dataSource() { return new DriverManagerDataSource(DATABASE.jdbcUrl(), DATABASE.username(), DATABASE.password()); }
        @Bean JdbcTemplate jdbcTemplate(DataSource source) { return new JdbcTemplate(source); }
        @Bean DataSourceTransactionManager transactionManager(DataSource source) { return new DataSourceTransactionManager(source); }
        @Bean ObjectMapper objectMapper() { return new ObjectMapper(); }
        @Bean MemberPublicationAuthorization authorization() { return ignored -> { }; }
        @Bean SqlSessionFactory sqlSessionFactory(DataSource source) throws Exception {
            var factory = new SqlSessionFactoryBean(); factory.setDataSource(source);
            factory.setMapperLocations(new PathMatchingResourcePatternResolver().getResources("classpath*:mapper/**/*.xml"));
            return factory.getObject();
        }
        @Bean CommentMapper commentMapper(SqlSessionFactory factory) { return new SqlSessionTemplate(factory).getMapper(CommentMapper.class); }
        @Bean CommentMapperCust commentMapperCust(SqlSessionFactory factory) { return new SqlSessionTemplate(factory).getMapper(CommentMapperCust.class); }
    }
}
