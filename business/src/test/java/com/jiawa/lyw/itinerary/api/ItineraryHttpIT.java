package com.jiawa.lyw.itinerary.api;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.jiawa.lyw.config.SpringMvcConfig;
import com.jiawa.lyw.interceptor.AdminLoginInterceptor;
import com.jiawa.lyw.interceptor.LogInterceptor;
import com.jiawa.lyw.interceptor.WebLoginInterceptor;
import com.jiawa.lyw.identity.api.IdentityController;
import com.jiawa.lyw.identity.api.IdentityExceptionHandler;
import com.jiawa.lyw.identity.infrastructure.IdentityConfiguration;
import com.jiawa.lyw.identity.infrastructure.IdentityMailGateway;
import com.jiawa.lyw.itinerary.infrastructure.ItineraryConfiguration;
import com.jiawa.lyw.moderation.infrastructure.ModerationConfiguration;
import com.jiawa.lyw.moderation.application.ContentRiskService;
import com.jiawa.lyw.moderation.application.ModerationReviewService;
import com.jiawa.lyw.itinerary.application.ItineraryCommands;
import com.jiawa.lyw.itinerary.application.ItineraryPublicationApplicationService;
import com.jiawa.lyw.itinerary.application.PublicItineraryWithdrawn;
import com.jiawa.lyw.discovery.application.DiscoveryVisibility;
import com.jiawa.lyw.discovery.application.DiscoverySearch;
import com.jiawa.lyw.discovery.application.DiscoveryIndex;
import com.jiawa.lyw.discovery.api.DiscoveryController;
import com.jiawa.lyw.discovery.domain.PublicSearchDocument;
import com.jiawa.lyw.itinerary.application.ItineraryPlaceApplicationService;
import com.jiawa.lyw.itinerary.domain.ItineraryModels;
import com.jiawa.lyw.support.MySqlIntegrationDatabase;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mybatis.spring.SqlSessionFactoryBean;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.junit.jupiter.SpringExtension;
import org.springframework.test.context.web.WebAppConfiguration;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;

import javax.sql.DataSource;
import java.net.URI;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.math.BigDecimal;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ExtendWith(SpringExtension.class)
@WebAppConfiguration
@ContextConfiguration(classes = ItineraryHttpIT.Config.class)
@ActiveProfiles("prod")
@TestPropertySource(properties = {
        "jwt.secret=integration-test-signing-key-at-least-32-bytes",
        "app.public-url=https://travel.example.test/travel",
        "identity.secure-cookie=false"
})
class ItineraryHttpIT {
    private static final MySqlIntegrationDatabase DATABASE = new MySqlIntegrationDatabase();
    private static final String TEST_PREFIX = "IT-TEST-#17-";
    private static volatile java.util.List<PublicSearchDocument> indexedCandidates = java.util.List.of();
    private static volatile ContentRiskService.Risk moderationRisk = ContentRiskService.Risk.LOW;
    private static final java.util.List<UUID> withdrawnEvents = new java.util.concurrent.CopyOnWriteArrayList<>();
    private static final String PLACE_TEST_PREFIX = "IT-TEST-#19-";

    @Autowired
    private WebApplicationContext context;
    @Autowired
    private DataSource dataSource;
    @Autowired
    private ItineraryPlaceApplicationService places;
    @Autowired
    private ItineraryPublicationApplicationService publications;
    @Autowired
    private ModerationReviewService reviewService;
    private MockMvc mvc;
    private JdbcTemplate jdbc;
    private ObjectMapper json;
    private final Set<Long> placeItineraryIds = ConcurrentHashMap.newKeySet();

    @BeforeEach
    void prepareAccounts() {
        moderationRisk = ContentRiskService.Risk.LOW;
        indexedCandidates = java.util.List.of();
        withdrawnEvents.clear();
        mvc = MockMvcBuilders.webAppContextSetup(context).build();
        jdbc = new JdbcTemplate(dataSource);
        json = new ObjectMapper().findAndRegisterModules();
        placeItineraryIds.clear();
        cleanup();
        String legacyHash = "b406cd63d1530b73" + "464838f07947ccca";
        jdbc.update("INSERT INTO member "
                        + "(id, email, email_verified_at, password_hash, password_algorithm, account_status, password, name) "
                        + "VALUES (42, 'owner@example.com', CURRENT_TIMESTAMP(3), ?, 'LEGACY_DOUBLE_MD5', 'ACTIVE', ?, ?), "
                        + "(84, 'other@example.com', CURRENT_TIMESTAMP(3), ?, 'LEGACY_DOUBLE_MD5', 'ACTIVE', ?, ?)",
                legacyHash, legacyHash, TEST_PREFIX + "owner",
                legacyHash, legacyHash, TEST_PREFIX + "other");
    }

    @AfterEach
    void removeBatchAndVerify() {
        cleanupPlaceRows();
        cleanup();
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM itinerary", Integer.class));
        assertEquals(0, jdbc.queryForObject(
                "SELECT COUNT(*) FROM member WHERE name LIKE 'IT-TEST-#17-%'", Integer.class
        ));
        assertEquals(0, jdbc.queryForObject(
                "SELECT COUNT(*) FROM itinerary WHERE title LIKE 'IT-TEST-#19-%'", Integer.class
        ));
    }

    @AfterAll
    static void removeIsolatedDatabase() {
        DATABASE.close();
    }

    @Test
    void authenticatedOwnerCreatesListsAndReadsAStringIdSnapshot() throws Exception {
        mvc.perform(get("/web/itineraries"))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string("Cache-Control", "no-store"));
        String access = login("owner@example.com");
        JsonNode created = performJson(post("/web/itineraries"), access, createBody("00000000-0000-0000-0000-000000000201"))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.content.itineraryId").isString())
                .andExpect(jsonPath("$.content.version").value(1))
                .andReturnJson();
        String itineraryId = created.path("content").path("itineraryId").asText();

        performJson(get("/web/itineraries").param("limit", "20"), access, null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.items[0].id").value(itineraryId))
                .andExpect(jsonPath("$.content.items[0].status").value("DRAFT"))
                .andExpect(jsonPath("$.content.items[0].updatedAt").isString());
        performJson(get("/web/itineraries/{id}", itineraryId), access, null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.id").value(itineraryId))
                .andExpect(jsonPath("$.content.days[0].id").isString())
                .andExpect(jsonPath("$.content.allowedTransitions").isArray())
                .andExpect(jsonPath("$.content.suggestedStatus").doesNotExist());

        String otherAccess = login("other@example.com");
        performJson(get("/web/itineraries/{id}", itineraryId), otherAccess, null)
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.content.errorCode").value("ITINERARY_NOT_FOUND"));
        performJson(get("/web/itineraries/{id}", "999999999"), otherAccess, null)
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.content.errorCode").value("ITINERARY_NOT_FOUND"));
    }

    @Test
    void staleReviewDoesNotReplaceThePreviouslyPublishedPlanOrRecordApproval() throws Exception {
        String owner = login("owner@example.com");
        String itineraryId = create(owner, UUID.randomUUID().toString());
        UUID existing = UUID.randomUUID();
        String publish = """
                {"commandId":"%s","expectedVersion":%d,"payload":{"published":true,"labels":{
                 "title":"%s","destinationNames":["测试数据-杭州"],"itemTitles":[]}}}
                """;
        performJson(put("/web/itineraries/{id}/publication", itineraryId), owner,
                publish.formatted(existing, 1, "测试数据-原公开行程")).andExpect(status().isOk());
        moderationRisk = ContentRiskService.Risk.HIGH;
        UUID pending = UUID.randomUUID();
        performJson(put("/web/itineraries/{id}/publication", itineraryId), owner,
                publish.formatted(pending, 2, "测试数据-待审行程")).andExpect(status().isAccepted());
        performJson(patch("/web/itineraries/{id}", itineraryId), owner, """
                {"commandId":"%s","expectedVersion":2,"payload":{"title":"测试数据-变更后的私人行程"}}
                """.formatted(UUID.randomUUID())).andExpect(status().isOk());
        jdbc.update("INSERT INTO `user`(id,login_name,password) VALUES(7,'IT-TEST-#29-admin','test')");

        org.junit.jupiter.api.Assertions.assertThrows(RuntimeException.class, () -> reviewService.decide(7,
                UUID.randomUUID(), pending, ModerationReviewService.Action.APPROVE, "测试数据：已核对"));

        assertEquals("PENDING", jdbc.queryForObject("SELECT state FROM content_moderation_case WHERE id=?", String.class, pending.toString()));
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM content_moderation_decision WHERE case_id=?", Integer.class, pending.toString()));
        performJson(get("/web/public-itineraries/{id}", existing), null, null)
                .andExpect(status().isOk()).andExpect(jsonPath("$.content.plan.title").value("测试数据-原公开行程"));
    }

    @Test
    void itineraryReportIsBoundToCurrentPublicSnapshot() throws Exception {
        String owner = login("owner@example.com");
        String visitor = login("other@example.com");
        String itineraryId = create(owner, UUID.randomUUID().toString());
        UUID publication = UUID.randomUUID();
        performJson(put("/web/itineraries/{id}/publication", itineraryId), owner, """
                {"commandId":"%s","expectedVersion":1,"payload":{"published":true,"labels":{
                 "title":"测试数据-举报行程","destinationNames":["测试数据-杭州"],"itemTitles":[]}}}
                """.formatted(publication)).andExpect(status().isOk());
        String report = """
                {"commandId":"%s","publicId":"%s","reason":"测试数据-行程举报"}
                """;
        performJson(post("/web/governance/reports"),visitor,report.formatted(UUID.randomUUID(),publication))
                .andExpect(status().isNoContent());
        performJson(post("/web/governance/reports"),owner,report.formatted(UUID.randomUUID(),publication))
                .andExpect(status().isBadRequest());
        performJson(put("/web/itineraries/{id}/publication", itineraryId), owner, """
                {"commandId":"%s","expectedVersion":2,"payload":{"published":false}}
                """.formatted(UUID.randomUUID())).andExpect(status().isOk());
        performJson(post("/web/governance/reports"),visitor,report.formatted(UUID.randomUUID(),publication))
                .andExpect(status().isConflict());
    }

    @Test
    void publishedItineraryCanBeRestrictedAndRestoredRepeatedly() throws Exception {
        String owner = login("owner@example.com");
        String itineraryId = create(owner, UUID.randomUUID().toString());
        UUID publication = UUID.randomUUID();
        performJson(put("/web/itineraries/{id}/publication", itineraryId), owner, """
                {"commandId":"%s","expectedVersion":1,"payload":{"published":true,"labels":{
                 "title":"测试数据-可恢复行程","destinationNames":["测试数据-杭州"],"itemTitles":[]}}}
                """.formatted(publication)).andExpect(status().isOk());
        jdbc.update("INSERT INTO `user`(id,login_name,password) VALUES(7,'IT-TEST-#29-admin','test')");
        for (int round = 0; round < 2; round++) {
            reviewService.decide(7, UUID.randomUUID(), publication, ModerationReviewService.Action.RESTRICT, "测试数据：限制");
            performJson(get("/web/public-itineraries/{id}", publication), null, null).andExpect(status().isNotFound());
            reviewService.decide(7, UUID.randomUUID(), publication, ModerationReviewService.Action.APPROVE, "测试数据：恢复");
            performJson(get("/web/public-itineraries/{id}", publication), null, null)
                    .andExpect(status().isOk()).andExpect(jsonPath("$.content.plan.title").value("测试数据-可恢复行程"));
        }
        assertEquals(4, jdbc.queryForObject("SELECT COUNT(*) FROM content_moderation_decision WHERE case_id=?", Integer.class, publication.toString()));
        assertEquals(6, getSnapshot(owner, itineraryId).path("content").path("version").asInt());

        reviewService.decide(7, UUID.randomUUID(), publication, ModerationReviewService.Action.RESTRICT, "测试数据：再次限制");
        UUID deletion = UUID.randomUUID();
        for (int attempt = 0; attempt < 2; attempt++) {
            reviewService.decide(7, deletion, publication, ModerationReviewService.Action.DELETE, "测试数据：删除公开版本");
        }
        org.junit.jupiter.api.Assertions.assertThrows(IllegalStateException.class, () -> reviewService.decide(
                7, UUID.randomUUID(), publication, ModerationReviewService.Action.APPROVE, "测试数据：删除后不可恢复"));
        performJson(get("/web/public-itineraries/{id}", publication), null, null).andExpect(status().isNotFound());
        assertEquals(7, getSnapshot(owner, itineraryId).path("content").path("version").asInt());
        assertEquals("DELETED", jdbc.queryForObject("SELECT state FROM content_moderation_case WHERE id=?", String.class, publication.toString()));
        assertEquals(6, jdbc.queryForObject("SELECT COUNT(*) FROM content_moderation_decision WHERE case_id=?", Integer.class, publication.toString()));

        // 申诉复核撤销删除时恢复公开版本；从限制状态删除没有推进版本，恢复推进一次。
        reviewService.restoreDeleted(7, UUID.randomUUID(), publication, "测试数据：申诉撤销删除");
        performJson(get("/web/public-itineraries/{id}", publication), null, null).andExpect(status().isOk());
        assertEquals(8, getSnapshot(owner, itineraryId).path("content").path("version").asInt());
        assertEquals("APPROVED", jdbc.queryForObject("SELECT state FROM content_moderation_case WHERE id=?", String.class, publication.toString()));
    }

    @Test
    void changedOrWithdrawnItineraryCannotBeRestoredFromAnOldReview() throws Exception {
        String owner = login("owner@example.com");
        jdbc.update("INSERT INTO `user`(id,login_name,password) VALUES(7,'IT-TEST-#29-admin','test')");
        for (String change : java.util.List.of("edit", "withdraw", "republish", "delete", "disable")) {
            String itineraryId = create(owner, UUID.randomUUID().toString());
            UUID publication = UUID.randomUUID();
            String template = """
                    {"commandId":"%s","expectedVersion":%d,"payload":{"published":true,"labels":{
                     "title":"测试数据-原公开行程","destinationNames":["测试数据-杭州"],"itemTitles":[]}}}
                    """;
            performJson(put("/web/itineraries/{id}/publication", itineraryId), owner, template.formatted(publication, 1)).andExpect(status().isOk());
            reviewService.decide(7, UUID.randomUUID(), publication, ModerationReviewService.Action.RESTRICT, "测试数据：限制");
            if (change.equals("edit")) {
                performJson(patch("/web/itineraries/{id}", itineraryId), owner, """
                        {"commandId":"%s","expectedVersion":3,"payload":{"title":"测试数据-修改"}}
                        """.formatted(UUID.randomUUID())).andExpect(status().isOk());
            } else if (change.equals("withdraw")) {
                performJson(put("/web/itineraries/{id}/publication", itineraryId), owner, """
                        {"commandId":"%s","expectedVersion":3,"payload":{"published":false}}
                        """.formatted(UUID.randomUUID())).andExpect(status().isOk());
            } else if (change.equals("republish")) {
                performJson(put("/web/itineraries/{id}/publication", itineraryId), owner, template.formatted(UUID.randomUUID(), 3)).andExpect(status().isOk());
            } else if (change.equals("delete")) {
                jdbc.update("DELETE FROM itinerary_command WHERE itinerary_id=? OR result_itinerary_id=?", Long.parseLong(itineraryId), Long.parseLong(itineraryId));
                jdbc.update("DELETE FROM itinerary WHERE id=?", Long.parseLong(itineraryId));
            } else {
                jdbc.update("UPDATE member SET account_status='DISABLED' WHERE id=42");
            }
            org.junit.jupiter.api.Assertions.assertThrows(RuntimeException.class, () -> reviewService.decide(7, UUID.randomUUID(), publication, ModerationReviewService.Action.APPROVE, "测试数据：不应恢复"));
            assertEquals("RESTRICTED", jdbc.queryForObject("SELECT state FROM content_moderation_case WHERE id=?", String.class, publication.toString()));
            assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM content_moderation_decision WHERE case_id=?", Integer.class, publication.toString()));
            performJson(get("/web/public-itineraries/{id}", publication), null, null).andExpect(status().isNotFound());
        }
    }

    @Test
    void concurrentEditCommitsBeforeRestoreAndMakesReviewStale() throws Exception {
        String owner = login("owner@example.com");
        String itineraryId = create(owner, UUID.randomUUID().toString());
        UUID publication = UUID.randomUUID();
        performJson(put("/web/itineraries/{id}/publication", itineraryId), owner, """
                {"commandId":"%s","expectedVersion":1,"payload":{"published":true,"labels":{
                 "title":"测试数据-并发恢复","destinationNames":["测试数据-杭州"],"itemTitles":[]}}}
                """.formatted(publication)).andExpect(status().isOk());
        jdbc.update("INSERT INTO `user`(id,login_name,password) VALUES(7,'IT-TEST-#29-admin','test')");
        reviewService.decide(7, UUID.randomUUID(), publication, ModerationReviewService.Action.RESTRICT, "测试数据：限制");
        var changed = new java.util.concurrent.CountDownLatch(1);
        var release = new java.util.concurrent.CountDownLatch(1);
        var executor = java.util.concurrent.Executors.newFixedThreadPool(2);
        try {
            var writer = executor.submit(() -> new org.springframework.transaction.support.TransactionTemplate(new DataSourceTransactionManager(dataSource)).executeWithoutResult(status -> {
                jdbc.update("UPDATE itinerary SET title=?, version=version+1 WHERE id=?", "测试数据-并发修改", Long.parseLong(itineraryId));
                changed.countDown();
                try { if (!release.await(10, java.util.concurrent.TimeUnit.SECONDS)) throw new IllegalStateException("测试等待超时"); }
                catch (InterruptedException error) { Thread.currentThread().interrupt(); throw new IllegalStateException(error); }
            }));
            assertTrue(changed.await(10, java.util.concurrent.TimeUnit.SECONDS));
            var attempted = new java.util.concurrent.CountDownLatch(1);
            var reviewer = executor.submit(() -> { attempted.countDown(); reviewService.decide(7, UUID.randomUUID(), publication, ModerationReviewService.Action.APPROVE, "测试数据：并发恢复"); });
            assertTrue(attempted.await(10, java.util.concurrent.TimeUnit.SECONDS));
            org.junit.jupiter.api.Assertions.assertThrows(java.util.concurrent.TimeoutException.class, () -> reviewer.get(300, java.util.concurrent.TimeUnit.MILLISECONDS));
            release.countDown(); writer.get(10, java.util.concurrent.TimeUnit.SECONDS);
            org.junit.jupiter.api.Assertions.assertThrows(java.util.concurrent.ExecutionException.class, () -> reviewer.get(10, java.util.concurrent.TimeUnit.SECONDS));
            assertEquals("RESTRICTED", jdbc.queryForObject("SELECT state FROM content_moderation_case WHERE id=?", String.class, publication.toString()));
            assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM content_moderation_decision WHERE case_id=?", Integer.class, publication.toString()));
            performJson(get("/web/public-itineraries/{id}", publication), null, null).andExpect(status().isNotFound());
        } finally { release.countDown(); executor.shutdownNow(); }
    }

    @Test
    void unavailableRiskProviderQueuesPublicationUntilAnAdministratorApprovesIt() throws Exception {
        String owner = login("owner@example.com");
        String itineraryId = create(owner, UUID.randomUUID().toString());
        UUID command = UUID.randomUUID();
        String request = """
                {"commandId":"%s","expectedVersion":1,"payload":{"published":true,"labels":{
                 "title":"测试数据-公开行程","destinationNames":["测试数据-杭州"],"itemTitles":[]}}}
                """.formatted(command);
        moderationRisk = ContentRiskService.Risk.UNKNOWN;
        performJson(put("/web/itineraries/{id}/publication", itineraryId), owner, request)
                .andExpect(status().isAccepted()).andExpect(jsonPath("$.content.pendingReview").value(true))
                .andExpect(jsonPath("$.content.reviewId").value(command.toString()));
        performJson(put("/web/itineraries/{id}/publication", itineraryId), owner, request)
                .andExpect(status().isAccepted());
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM content_moderation_case WHERE id=?", Integer.class, command.toString()));
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM itinerary_publication WHERE itinerary_id=?", Integer.class, itineraryId));
        jdbc.update("INSERT INTO `user`(id,login_name,password) VALUES(7,'IT-TEST-#29-admin','test')");
        UUID decision = UUID.randomUUID();

        reviewService.decide(7, decision, command, ModerationReviewService.Action.APPROVE, "测试数据：已核对");
        reviewService.decide(7, decision, command, ModerationReviewService.Action.APPROVE, "测试数据：已核对");

        assertEquals("APPROVED", jdbc.queryForObject("SELECT state FROM content_moderation_case WHERE id=?", String.class, command.toString()));
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM content_moderation_decision WHERE case_id=?", Integer.class, command.toString()));
        performJson(get("/web/public-itineraries/{id}", command), null, null)
                .andExpect(status().isOk()).andExpect(jsonPath("$.content.plan.title").value("测试数据-公开行程"));
    }

    @Test
    void onlyOwnerPublishesTheReviewedPlanWithoutPrivateDataAndCanWithdrawIt() throws Exception {
        String owner = login("owner@example.com");
        String other = login("other@example.com");
        String itineraryId = create(owner, UUID.randomUUID().toString());
        String dayId = getSnapshot(owner, itineraryId).path("content").path("days").get(0).path("id").asText();
        JsonNode item = performJson(post("/web/itineraries/{id}/items", itineraryId), owner, """
                {"commandId":"%s","expectedVersion":1,"payload":{"dayId":"%s","title":"IT-TEST-#24-私人标题",
                 "placeName":"IT-TEST-#24-私人地点","notes":"IT-TEST-#24-私人备注","estimatedCost":459.17,
                 "startTime":"09:00","endTime":"10:00"}}
                """.formatted(UUID.randomUUID(), dayId)).andExpect(status().isOk()).andReturnJson()
                .path("content");
        places.putPlace(42, Long.parseLong(itineraryId), item.path("itemId").asLong(),
                new ItineraryCommands.CommandEnvelope<>(UUID.randomUUID(), 2, new ItineraryCommands.PutItemPlace(
                        ItineraryModels.PlaceSource.AMAP, "IT-TEST-#24-provider", "IT-TEST-#24-定位",
                        "IT-TEST-#24-私人地址", "110101", new BigDecimal("116.3970260"),
                        new BigDecimal("39.9180580"), "GCJ02")));

        String command = """
                {"commandId":"%s","expectedVersion":3,"payload":{"published":true,"labels":{
                 "title":"IT-TEST-#24-公开标题","destinationNames":["杭州城区"],"itemTitles":["杭州徒步"]}}}
                """.formatted(UUID.randomUUID());
        performJson(put("/web/itineraries/{id}/publication", itineraryId), other, command)
                .andExpect(status().isNotFound());
        performJson(put("/web/itineraries/{id}/publication", itineraryId), owner, command)
                .andExpect(status().isOk());
        String publicId = performJson(get("/web/itineraries/{id}/publication", itineraryId), owner, null)
                .andExpect(status().isOk()).andReturnJson().path("content").path("publicId").asText();
        assertEquals(publicId, publications.publicationsAfter(null, 10).get(0).publicId().toString());
        assertEquals(publicId, publications.findPublicView(UUID.fromString(publicId)).orElseThrow().publicId().toString());
        assertEquals(0, publications.publicationsAfter(UUID.fromString(publicId), 10).size());
        var visibility = new DiscoveryVisibility(publications);
        var indexed = PublicSearchDocument.itinerary(publications.publicView(UUID.fromString(publicId)));
        mvc.perform(get("/web/discovery/types")).andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].label").value("目的地"));
        indexedCandidates = java.util.List.of(indexed);
        var indexedDestination = PublicSearchDocument.destination(publications.publicView(UUID.fromString(publicId)), 0);
        assertEquals(1, visibility.currentItineraries(java.util.List.of(indexed)).size());
        assertEquals("杭州城区", visibility.currentDestinations(java.util.List.of(indexedDestination)).get(0).title());
        assertEquals("IT-TEST-#24-公开标题", visibility.currentDestinations(java.util.List.of(indexedDestination)).get(0).sourceTitle());
        DiscoveryIndex index = new DiscoveryIndex() {
            public String openSnapshot() { return "test-snapshot"; }
            public CandidatePage search(String snapshot, String keyword, String type, java.util.List<String> after, int limit) {
                return after == null ? new CandidatePage(java.util.List.of(indexed), java.util.List.of("itinerary", publicId))
                        : new CandidatePage(java.util.List.of(), null);
            }
        };
        var search = new DiscoverySearch(index, visibility, null, json);
        var firstPage = search.search("itinerary", "", null, 1);
        assertEquals(publicId, firstPage.items().get(0).id());
        org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class,
                () -> search.search("itinerary", "不同关键词", firstPage.nextCursor(), 1));
        mvc.perform(get("/web/discovery").param("type", "itinerary").param("limit", "1"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.content.items[0].id").value(publicId));
        assertEquals(0, search.search("itinerary", "", firstPage.nextCursor(), 1).items().size());
        var projection = mvc.perform(get("/web/public-itineraries/{id}", publicId))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.content.plan.title").value("IT-TEST-#24-公开标题"))
                .andExpect(jsonPath("$.content.plan.startDate").value("2026-09-01"))
                .andExpect(jsonPath("$.content.plan.destinations[0].name").value("杭州城区"))
                .andExpect(jsonPath("$.content.plan.days[0].items[0].title").value("杭州徒步"))
                .andExpect(jsonPath("$.content.plan.days[0].items[0].startTime").value("09:00:00"))
                .andReturn().getResponse().getContentAsString();
        for (String secret : Set.of("IT-TEST-#24-私人", "IT-TEST-#24-定位", "owner@example.com", "ownerMemberId",
                "memberId", "notes", "estimatedCost", "459.17", "39.918058", "116.397026", "sourcePlaceId",
                "placeReference", "placeName", "IT-TEST-#24-provider", "itineraryId")) {
            org.junit.jupiter.api.Assertions.assertFalse(projection.contains(secret), secret);
        }
        performJson(get("/web/itineraries/{id}", itineraryId), other, null).andExpect(status().isNotFound());

        String withdraw = """
                {"commandId":"%s","expectedVersion":4,"payload":{"published":false}}
                """.formatted(UUID.randomUUID());
        performJson(put("/web/itineraries/{id}/publication", itineraryId), other, withdraw)
                .andExpect(status().isNotFound());
        performJson(put("/web/itineraries/{id}/publication", itineraryId), owner, withdraw)
                .andExpect(status().isOk());
        assertEquals(java.util.List.of(UUID.fromString(publicId)), withdrawnEvents);
        assertEquals(0, publications.publicationsAfter(null, 10).size());
        org.junit.jupiter.api.Assertions.assertTrue(publications.findPublicView(UUID.fromString(publicId)).isEmpty());
        assertEquals(0, visibility.currentItineraries(java.util.List.of(indexed)).size());
        assertEquals(0, visibility.currentDestinations(java.util.List.of(indexedDestination)).size());
        assertEquals(0, search.search("itinerary", "", null, 1).items().size());
        mvc.perform(get("/web/discovery").param("type", "itinerary").param("limit", "1"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.content.items").isEmpty());
        mvc.perform(get("/web/public-itineraries/{id}", publicId)).andExpect(status().isNotFound())
                .andExpect(header().string("Cache-Control", "no-store"));
        performJson(put("/web/itineraries/{id}/publication", itineraryId), owner, command)
                .andExpect(status().isOk());
        mvc.perform(get("/web/public-itineraries/{id}", publicId)).andExpect(status().isNotFound());
    }

    @Test
    void aDelayedPublicationCommandCannotReopenAnItineraryAfterWithdrawal() throws Exception {
        String owner = login("owner@example.com");
        String itineraryId = create(owner, UUID.randomUUID().toString());
        String publish = """
                {"commandId":"%s","expectedVersion":%d,"payload":{"published":true,"labels":{
                 "title":"IT-TEST-#24-公开标题","destinationNames":["杭州城区"],"itemTitles":[]}}}
                """;
        performJson(put("/web/itineraries/{id}/publication", itineraryId), owner, publish.formatted(UUID.randomUUID(), 1))
                .andExpect(status().isOk());
        long staleVersion = getSnapshot(owner, itineraryId).path("content").path("version").asLong();
        String stalePublish = publish.formatted(UUID.randomUUID(), staleVersion);
        performJson(put("/web/itineraries/{id}/publication", itineraryId), owner, """
                {"commandId":"%s","expectedVersion":%d,"payload":{"published":false}}
                """.formatted(UUID.randomUUID(), staleVersion)).andExpect(status().isOk());

        performJson(put("/web/itineraries/{id}/publication", itineraryId), owner, stalePublish)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.content.errorCode").value("VERSION_CONFLICT"));
        performJson(get("/web/itineraries/{id}/publication", itineraryId), owner, null)
                .andExpect(status().isOk()).andExpect(jsonPath("$.content.publicId").doesNotExist());
        assertEquals(3, getSnapshot(owner, itineraryId).path("content").path("version").asLong());
    }

    @Test
    void memberCopiesOneIndependentDraftFromThePublishedSnapshotAndRetainsItAfterWithdrawal() throws Exception {
        String owner = login("owner@example.com");
        String visitor = login("other@example.com");
        String sourceId = create(owner, UUID.randomUUID().toString());
        String dayId = getSnapshot(owner, sourceId).path("content").path("days").get(0).path("id").asText();
        String sourceItem = performJson(post("/web/itineraries/{id}/items", sourceId), owner, """
                {"commandId":"%s","expectedVersion":1,"payload":{"dayId":"%s","title":"IT-TEST-#24-私人标题",
                 "placeName":"IT-TEST-#24-私人地点","notes":"IT-TEST-#24-私人备注","estimatedCost":459.17,
                 "startTime":"09:00","endTime":"10:00"}}
                """.formatted(UUID.randomUUID(), dayId)).andExpect(status().isOk()).andReturnJson()
                .path("content").path("itemId").asText();
        performJson(put("/web/itineraries/{id}/publication", sourceId), owner, """
                {"commandId":"%s","expectedVersion":2,"payload":{"published":true,"labels":{
                 "title":"IT-TEST-#24-公开标题","destinationNames":["杭州城区"],"itemTitles":["杭州徒步"]}}}
                """.formatted(UUID.randomUUID())).andExpect(status().isOk());
        String publicId = performJson(get("/web/itineraries/{id}/publication", sourceId), owner, null)
                .andExpect(status().isOk()).andReturnJson().path("content").path("publicId").asText();

        performJson(patch("/web/itineraries/{id}/items/{itemId}", sourceId, sourceItem), owner, """
                {"commandId":"%s","expectedVersion":3,"payload":{"dayId":"%s","title":"IT-TEST-#24-改动后",
                 "startTime":"11:00","endTime":"12:00"}}
                """.formatted(UUID.randomUUID(), dayId)).andExpect(status().isOk());
        String copy = """
                {"commandId":"%s"}
                """.formatted(UUID.randomUUID());
        mvc.perform(post("/web/public-itineraries/{id}/copies", publicId).contentType("application/json").content(copy))
                .andExpect(status().isUnauthorized());
        String copyId = performJson(post("/web/public-itineraries/{id}/copies", publicId), visitor, copy)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.replayed").value(false))
                .andExpect(jsonPath("$.content.version").value(1))
                .andReturnJson().path("content").path("itineraryId").asText();
        org.junit.jupiter.api.Assertions.assertNotEquals(sourceId, copyId);
        var now = Instant.parse("2026-09-01T00:00:00Z");
        var after = now.minusSeconds(86400);
        assertTrue(publications.copiedDestinations(42, after, now).isEmpty());
        assertEquals(java.util.List.of(new ItineraryPublicationApplicationService.CopiedDestination("杭州城区", now)),
                publications.copiedDestinations(84, after, now));
        assertTrue(publications.copiedDestinations(84, now, now.plusSeconds(1)).isEmpty());
        var draft = performJson(get("/web/itineraries/{id}", copyId), visitor, null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.title").value("IT-TEST-#24-公开标题"))
                .andExpect(jsonPath("$.content.status").value("DRAFT"))
                .andExpect(jsonPath("$.content.days[0].items[0].title").value("杭州徒步"))
                .andExpect(jsonPath("$.content.days[0].items[0].notes").doesNotExist())
                .andExpect(jsonPath("$.content.days[0].items[0].estimatedCost").doesNotExist())
                .andExpect(jsonPath("$.content.days[0].items[0].placeName").doesNotExist())
                .andReturnJson().path("content");
        var copiedDay = draft.path("days").get(0);
        org.junit.jupiter.api.Assertions.assertNotEquals(dayId, copiedDay.path("id").asText());
        org.junit.jupiter.api.Assertions.assertNotEquals(sourceItem, copiedDay.path("items").get(0).path("id").asText());
        assertEquals(LocalTime.of(9, 0), json.treeToValue(copiedDay.path("items").get(0).path("startTime"), LocalTime.class));
        performJson(get("/web/itineraries/{id}", copyId), owner, null).andExpect(status().isNotFound());
        performJson(patch("/web/itineraries/{id}", copyId), visitor, """
                {"commandId":"%s","expectedVersion":1,"payload":{"title":"IT-TEST-#24-独立改动"}}
                """.formatted(UUID.randomUUID())).andExpect(status().isOk());
        performJson(get("/web/itineraries/{id}", sourceId), owner, null)
                .andExpect(status().isOk()).andExpect(jsonPath("$.content.title").value("IT-TEST-#17-杭州行程"));

        performJson(put("/web/itineraries/{id}/publication", sourceId), owner, """
                {"commandId":"%s","expectedVersion":4,"payload":{"published":false}}
                """.formatted(UUID.randomUUID())).andExpect(status().isOk());
        performJson(post("/web/public-itineraries/{id}/copies", publicId), visitor,
                "{\"commandId\":\"" + UUID.randomUUID() + "\"}").andExpect(status().isNotFound());
        assertTrue(publications.copiedDestinations(84, after, now).isEmpty());
        performJson(post("/web/public-itineraries/{id}/copies", publicId), visitor, copy)
                .andExpect(status().isOk()).andExpect(jsonPath("$.content.replayed").value(true))
                .andExpect(jsonPath("$.content.itineraryId").value(copyId));
        performJson(get("/web/itineraries/{id}", copyId), visitor, null)
                .andExpect(status().isOk()).andExpect(jsonPath("$.content.title").value("IT-TEST-#24-独立改动"));
    }

    @Test
    void everyMutationRouteUsesOneVersionAndSupportsSafeReplay() throws Exception {
        String access = login("owner@example.com");
        String itineraryId = create(access, "00000000-0000-0000-0000-000000000202");
        JsonNode initial = getSnapshot(access, itineraryId);
        String firstDay = initial.path("content").path("days").get(0).path("id").asText();
        String secondDay = initial.path("content").path("days").get(1).path("id").asText();

        performJson(put("/web/itineraries/{id}/destinations", itineraryId), access, """
                {"commandId":"00000000-0000-0000-0000-000000000203","expectedVersion":1,
                 "payload":{"destinations":[{"name":"杭州","countryCode":"CN","timeZone":"Asia/Shanghai"}]}}
                """).andExpect(status().isOk()).andExpect(jsonPath("$.content.version").value(2));
        performJson(patch("/web/itineraries/{id}", itineraryId), access, """
                {"commandId":"00000000-0000-0000-0000-000000000204","expectedVersion":2,
                 "payload":{"title":"IT-TEST-#17-更新行程"}}
                """).andExpect(status().isOk()).andExpect(jsonPath("$.content.version").value(3));

        JsonNode first = performJson(post("/web/itineraries/{id}/items", itineraryId), access, addItemBody(
                "00000000-0000-0000-0000-000000000205", 3, firstDay, "第一项"
        )).andExpect(status().isOk()).andExpect(jsonPath("$.content.itemId").isString()).andReturnJson();
        String firstItem = first.path("content").path("itemId").asText();
        performJson(get("/web/itineraries/{id}", itineraryId), access, null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.suggestedStatus").value("PLANNED"));
        JsonNode second = performJson(post("/web/itineraries/{id}/items", itineraryId), access, addItemBody(
                "00000000-0000-0000-0000-000000000206", 4, firstDay, "第二项"
        )).andExpect(status().isOk()).andReturnJson();
        String secondItem = second.path("content").path("itemId").asText();

        performJson(put("/web/itineraries/{id}/days/{dayId}/item-order", itineraryId, firstDay), access, """
                {"commandId":"00000000-0000-0000-0000-000000000207","expectedVersion":5,
                 "payload":{"itemIds":["%s","%s"]}}
                """.formatted(secondItem, firstItem))
                .andExpect(status().isOk()).andExpect(jsonPath("$.content.version").value(6));
        performJson(patch("/web/itineraries/{id}/items/{itemId}", itineraryId, firstItem), access, """
                {"commandId":"00000000-0000-0000-0000-000000000208","expectedVersion":6,
                 "payload":{"dayId":"%s","title":"移动后","startTime":"09:00","endTime":"10:00"}}
                """.formatted(secondDay))
                .andExpect(status().isOk()).andExpect(jsonPath("$.content.version").value(7));

        String deleteBody = """
                {"commandId":"00000000-0000-0000-0000-000000000209","expectedVersion":7,"payload":{}}
                """;
        performJson(delete("/web/itineraries/{id}/items/{itemId}", itineraryId, secondItem), access, deleteBody)
                .andExpect(status().isOk()).andExpect(jsonPath("$.content.version").value(8));
        performJson(delete("/web/itineraries/{id}/items/{itemId}", itineraryId, secondItem), access, deleteBody)
                .andExpect(status().isOk()).andExpect(jsonPath("$.content.replayed").value(true))
                .andExpect(jsonPath("$.content.version").value(8));

        performJson(post("/web/itineraries/{id}/status-transitions", itineraryId), access, """
                {"commandId":"00000000-0000-0000-0000-000000000210","expectedVersion":8,
                 "payload":{"toStatus":"PLANNED"}}
                """).andExpect(status().isOk()).andExpect(jsonPath("$.content.version").value(9));
        performJson(get("/web/itineraries/{id}", itineraryId), access, null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.suggestedStatus").value("IN_PROGRESS"));
    }

    @Test
    void validationVersionAndIdempotencyFailuresExposeOnlyStableCodes() throws Exception {
        String access = login("owner@example.com");
        String itineraryId = create(access, "00000000-0000-0000-0000-000000000211");
        String dayId = getSnapshot(access, itineraryId).path("content").path("days").get(0).path("id").asText();

        performJson(post("/web/itineraries/{id}/items", itineraryId), access, """
                {"commandId":"00000000-0000-0000-0000-000000000212","expectedVersion":1,
                 "payload":{"dayId":"%s","title":"坏时间","startTime":"10:00","endTime":"09:00"}}
                """.formatted(dayId))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.content.errorCode").value("INVALID_ITEM"));
        performJson(patch("/web/itineraries/{id}", itineraryId), access, """
                {"commandId":"00000000-0000-0000-0000-000000000213","expectedVersion":99,
                 "payload":{"title":"不会写入"}}
                """).andExpect(status().isConflict())
                .andExpect(jsonPath("$.content.errorCode").value("VERSION_CONFLICT"));

        String commandId = "00000000-0000-0000-0000-000000000214";
        performJson(post("/web/itineraries/{id}/items", itineraryId), access,
                addItemBody(commandId, 1, dayId, "原载荷")).andExpect(status().isOk());
        performJson(post("/web/itineraries/{id}/items", itineraryId), access,
                addItemBody(commandId, 1, dayId, "不同载荷"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.content.errorCode").value("IDEMPOTENCY_CONFLICT"));
    }

    @Test
    void existingSnapshotReadReturnsFormalPlaceWithoutOverwritingManualPlaceName() throws Exception {
        String access = login("owner@example.com");
        String itineraryId = performJson(
                post("/web/itineraries"), access,
                createPlaceBody("00000000-0000-0000-0000-000000000301")
        ).andExpect(status().isOk()).andReturnJson()
                .path("content").path("itineraryId").asText();
        placeItineraryIds.add(Long.parseLong(itineraryId));
        String dayId = getSnapshot(access, itineraryId)
                .path("content").path("days").get(0).path("id").asText();
        JsonNode added = performJson(
                post("/web/itineraries/{id}/items", itineraryId), access,
                """
                {"commandId":"00000000-0000-0000-0000-000000000302","expectedVersion":1,
                 "payload":{"dayId":"%s","title":"IT-TEST-#19-故宫安排",
                            "placeName":"保留的人工地点名"}}
                """.formatted(dayId)
        ).andExpect(status().isOk()).andReturnJson();
        long itemId = Long.parseLong(added.path("content").path("itemId").asText());

        places.putPlace(
                42,
                Long.parseLong(itineraryId),
                itemId,
                new ItineraryCommands.CommandEnvelope<>(
                        UUID.fromString("00000000-0000-0000-0000-000000000303"),
                        2,
                        new ItineraryCommands.PutItemPlace(
                                ItineraryModels.PlaceSource.AMAP, "B000A", "故宫博物院", "景山前街4号",
                                "110101", new BigDecimal("116.3970260"),
                                new BigDecimal("39.9180580"), "GCJ02"
                        )
                )
        );

        performJson(get("/web/itineraries/{id}", itineraryId), access, null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.version").value(3))
                .andExpect(jsonPath("$.content.days[0].items[0].placeName")
                        .value("保留的人工地点名"))
                .andExpect(jsonPath("$.content.days[0].items[0].placeReference.source")
                        .value("AMAP"))
                .andExpect(jsonPath("$.content.days[0].items[0].placeReference.sourcePlaceId")
                        .value("B000A"))
                .andExpect(jsonPath("$.content.days[0].items[0].placeReference.name")
                        .value("故宫博物院"));
    }

    private String create(String access, String commandId) throws Exception {
        return performJson(post("/web/itineraries"), access, createBody(commandId))
                .andExpect(status().isOk()).andReturnJson()
                .path("content").path("itineraryId").asText();
    }

    private JsonNode getSnapshot(String access, String itineraryId) throws Exception {
        return performJson(get("/web/itineraries/{id}", itineraryId), access, null)
                .andExpect(status().isOk()).andReturnJson();
    }

    private String login(String email) throws Exception {
        var response = mvc.perform(post("/web/identity/login").contentType("application/json")
                        .content("{\"email\":\"" + email + "\",\"password\":\"Test-password-123\"}"))
                .andExpect(status().isOk()).andReturn().getResponse();
        return json.readTree(response.getContentAsString()).path("content").path("accessToken").asText();
    }

    private Result performJson(
            org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder request,
            String access,
            String body
    ) throws Exception {
        request.header("Authorization", "Bearer " + access);
        if (body != null) {
            request.contentType("application/json").content(body);
        }
        return new Result(mvc.perform(request));
    }

    private static String createBody(String commandId) {
        return """
                {"commandId":"%s","expectedVersion":0,"payload":{
                  "title":"IT-TEST-#17-杭州行程","startDate":"2026-09-01","endDate":"2026-09-02",
                  "timeZone":"Asia/Shanghai","baseCurrency":"CNY",
                  "destinations":[{"name":"杭州","countryCode":"CN","timeZone":"Asia/Shanghai"}]}}
                """.formatted(commandId);
    }

    private static String createPlaceBody(String commandId) {
        return """
                {"commandId":"%s","expectedVersion":0,"payload":{
                  "title":"IT-TEST-#19-北京地点行程","startDate":"2026-09-01","endDate":"2026-09-02",
                  "timeZone":"Asia/Shanghai","baseCurrency":"CNY",
                  "destinations":[{"name":"北京","countryCode":"CN","timeZone":"Asia/Shanghai"}]}}
                """.formatted(commandId);
    }

    private static String addItemBody(String commandId, long version, String dayId, String title) {
        return """
                {"commandId":"%s","expectedVersion":%d,
                 "payload":{"dayId":"%s","title":"%s"}}
                """.formatted(commandId, version, dayId, title);
    }

    private void cleanup() {
        jdbc.update("DELETE FROM content_governance_resolution");
        jdbc.update("DELETE FROM content_governance_request");
        jdbc.update("DELETE FROM content_moderation_decision");
        jdbc.update("DELETE FROM content_moderation_case");
        jdbc.update("DELETE FROM `user` WHERE login_name = 'IT-TEST-#29-admin'");
        jdbc.update("DELETE FROM itinerary_command");
        jdbc.update("DELETE FROM itinerary_item_place");
        jdbc.update("DELETE FROM itinerary_item");
        jdbc.update("DELETE FROM itinerary_day");
        jdbc.update("DELETE FROM itinerary_destination");
        jdbc.update("DELETE FROM itinerary");
        jdbc.update("DELETE FROM identity_one_time_token");
        jdbc.update("DELETE FROM identity_refresh_session");
        jdbc.update("DELETE FROM member_login_log");
        jdbc.update("DELETE FROM member WHERE name LIKE 'IT-TEST-#17-%'");
    }

    private void cleanupPlaceRows() {
        for (long itineraryId : placeItineraryIds) {
            jdbc.update("DELETE FROM itinerary_item_place WHERE itinerary_id = ?", itineraryId);
            jdbc.update(
                    "DELETE FROM itinerary_command WHERE itinerary_id = ? OR result_itinerary_id = ?",
                    itineraryId,
                    itineraryId
            );
            jdbc.update("DELETE FROM itinerary_item WHERE itinerary_id = ?", itineraryId);
            jdbc.update("DELETE FROM itinerary_day WHERE itinerary_id = ?", itineraryId);
            jdbc.update("DELETE FROM itinerary_destination WHERE itinerary_id = ?", itineraryId);
            jdbc.update("DELETE FROM itinerary WHERE id = ?", itineraryId);
        }
        placeItineraryIds.clear();
    }

    private final class Result {
        private final org.springframework.test.web.servlet.ResultActions actions;
        private Result(org.springframework.test.web.servlet.ResultActions actions) { this.actions = actions; }
        private Result andExpect(org.springframework.test.web.servlet.ResultMatcher matcher) throws Exception {
            actions.andExpect(matcher);
            return this;
        }
        private JsonNode andReturnJson() throws Exception {
            return json.readTree(actions.andReturn().getResponse().getContentAsString());
        }
    }

    @Configuration
    @EnableWebMvc
    @EnableTransactionManagement
    @Import({
            com.jiawa.lyw.moderation.api.GovernanceController.class,
            com.jiawa.lyw.moderation.application.GovernanceService.class,
            com.jiawa.lyw.moderation.infrastructure.GovernanceStore.class,
            IdentityConfiguration.class, IdentityController.class, IdentityExceptionHandler.class,
            ItineraryConfiguration.class, ModerationConfiguration.class, ItineraryController.class, ItineraryPublicationController.class,
            ItineraryExceptionHandler.class, DiscoveryController.class,
            SpringMvcConfig.class, WebLoginInterceptor.class, LogInterceptor.class, AdminLoginInterceptor.class
    })
    static class Config {
        @Bean
        @Primary
        ContentRiskService.Provider testRiskProvider() {
            return candidate -> {
                if (moderationRisk == ContentRiskService.Risk.UNKNOWN) throw new IllegalStateException("测试供应商不可用");
                return new ContentRiskService.ProviderResult(moderationRisk, "测试原因", "测试证据");
            };
        }
        @Bean
        JdbcTemplate jdbcTemplate(DataSource dataSource) { return new JdbcTemplate(dataSource); }
        @Bean
        ObjectMapper objectMapper() { return new ObjectMapper().findAndRegisterModules(); }
        @Bean
        Object publicWithdrawalListener() {
            return new Object() {
                @org.springframework.transaction.event.TransactionalEventListener
                public void withdrawn(PublicItineraryWithdrawn event) { withdrawnEvents.add(event.publicId()); }
            };
        }
        @Bean
        DiscoverySearch discoverySearch(ItineraryPublicationApplicationService publications) {
            DiscoveryIndex index = new DiscoveryIndex() {
                public String openSnapshot() { return "test-snapshot"; }
                public CandidatePage search(String snapshot, String keyword, String type, java.util.List<String> after, int limit) {
                    return after != null || indexedCandidates.isEmpty() ? new CandidatePage(java.util.List.of(), null)
                            : new CandidatePage(indexedCandidates, java.util.List.of(type, indexedCandidates.get(0).id()));
                }
            };
            return new DiscoverySearch(index, new DiscoveryVisibility(publications), null, new ObjectMapper());
        }
        @Bean
        @Primary
        IdentityMailGateway mailGateway() {
            return new IdentityMailGateway() {
                @Override public void sendVerificationLink(String email, URI link) { }
                @Override public void sendPasswordResetLink(String email, URI link) { }
            };
        }

        @Bean
        @Primary
        Clock testClock() {
            return Clock.fixed(Instant.parse("2026-09-01T00:00:00Z"), ZoneOffset.UTC);
        }

        @Bean
        DataSource dataSource() {
            return new DriverManagerDataSource(DATABASE.jdbcUrl(), DATABASE.username(), DATABASE.password());
        }

        @Bean
        SqlSessionFactoryBean sqlSessionFactory(DataSource dataSource) throws Exception {
            SqlSessionFactoryBean factory = new SqlSessionFactoryBean();
            factory.setDataSource(dataSource);
            PathMatchingResourcePatternResolver resolver = new PathMatchingResourcePatternResolver();
            factory.setMapperLocations(java.util.stream.Stream.concat(
                    java.util.Arrays.stream(resolver.getResources("classpath:mapper/identity/*.xml")),
                    java.util.Arrays.stream(resolver.getResources("classpath:mapper/itinerary/*.xml"))
            ).toArray(org.springframework.core.io.Resource[]::new));
            org.apache.ibatis.session.Configuration configuration = new org.apache.ibatis.session.Configuration();
            configuration.setMapUnderscoreToCamelCase(true);
            factory.setConfiguration(configuration);
            return factory;
        }

        @Bean
        DataSourceTransactionManager transactionManager(DataSource dataSource) {
            return new DataSourceTransactionManager(dataSource);
        }
    }
}
