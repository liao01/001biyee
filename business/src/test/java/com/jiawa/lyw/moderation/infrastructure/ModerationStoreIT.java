package com.jiawa.lyw.moderation.infrastructure;

import com.fasterxml.jackson.databind.json.JsonMapper;
import com.jiawa.lyw.moderation.application.ContentRiskService;
import com.jiawa.lyw.moderation.application.ModerationReviewService;
import com.jiawa.lyw.moderation.application.ModerationSubmissionService;
import com.jiawa.lyw.support.MySqlIntegrationDatabase;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class ModerationStoreIT {
    @Test
    void itineraryRestorationCountsOnlyTransitionsAfterFirstPublication() {
        try (var database = new MySqlIntegrationDatabase()) {
            var jdbc = new JdbcTemplate(new DriverManagerDataSource(database.jdbcUrl(), database.username(), database.password()));
            jdbc.update("INSERT INTO member(id,name) VALUES(42,'测试数据-审核作者')");
            jdbc.update("INSERT INTO `user`(id,login_name,password) VALUES(7,'测试数据-审核员','test')");
            var store = new ModerationStore(jdbc, JsonMapper.builder().build());
            var candidate = new ContentRiskService.Candidate(UUID.randomUUID(), 42, ContentRiskService.Kind.ITINERARY, "测试", "测试内容");
            var entry = new ModerationReviewService.Case(candidate, "1", 1, "{}", ModerationReviewService.State.PENDING);
            store.insert(new ModerationSubmissionService.Submission(entry, new ContentRiskService.Assessment(candidate, ContentRiskService.Risk.HIGH, "风险", "证据"), java.time.Instant.now()));
            store.record(new ModerationReviewService.Decision(UUID.randomUUID(), candidate.id(), 7, ModerationReviewService.Action.RESTRICT, "发布前限制", java.time.Instant.now()));
            store.record(new ModerationReviewService.Decision(UUID.randomUUID(), candidate.id(), 7, ModerationReviewService.Action.APPROVE, "首次批准", java.time.Instant.now()));
            store.record(new ModerationReviewService.Decision(UUID.randomUUID(), candidate.id(), 7, ModerationReviewService.Action.RESTRICT, "首次限制", java.time.Instant.now()));
            assertEquals(1, store.itineraryTransitionsAfterFirstPublication(candidate.id()));
            store.record(new ModerationReviewService.Decision(UUID.randomUUID(), candidate.id(), 7, ModerationReviewService.Action.APPROVE, "恢复", java.time.Instant.now()));
            store.record(new ModerationReviewService.Decision(UUID.randomUUID(), candidate.id(), 7, ModerationReviewService.Action.RESTRICT, "再次限制", java.time.Instant.now()));
            assertEquals(3, store.itineraryTransitionsAfterFirstPublication(candidate.id()));
        }
    }
    @Test
    void paginationIsStableAndRejectsInvalidOrCrossStateCursors() {
        try (var database = new MySqlIntegrationDatabase()) {
            var jdbc = new JdbcTemplate(new DriverManagerDataSource(database.jdbcUrl(), database.username(), database.password()));
            jdbc.update("INSERT INTO member(id,name) VALUES(42,'测试数据-审核作者')");
            var store = new ModerationStore(jdbc, JsonMapper.builder().build());
            var start = java.time.Instant.parse("2026-12-02T00:00:00Z");
            var expected = new java.util.ArrayList<UUID>();
            for (int i = 0; i < 3; i++) {
                var candidate = new ContentRiskService.Candidate(UUID.randomUUID(), 42, ContentRiskService.Kind.COMMENT, "", "测试正文");
                expected.add(candidate.id());
                var entry = new ModerationReviewService.Case(candidate, Integer.toString(i), 0, "{}", ModerationReviewService.State.PENDING);
                store.insert(new ModerationSubmissionService.Submission(entry, new ContentRiskService.Assessment(candidate, ContentRiskService.Risk.UNKNOWN, "待审核", ""), start));
            }
            expected.sort(java.util.Comparator.comparing(UUID::toString));
            var first = store.page(ModerationReviewService.State.PENDING, 1, null, s -> s.reviewCase().candidate().id());
            assertEquals(expected.get(0), first.items().get(0)); assertNotNull(first.nextCursor());
            var added = new ContentRiskService.Candidate(UUID.randomUUID(), 42, ContentRiskService.Kind.COMMENT, "", "新增");
            expected.add(added.id());
            store.insert(new ModerationSubmissionService.Submission(new ModerationReviewService.Case(added, "4", 0, "{}", ModerationReviewService.State.PENDING), new ContentRiskService.Assessment(added, ContentRiskService.Risk.UNKNOWN, "待审核", ""), start.plusMillis(4)));
            var seen = new java.util.ArrayList<>(first.items());
            String cursor = first.nextCursor();
            int pages = 0;
            while (cursor != null) {
                assertTrue(++pages <= 5, "分页游标未前进");
                var page = store.page(ModerationReviewService.State.PENDING, 1, cursor, s -> s.reviewCase().candidate().id());
                seen.addAll(page.items()); cursor = page.nextCursor();
            }
            assertEquals(expected, seen);
            assertThrows(IllegalArgumentException.class, () -> store.page(ModerationReviewService.State.RESTRICTED, 1, first.nextCursor(), s -> s));
            assertThrows(IllegalArgumentException.class, () -> store.page(ModerationReviewService.State.PENDING, 1, "invalid!", s -> s));
        }
    }
    @Test
    void queueStreamsProjectionAndCommentRestrictionsMatchExactVersion() {
        try (var database = new MySqlIntegrationDatabase()) {
            var jdbc = new JdbcTemplate(new DriverManagerDataSource(database.jdbcUrl(), database.username(), database.password()));
            jdbc.update("INSERT INTO member(id,name) VALUES(42,'测试数据-审核作者')");
            jdbc.update("INSERT INTO `user`(id,login_name,password) VALUES(7,'测试数据-审核员','test')");
            var store = new ModerationStore(jdbc, JsonMapper.builder().build());
            var candidate = new ContentRiskService.Candidate(UUID.randomUUID(), 42, ContentRiskService.Kind.COMMENT, "", "原文");
            var entry = new ModerationReviewService.Case(candidate, "44", 3, "{}", ModerationReviewService.State.PENDING);
            var assessment = new ContentRiskService.Assessment(candidate, ContentRiskService.Risk.UNKNOWN, "人工审核", "");
            store.insert(new ModerationSubmissionService.Submission(entry, assessment, java.time.Instant.now()));
            assertEquals(java.util.List.of("原文"), store.pending(50, item -> item.reviewCase().candidate().content()));
            var competing = new ContentRiskService.Candidate(UUID.randomUUID(), 42, ContentRiskService.Kind.COMMENT, "", "原文");
            var competingCase = new ModerationReviewService.Case(competing, "44", 3, "{}", ModerationReviewService.State.PENDING);
            store.insert(new ModerationSubmissionService.Submission(competingCase, new ContentRiskService.Assessment(competing, ContentRiskService.Risk.UNKNOWN, "人工审核", ""), java.time.Instant.now()));
            store.record(new ModerationReviewService.Decision(UUID.randomUUID(), competing.id(), 7, ModerationReviewService.Action.RESTRICT, "未发布候选限制", java.time.Instant.now()));
            assertTrue(store.hiddenComments(java.util.Map.of("44", new com.jiawa.lyw.moderation.application.ModerationVisibility.CommentVersion("原文", 3))).isEmpty());
            assertFalse(store.wasApproved(candidate.id()));
            store.record(new ModerationReviewService.Decision(UUID.randomUUID(), candidate.id(), 7, ModerationReviewService.Action.APPROVE, "测试批准", java.time.Instant.now()));
            assertTrue(store.wasApproved(candidate.id()));
            jdbc.update("UPDATE content_moderation_case SET state = ? WHERE id = ?", ModerationReviewService.State.RESTRICTED.name(), candidate.id().toString());
            assertTrue(store.hiddenComments(java.util.Map.of("44", new com.jiawa.lyw.moderation.application.ModerationVisibility.CommentVersion("原文", 3))).contains("44"));
            assertTrue(store.hiddenComments(java.util.Map.of("44", new com.jiawa.lyw.moderation.application.ModerationVisibility.CommentVersion("原文", 5))).isEmpty());
            assertTrue(store.hiddenComments(java.util.Map.of("44", new com.jiawa.lyw.moderation.application.ModerationVisibility.CommentVersion("新文", 3))).isEmpty());
            var automatic = new ContentRiskService.Candidate(UUID.randomUUID(), 42, ContentRiskService.Kind.COMMENT, "", "自动发布");
            var automaticCase = new ModerationReviewService.Case(automatic, "45", 0, "{}", ModerationReviewService.State.PASSED);
            store.insert(new ModerationSubmissionService.Submission(automaticCase, new ContentRiskService.Assessment(automatic, ContentRiskService.Risk.LOW, "", ""), java.time.Instant.now()));
            assertTrue(store.wasPublished(automatic.id()));
            store.record(new ModerationReviewService.Decision(UUID.randomUUID(), automatic.id(), 7, ModerationReviewService.Action.RESTRICT, "测试自动发布限制", java.time.Instant.now()));
            assertTrue(store.hiddenComments(java.util.Map.of("45", new com.jiawa.lyw.moderation.application.ModerationVisibility.CommentVersion("自动发布", 0))).contains("45"));
        }
    }
    @Test
    void stalePublicationRollsBackTheDecisionAndKeepsTheCandidatePending() {
        try (var database = new MySqlIntegrationDatabase()) {
            var source = new DriverManagerDataSource(database.jdbcUrl(), database.username(), database.password());
            var jdbc = new JdbcTemplate(source);
            jdbc.update("INSERT INTO member(id,name) VALUES(42,'测试数据-审核作者')");
            jdbc.update("INSERT INTO `user`(id,login_name,password) VALUES(7,'测试数据-审核员','test')");
            var transactions = new TransactionTemplate(new DataSourceTransactionManager(source));
            var store = new ModerationStore(jdbc, JsonMapper.builder().build());
            var submissions = new ModerationSubmissionService(store,
                    candidate -> new ContentRiskService.ProviderResult(ContentRiskService.Risk.HIGH, "需要复核", "测试数据"),
                    (reviewed, action, permit) -> fail("高风险候选不能立即发布"), Clock.systemUTC());
            var candidate = new ContentRiskService.Candidate(UUID.randomUUID(), 42, ContentRiskService.Kind.ITINERARY,
                    "测试行程", "测试数据");
            var request = new ModerationReviewService.Case(candidate, "100", 3, "测试发布命令", ModerationReviewService.State.PENDING);
            transactions.executeWithoutResult(status -> submissions.submit(request));
            var review = new ModerationReviewService(store, (entry, action, permit) -> { throw new IllegalStateException("版本已变更"); }, Clock.systemUTC());

            assertThrows(IllegalStateException.class, () -> transactions.executeWithoutResult(status ->
                    review.decide(7, UUID.randomUUID(), candidate.id(), ModerationReviewService.Action.APPROVE, "人工批准")));
            assertEquals(ModerationReviewService.State.PENDING, store.find(candidate.id()).orElseThrow().reviewCase().state());
            assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM content_moderation_decision WHERE case_id = ?", Integer.class,
                    candidate.id().toString()));
        }
    }
}
