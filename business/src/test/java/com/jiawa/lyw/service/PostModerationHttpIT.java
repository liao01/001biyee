package com.jiawa.lyw.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jiawa.lyw.config.StorageProperties;
import com.jiawa.lyw.context.LoginMemberContext;
import com.jiawa.lyw.controller.web.PostMediaController;
import com.jiawa.lyw.controller.web.PostController;
import com.jiawa.lyw.moderation.api.ModerationAdminController;
import com.jiawa.lyw.identity.application.MemberPublicationAuthorization;
import com.jiawa.lyw.moderation.application.ContentRiskService;
import com.jiawa.lyw.moderation.application.ModerationReviewService;
import com.jiawa.lyw.moderation.infrastructure.ModerationConfiguration;
import com.jiawa.lyw.req.PostReq;
import com.jiawa.lyw.resp.MemberLoginResp;
import com.jiawa.lyw.support.MySqlIntegrationDatabase;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mybatis.spring.SqlSessionFactoryBean;
import org.mybatis.spring.annotation.MapperScan;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.*;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.*;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import org.springframework.transaction.support.TransactionTemplate;
import javax.sql.DataSource;
import java.nio.file.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = PostModerationHttpIT.Config.class)
class PostModerationHttpIT {
    static final MySqlIntegrationDatabase DB = new MySqlIntegrationDatabase();
    static final Path UPLOADS = tempDir();
    static volatile boolean active = true;
    @Autowired PostModerationService posts;
    @Autowired PostService community;
    @Autowired ModerationReviewService review;
    @Autowired com.jiawa.lyw.moderation.application.GovernanceService governance;
    @Autowired PostMediaController media;
    @Autowired PostController controller;
    @Autowired ModerationAdminController admin;
    @Autowired ObjectMapper json;
    @Autowired DataSource source;
    JdbcTemplate jdbc;

    @BeforeEach void init() {
        active = true;
        jdbc = new JdbcTemplate(source);
        jdbc.update("INSERT INTO member(id,name) VALUES(42,'测试数据-#29作者')");
        jdbc.update("INSERT INTO `user`(id,login_name,password) VALUES(7,'测试数据-#29管理员','test')");
        var member = new MemberLoginResp(); member.setId(42L); LoginMemberContext.setMember(member);
    }
    @AfterEach void removeContext() { LoginMemberContext.removeMember(); }
    @AfterAll static void close() throws Exception {
        try { DB.close(); }
        finally {
            List<Path> paths;
            try (var walk = Files.walk(UPLOADS)) { paths = walk.sorted(Comparator.reverseOrder()).toList(); }
            for (Path path : paths) Files.deleteIfExists(path);
        }
    }

    @Test void pendingApprovalRestrictionAndRollbackRemainTransactional() throws Exception {
        var first = request();
        var mvc = org.springframework.test.web.servlet.setup.MockMvcBuilders.standaloneSetup(controller).build();
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/web/post/post-save")
                        .contentType(org.springframework.http.MediaType.APPLICATION_JSON).content(json.writeValueAsString(first)))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isAccepted())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.content.pendingReview").value(true));
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM post WHERE user_id=42", Integer.class));
        try (var files = Files.list(UPLOADS)) { assertEquals(0, files.count()); }
        var command = UUID.randomUUID();
        review.decide(7, command, first.getCommandId(), ModerationReviewService.Action.APPROVE, "测试批准");
        review.decide(7, command, first.getCommandId(), ModerationReviewService.Action.APPROVE, "测试批准");
        assertHistoricalList(first.getCommandId(), ModerationReviewService.State.APPROVED);
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM post WHERE user_id=42", Integer.class));
        String url = jdbc.queryForObject("SELECT image_url FROM post_image LIMIT 1", String.class);
        String name = url.substring(url.lastIndexOf('/') + 1);
        assertEquals(200, media.image(name).getStatusCode().value());
        assertReplayVisibility(mvc, first, true);
        jdbc.update("INSERT INTO member(id,name) VALUES(84,'测试数据-举报者')");
        var report=UUID.randomUUID();
        governance.report(84,report,com.jiawa.lyw.moderation.application.ReportSource.Surface.POST,
                Long.toString(first.getCommandId().getMostSignificantBits() & Long.MAX_VALUE),"测试数据-图片举报");
        assertEquals(1,governance.evidence(report,7).imageCount());
        assertEquals("image/png",governance.attachment(report,0).mediaType());
        review.decide(7, UUID.randomUUID(), first.getCommandId(), ModerationReviewService.Action.RESTRICT, "测试限制");
        assertEquals(404, media.image(name).getStatusCode().value());
        assertReplayVisibility(mvc, first, false);
        review.decide(7, UUID.randomUUID(), first.getCommandId(), ModerationReviewService.Action.APPROVE, "测试恢复");
        assertEquals(200, media.image(name).getStatusCode().value());

        var rollback = request(); posts.submit(rollback);
        long countBefore;
        try (var files = Files.list(UPLOADS)) { countBefore = files.count(); }
        assertThrows(IllegalStateException.class, () -> new TransactionTemplate(new DataSourceTransactionManager(source)).executeWithoutResult(status -> {
            review.decide(7, UUID.randomUUID(), rollback.getCommandId(), ModerationReviewService.Action.APPROVE, "测试回滚");
            String stagedUrl = jdbc.queryForObject("SELECT image_url FROM post_image WHERE post_id=?", String.class,
                    rollback.getCommandId().getMostSignificantBits() & Long.MAX_VALUE);
            String stagedName = stagedUrl.substring(stagedUrl.lastIndexOf('/') + 1);
            assertEquals(404, java.util.concurrent.CompletableFuture.supplyAsync(() -> media.image(stagedName).getStatusCode().value()).join());
            throw new IllegalStateException("强制回滚");
        }));
        try (var files = Files.list(UPLOADS)) { assertEquals(countBefore, files.count()); }
        assertEquals("PENDING", jdbc.queryForObject("SELECT state FROM content_moderation_case WHERE id=?", String.class, rollback.getCommandId().toString()));
        active = false;
        assertThrows(IllegalStateException.class, () -> review.decide(7, UUID.randomUUID(), rollback.getCommandId(), ModerationReviewService.Action.APPROVE, "账户不可用"));
        assertEquals("PENDING", jdbc.queryForObject("SELECT state FROM content_moderation_case WHERE id=?", String.class, rollback.getCommandId().toString()));

        active = true;
        var restrictedBeforePublication = request(); posts.submit(restrictedBeforePublication);
        review.decide(7, UUID.randomUUID(), restrictedBeforePublication.getCommandId(), ModerationReviewService.Action.RESTRICT, "先限制");
        review.decide(7, UUID.randomUUID(), restrictedBeforePublication.getCommandId(), ModerationReviewService.Action.APPROVE, "之后批准");
        assertEquals("APPROVED", jdbc.queryForObject("SELECT state FROM content_moderation_case WHERE id=?", String.class, restrictedBeforePublication.getCommandId().toString()));
        review.decide(7, UUID.randomUUID(), restrictedBeforePublication.getCommandId(), ModerationReviewService.Action.DELETE, "测试删除");
        assertHistoricalList(restrictedBeforePublication.getCommandId(), ModerationReviewService.State.DELETED);
        assertReplayVisibility(mvc, restrictedBeforePublication, false);
        // 常规审核不能批准已删除内容；只有申诉复核撤销删除时恢复原帖子。
        assertThrows(IllegalStateException.class, () -> review.decide(7, UUID.randomUUID(), restrictedBeforePublication.getCommandId(), ModerationReviewService.Action.APPROVE, "常规审核不能恢复"));
        review.restoreDeleted(7, UUID.randomUUID(), restrictedBeforePublication.getCommandId(), "申诉撤销删除");
        assertEquals("APPROVED", jdbc.queryForObject("SELECT state FROM content_moderation_case WHERE id=?", String.class, restrictedBeforePublication.getCommandId().toString()));
        assertEquals("1", jdbc.queryForObject("SELECT status FROM post WHERE id=?", String.class,
                restrictedBeforePublication.getCommandId().getMostSignificantBits() & Long.MAX_VALUE));
        assertReplayVisibility(mvc, restrictedBeforePublication, true);

        var collision = request(); posts.submit(collision);
        long collisionId = collision.getCommandId().getMostSignificantBits() & Long.MAX_VALUE;
        jdbc.update("INSERT INTO post(id,user_id,title,content,status,category_code) VALUES (?,?,?,?,?,?)", collisionId, 42, collision.getTitle(), collision.getContent(), "1", collision.getCategoryCode());
        assertThrows(IllegalStateException.class, () -> review.decide(7, UUID.randomUUID(), collision.getCommandId(), ModerationReviewService.Action.APPROVE, "碰撞不得批准"));
        assertEquals("PENDING", jdbc.queryForObject("SELECT state FROM content_moderation_case WHERE id=?", String.class, collision.getCommandId().toString()));

        var crossCandidate = request();
        crossCandidate.setCommandId(new UUID(first.getCommandId().getMostSignificantBits(), first.getCommandId().getLeastSignificantBits() ^ 1));
        posts.submit(crossCandidate);
        assertThrows(IllegalStateException.class, () -> review.decide(7, UUID.randomUUID(), crossCandidate.getCommandId(), ModerationReviewService.Action.APPROVE, "不能复用其他候选帖子"));

        var neverPublished = request();
        posts.submit(neverPublished);
        for (var rejected : List.of(neverPublished, crossCandidate)) {
            var caseId = rejected.getCommandId();
            review.decide(7, UUID.randomUUID(), caseId, ModerationReviewService.Action.RESTRICT, "限制未发布候选");
            review.decide(7, UUID.randomUUID(), caseId, ModerationReviewService.Action.DELETE, "删除未发布候选");
            assertEquals("DELETED", jdbc.queryForObject("SELECT state FROM content_moderation_case WHERE id=?", String.class, caseId.toString()));
            assertThrows(IllegalStateException.class, () -> review.decide(7, UUID.randomUUID(), caseId, ModerationReviewService.Action.APPROVE, "删除后禁止批准"));
        }
        assertEquals(200, media.image(name).getStatusCode().value(), "不能删除共用目标编号的其他候选已发布图片");
        assertReplayVisibility(mvc, crossCandidate, false);
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM post WHERE id=?", Integer.class,
                neverPublished.getCommandId().getMostSignificantBits() & Long.MAX_VALUE));

        review.decide(7, UUID.randomUUID(), first.getCommandId(), ModerationReviewService.Action.RESTRICT, "再次限制");
        long firstId = first.getCommandId().getMostSignificantBits() & Long.MAX_VALUE;
        jdbc.update("DELETE FROM post_image WHERE post_id=?", firstId);
        jdbc.update("DELETE FROM post WHERE id=?", firstId);
        assertThrows(IllegalStateException.class, () -> review.decide(7, UUID.randomUUID(), first.getCommandId(), ModerationReviewService.Action.APPROVE, "已删除不能重建"));

        var withdrawn = request();
        posts.submit(withdrawn);
        review.decide(7, UUID.randomUUID(), withdrawn.getCommandId(), ModerationReviewService.Action.APPROVE, "批准后作者自行删除");
        var deletion = new com.jiawa.lyw.req.DelPostReq();
        deletion.setPostId(withdrawn.getCommandId().getMostSignificantBits() & Long.MAX_VALUE);
        assertTrue(community.del(deletion));
        assertReplayVisibility(mvc, withdrawn, false);
    }

    private void assertReplayVisibility(org.springframework.test.web.servlet.MockMvc mvc, PostReq request, boolean visible) throws Exception {
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/web/post/post-save")
                        .contentType(org.springframework.http.MediaType.APPLICATION_JSON).content(json.writeValueAsString(request)))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isOk())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.content.pendingReview").value(false))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.content.publiclyVisible").value(visible));
    }

    private PostReq request() throws Exception {
        var image = new java.awt.image.BufferedImage(1, 1, java.awt.image.BufferedImage.TYPE_INT_RGB);
        var bytes = new java.io.ByteArrayOutputStream(); javax.imageio.ImageIO.write(image, "png", bytes);
        var picture = new PostReq.PostImage(); picture.setImageUrl("data:image/png;base64," + Base64.getEncoder().encodeToString(bytes.toByteArray())); picture.setSeq(0);
        var request = new PostReq(); request.setCommandId(UUID.randomUUID()); request.setTitle("测试数据-帖子"); request.setContent("测试数据-正文");
        request.setCategoryCode(jdbc.queryForObject("SELECT code FROM post_category WHERE enabled=1 LIMIT 1", String.class)); request.setImages(List.of(picture)); return request;
    }
    private void assertHistoricalList(UUID id, ModerationReviewService.State state) throws Exception {
        new com.jiawa.lyw.Util.JwtUtil("moderation-test-signing-secret-at-least-32-bytes");
        var token = com.jiawa.lyw.Util.JwtUtil.createLoginToken(Map.of("id", 7L, "LoginName", "测试审核员"));
        var mvc = org.springframework.test.web.servlet.setup.MockMvcBuilders.standaloneSetup(admin)
                .addInterceptors(new com.jiawa.lyw.interceptor.AdminLoginInterceptor()).build();
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/admin/moderation/cases").param("state", state.name()).header("token", token))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isOk())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.content.items[0].id").value(id.toString()))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.content.items[0].attachmentCount").value(1))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.content.items[0].attachmentsAvailable").value(false));
    }
    private static Path tempDir() { try { return Files.createTempDirectory("lyw-issue29-media-test-").toAbsolutePath().normalize(); } catch (Exception e) { throw new IllegalStateException(e); } }

    @Configuration @EnableTransactionManagement(proxyTargetClass=true) @MapperScan("com.jiawa.lyw.mapper")
    @Import({ModerationConfiguration.class, PostService.class, PostModerationService.class, PostCategoryService.class, PostMediaController.class, PublicPostImages.class, PostController.class, ModerationAdminController.class,
            com.jiawa.lyw.moderation.application.GovernanceService.class,
            com.jiawa.lyw.moderation.infrastructure.GovernanceStore.class,CommunityReportSource.class})
    static class Config {
        @Bean java.time.Clock clock() { return java.time.Clock.systemUTC(); }
        @Bean com.jiawa.lyw.travelogue.application.PublishedTravelogueCommand links() { return id -> Optional.empty(); }
        @Bean DataSource dataSource() { return new DriverManagerDataSource(DB.jdbcUrl(), DB.username(), DB.password()); }
        @Bean SqlSessionFactoryBean sqlSessionFactory(DataSource ds) throws Exception { var f=new SqlSessionFactoryBean(); f.setDataSource(ds); f.setMapperLocations(new PathMatchingResourcePatternResolver().getResources("classpath*:mapper/**/*.xml")); var c=new org.apache.ibatis.session.Configuration(); c.setMapUnderscoreToCamelCase(true); f.setConfiguration(c); return f; }
        @Bean DataSourceTransactionManager transactionManager(DataSource ds) { return new DataSourceTransactionManager(ds); }
        @Bean JdbcTemplate jdbcTemplate(DataSource ds) { return new JdbcTemplate(ds); }
        @Bean ObjectMapper objectMapper() { return new ObjectMapper().findAndRegisterModules(); }
        @Bean StorageProperties storage() { var s = new StorageProperties(); s.setUploadDir(UPLOADS); return s; }
        @Bean MemberPublicationAuthorization publicationAuthorization() { return id -> { if (!active) throw new IllegalStateException("测试账户已禁用"); }; }
        @Bean @Primary ContentRiskService.Provider riskProvider() { return candidate -> new ContentRiskService.ProviderResult(ContentRiskService.Risk.LOW, "", ""); }
        @Bean org.springframework.data.redis.core.StringRedisTemplate stringRedisTemplate() { var redis=mock(org.springframework.data.redis.core.StringRedisTemplate.class); when(redis.opsForValue()).thenReturn(mock(org.springframework.data.redis.core.ValueOperations.class)); return redis; }
        @Bean static org.springframework.beans.factory.config.BeanFactoryPostProcessor unrelatedMocks() {
            return factory -> {
                factory.registerSingleton("userFollowService", mock(UserFollowService.class));
                factory.registerSingleton("postDetailService", mock(PostDetailService.class));
            };
        }
    }
}
