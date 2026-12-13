package com.jiawa.lyw.itinerarycollaboration.api;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.jiawa.lyw.identity.application.CurrentMemberProvider;
import com.jiawa.lyw.identity.application.MemberDirectoryApplicationService;
import com.jiawa.lyw.identity.domain.MemberProfile;
import com.jiawa.lyw.identity.infrastructure.IdentityMapper;
import com.jiawa.lyw.itinerary.api.ItineraryController;
import com.jiawa.lyw.itinerary.api.ItineraryExceptionHandler;
import com.jiawa.lyw.itinerary.application.CollaborativeItineraryAccessPolicy;
import com.jiawa.lyw.itinerary.application.DefaultItineraryApplicationService;
import com.jiawa.lyw.itinerary.application.ItineraryAccessPolicy;
import com.jiawa.lyw.itinerary.application.ItineraryApplicationService;
import com.jiawa.lyw.itinerary.application.ItineraryCommandHasher;
import com.jiawa.lyw.itinerary.application.ItineraryIdGenerator;
import com.jiawa.lyw.itinerary.application.ItineraryOwnershipApplicationService;
import com.jiawa.lyw.itinerary.application.ItineraryRepository;
import com.jiawa.lyw.itinerary.infrastructure.ItineraryMapper;
import com.jiawa.lyw.itinerary.infrastructure.MyBatisItineraryRepository;
import com.jiawa.lyw.itinerarycollaboration.application.CollaborationCommandHasher;
import com.jiawa.lyw.itinerarycollaboration.application.CollaborationRepository;
import com.jiawa.lyw.itinerarycollaboration.application.DefaultItineraryCollaborationApplicationService;
import com.jiawa.lyw.itinerarycollaboration.application.ItineraryCollaborationApplicationService;
import com.jiawa.lyw.itinerarycollaboration.application.RepositoryBackedItineraryMemberAccessResolver;
import com.jiawa.lyw.itinerarycollaboration.infrastructure.CollaborationMapper;
import com.jiawa.lyw.itinerarycollaboration.infrastructure.MyBatisCollaborationRepository;
import com.jiawa.lyw.support.MySqlIntegrationDatabase;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mybatis.spring.SqlSessionFactoryBean;
import org.mybatis.spring.annotation.MapperScan;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.EnableTransactionManagement;

import javax.sql.DataSource;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** #21 协作 HTTP 的隔离容器验收；不会连接本机 Dify 或业务数据库。 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = ItineraryCollaborationHttpIT.Config.class)
class ItineraryCollaborationHttpIT {
    private static final MySqlIntegrationDatabase DATABASE = new MySqlIntegrationDatabase();
    private static final String TEST_PREFIX = "IT-TEST-#21-HTTP-";
    private static final ObjectMapper HTTP_JSON = new ObjectMapper().findAndRegisterModules()
            .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);

    @Autowired private DataSource dataSource;
    @Autowired private ItineraryCollaborationApplicationService collaboration;
    @Autowired private ItineraryApplicationService itineraries;
    @Autowired private TestCurrentMember currentMember;
    private JdbcTemplate jdbc;
    private MockMvc mvc;

    @BeforeEach
    void prepare() {
        jdbc = new JdbcTemplate(dataSource);
        cleanup();
        jdbc.update("INSERT INTO member (id, name, email, email_verified_at, account_status) VALUES "
                        + "(42, ?, 'owner@example.test', CURRENT_TIMESTAMP(3), 'ACTIVE'), "
                        + "(84, ?, 'reader@example.test', CURRENT_TIMESTAMP(3), 'ACTIVE'), "
                        + "(88, ?, 'invitee@example.test', CURRENT_TIMESTAMP(3), 'ACTIVE')",
                TEST_PREFIX + "owner", TEST_PREFIX + "reader", TEST_PREFIX + "invitee");
        jdbc.update("INSERT INTO itinerary "
                        + "(id, owner_member_id, title, start_date, end_date, time_zone, base_currency, status, version) "
                        + "VALUES (100, 42, ?, '2026-09-12', '2026-09-13', 'Asia/Shanghai', 'CNY', 'DRAFT', 1)",
                TEST_PREFIX + "itinerary");
        currentMember.set(42L);
        mvc = MockMvcBuilders.standaloneSetup(
                        new ItineraryCollaborationController(collaboration, currentMember),
                        new ItineraryController(itineraries, currentMember)
                )
                .setControllerAdvice(new ItineraryCollaborationExceptionHandler(), new ItineraryExceptionHandler())
                .setMessageConverters(new MappingJackson2HttpMessageConverter(HTTP_JSON))
                .build();
    }

    @AfterEach
    void cleanupAndVerify() {
        cleanup();
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM itinerary_collaboration_notification", Integer.class));
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM itinerary_collaboration_member", Integer.class));
        assertEquals(0, jdbc.queryForObject(
                "SELECT COUNT(*) FROM itinerary_command WHERE itinerary_id = 100", Integer.class
        ));
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM itinerary WHERE id = 100", Integer.class));
        assertEquals(0, jdbc.queryForObject(
                "SELECT COUNT(*) FROM member WHERE name LIKE 'IT-TEST-#21-HTTP-%'", Integer.class
        ));
    }

    @AfterAll
    static void closeDatabase() {
        DATABASE.close();
    }

    @Test
    void invitationAcceptanceMemberProjectionAndOwnNotificationReadAreEndToEndConsistent() throws Exception {
        String invitationId = mvc.perform(post("/web/itineraries/100/member-invitations")
                        .contentType("application/json")
                        .content("""
                                {"commandId":"00000000-0000-0000-0000-000000002101",
                                "inviteeEmail":"invitee@example.test","role":"EDITOR"}
                                """))
                .andExpect(status().isOk()).andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.content.state").value("INVITED"))
                .andReturn().getResponse().getContentAsString().replaceAll(
                        "(?s).*\\\"invitationId\\\":\\\"([^\\\"]+)\\\".*", "$1"
                );

        currentMember.set(88L);
        mvc.perform(get("/web/itinerary-member-invitations/pending"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.content[0].invitationId").value(invitationId));
        mvc.perform(post("/web/itinerary-member-invitations/{id}/accept", invitationId)
                        .contentType("application/json")
                        .content("{\"commandId\":\"00000000-0000-0000-0000-000000002102\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.content.state").value("ACTIVE"));
        mvc.perform(get("/web/itineraries/100/members"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.content[1].memberId").value("88"))
                .andExpect(jsonPath("$.content[1].role").value("EDITOR"));

        String notificationId = mvc.perform(get("/web/itinerary-collaboration-notifications"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.content.items[0].notificationType").value("INVITATION_RECEIVED"))
                .andReturn().getResponse().getContentAsString().replaceAll(
                        "(?s).*\\\"id\\\":\\\"([^\\\"]+)\\\".*", "$1"
                );
        mvc.perform(patch("/web/itinerary-collaboration-notifications/{id}/read", notificationId))
                .andExpect(status().isOk()).andExpect(header().string("Cache-Control", "no-store"));
        assertEquals(1, jdbc.queryForObject(
                "SELECT COUNT(*) FROM itinerary_collaboration_notification WHERE recipient_member_id = 88 AND read_at IS NOT NULL",
                Integer.class
        ));
    }

    @Test
    void sharedListShowsOnlyAcceptedMembershipsWithTheirCurrentAccess() throws Exception {
        String inviteResponse = mvc.perform(post("/web/itineraries/100/member-invitations")
                        .contentType("application/json")
                        .content("""
                                {"commandId":"00000000-0000-0000-0000-000000002111",
                                "inviteeEmail":"invitee@example.test","role":"READER"}
                                """))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        String invitationId = HTTP_JSON.readTree(inviteResponse).path("content").path("invitationId").asText();

        currentMember.set(88L);
        // 待接受的邀请还不是共享行程；自己的列表也不会出现他人的行程。
        mvc.perform(get("/web/itineraries/shared")).andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.content.items.length()").value(0));
        mvc.perform(post("/web/itinerary-member-invitations/{id}/accept", invitationId)
                        .contentType("application/json")
                        .content("{\"commandId\":\"00000000-0000-0000-0000-000000002112\"}"))
                .andExpect(status().isOk());
        mvc.perform(get("/web/itineraries/shared")).andExpect(status().isOk())
                .andExpect(jsonPath("$.content.items.length()").value(1))
                .andExpect(jsonPath("$.content.items[0].id").value("100"))
                .andExpect(jsonPath("$.content.items[0].title").value(TEST_PREFIX + "itinerary"))
                .andExpect(jsonPath("$.content.items[0].access").value("READER"));
        mvc.perform(get("/web/itineraries")).andExpect(status().isOk())
                .andExpect(jsonPath("$.content.items.length()").value(0));

        currentMember.set(42L);
        mvc.perform(get("/web/itineraries/shared")).andExpect(status().isOk())
                .andExpect(jsonPath("$.content.items.length()").value(0));
        mvc.perform(patch("/web/itineraries/100/members/88").contentType("application/json")
                        .content("""
                                {"commandId":"00000000-0000-0000-0000-000000002113","role":"EDITOR"}
                                """))
                .andExpect(status().isOk());
        currentMember.set(88L);
        mvc.perform(get("/web/itineraries/shared")).andExpect(jsonPath("$.content.items[0].access").value("EDITOR"));
        mvc.perform(get("/web/itineraries/shared").param("status", "COMPLETED"))
                .andExpect(jsonPath("$.content.items.length()").value(0));

        currentMember.set(42L);
        mvc.perform(delete("/web/itineraries/100/members/88").contentType("application/json")
                        .content("{\"commandId\":\"00000000-0000-0000-0000-000000002114\"}"))
                .andExpect(status().isOk());
        currentMember.set(88L);
        mvc.perform(get("/web/itineraries/shared")).andExpect(jsonPath("$.content.items.length()").value(0));
    }

    @Test
    void roleChangesImmediatelyAffectCoreItineraryReadAndWritePermissions() throws Exception {
        String inviteResponse = mvc.perform(post("/web/itineraries/100/member-invitations")
                        .contentType("application/json")
                        .content("""
                                {"commandId":"00000000-0000-0000-0000-000000002104",
                                "inviteeEmail":"invitee@example.test","role":"EDITOR"}
                                """))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        String invitationId = HTTP_JSON.readTree(inviteResponse).path("content").path("invitationId").asText();

        currentMember.set(88L);
        mvc.perform(get("/web/itineraries/100")).andExpect(status().isNotFound());
        mvc.perform(post("/web/itinerary-member-invitations/{id}/accept", invitationId)
                        .contentType("application/json")
                        .content("""
                                {"commandId":"00000000-0000-0000-0000-000000002105"}
                                """))
                .andExpect(status().isOk());
        mvc.perform(patch("/web/itineraries/100").contentType("application/json")
                        .content("""
                                {"commandId":"00000000-0000-0000-0000-000000002106","expectedVersion":1,
                                "payload":{"title":"IT-TEST-#21-HTTP-editor-updated"}}
                                """))
                .andExpect(status().isOk()).andExpect(jsonPath("$.content.version").value(2));

        currentMember.set(42L);
        mvc.perform(patch("/web/itineraries/100/members/88").contentType("application/json")
                        .content("""
                                {"commandId":"00000000-0000-0000-0000-000000002107","role":"READER"}
                                """))
                .andExpect(status().isOk());
        currentMember.set(88L);
        mvc.perform(get("/web/itineraries/100")).andExpect(status().isOk())
                .andExpect(jsonPath("$.content.title").value("IT-TEST-#21-HTTP-editor-updated"));
        mvc.perform(patch("/web/itineraries/100").contentType("application/json")
                        .content("""
                                {"commandId":"00000000-0000-0000-0000-000000002108","expectedVersion":2,
                                "payload":{"title":"IT-TEST-#21-HTTP-reader-update"}}
                                """))
                .andExpect(status().isNotFound());

        currentMember.set(42L);
        mvc.perform(delete("/web/itineraries/100/members/88").contentType("application/json")
                        .content("""
                                {"commandId":"00000000-0000-0000-0000-000000002109"}
                                """))
                .andExpect(status().isOk());
        currentMember.set(88L);
        mvc.perform(get("/web/itineraries/100")).andExpect(status().isNotFound());
        currentMember.set(42L);
        mvc.perform(get("/web/itineraries/100")).andExpect(status().isOk())
                .andExpect(jsonPath("$.content.title").value("IT-TEST-#21-HTTP-editor-updated"))
                .andExpect(jsonPath("$.content.version").value(2));
    }

    @Test
    void activeReaderCannotManageMembersAndTheRequestDoesNotWriteCollaborationFacts() throws Exception {
        jdbc.update("INSERT INTO itinerary_collaboration_member "
                        + "(id, itinerary_id, member_id, role, state, invited_by_member_id, invited_at, accepted_at, created_at, updated_at) "
                        + "VALUES (1001, 100, 84, 'READER', 'ACTIVE', 42, CURRENT_TIMESTAMP(3), CURRENT_TIMESTAMP(3), CURRENT_TIMESTAMP(3), CURRENT_TIMESTAMP(3))");
        currentMember.set(84L);

        mvc.perform(post("/web/itineraries/100/member-invitations")
                        .contentType("application/json")
                        .content("""
                                {"commandId":"00000000-0000-0000-0000-000000002103",
                                "inviteeEmail":"invitee@example.test","role":"READER"}
                                """))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.content.errorCode").value("OWNER_OPERATION_REQUIRED"));
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM itinerary_collaboration_member", Integer.class));
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM itinerary_member_change", Integer.class));
    }

    private void cleanup() {
        jdbc.update("DELETE FROM itinerary_collaboration_notification");
        jdbc.update("DELETE FROM itinerary_member_change");
        jdbc.update("DELETE FROM itinerary_collaboration_command");
        jdbc.update("DELETE FROM itinerary_collaboration_member");
        jdbc.update("DELETE FROM itinerary_command WHERE itinerary_id = 100");
        jdbc.update("DELETE FROM itinerary WHERE id = 100");
        jdbc.update("DELETE FROM member WHERE name LIKE 'IT-TEST-#21-HTTP-%'");
    }

    @Configuration
    @EnableTransactionManagement
    @MapperScan(basePackageClasses = {IdentityMapper.class, ItineraryMapper.class, CollaborationMapper.class})
    static class Config {
        @Bean DataSource dataSource() {
            return new DriverManagerDataSource(DATABASE.jdbcUrl(), DATABASE.username(), DATABASE.password());
        }

        @Bean SqlSessionFactoryBean sqlSessionFactory(DataSource dataSource) throws Exception {
            SqlSessionFactoryBean factory = new SqlSessionFactoryBean();
            factory.setDataSource(dataSource);
            PathMatchingResourcePatternResolver resources = new PathMatchingResourcePatternResolver();
            factory.setMapperLocations(java.util.stream.Stream.of(
                    resources.getResources("classpath:mapper/identity/*.xml"),
                    resources.getResources("classpath:mapper/itinerary/*.xml"),
                    resources.getResources("classpath:mapper/itinerarycollaboration/*.xml")
            ).flatMap(java.util.Arrays::stream).toArray(org.springframework.core.io.Resource[]::new));
            org.apache.ibatis.session.Configuration configuration = new org.apache.ibatis.session.Configuration();
            configuration.setMapUnderscoreToCamelCase(true);
            factory.setConfiguration(configuration);
            return factory;
        }

        @Bean DataSourceTransactionManager transactionManager(DataSource dataSource) {
            return new DataSourceTransactionManager(dataSource);
        }

        @Bean @Primary Clock clock() { return Clock.fixed(Instant.parse("2026-09-12T12:00:00Z"), ZoneOffset.UTC); }
        @Bean TestIds testIds() { return new TestIds(); }
        @Bean ItineraryIdGenerator itineraryIdGenerator(TestIds ids) { return ids::next; }
        @Bean ItineraryRepository itineraryRepository(ItineraryMapper mapper) { return new MyBatisItineraryRepository(mapper); }
        @Bean CollaborationRepository collaborationRepository(CollaborationMapper mapper) { return new MyBatisCollaborationRepository(mapper); }
        @Bean ItineraryAccessPolicy itineraryAccessPolicy(CollaborationRepository repository) {
            return new CollaborativeItineraryAccessPolicy(new RepositoryBackedItineraryMemberAccessResolver(repository));
        }
        @Bean DefaultItineraryApplicationService itineraryApplicationService(
                ItineraryRepository repository, ItineraryAccessPolicy access, ItineraryIdGenerator ids, Clock clock
        ) {
            return new DefaultItineraryApplicationService(repository, access, ids, new ItineraryCommandHasher(), clock);
        }
        @Bean MemberDirectoryApplicationService directory(IdentityMapper mapper) {
            return new MemberDirectoryApplicationService() {
                @Override public Optional<MemberEntry> findVerifiedByEmail(String email) {
                    return Optional.ofNullable(mapper.findVerifiedProfileByEmail(email))
                            .map(profile -> new MemberEntry(profile.id(), profile.name()));
                }
                @Override public List<MemberEntry> findByIds(List<Long> ids) {
                    return mapper.findProfilesByIds(ids).stream()
                            .map(profile -> new MemberEntry(profile.id(), profile.name())).toList();
                }
            };
        }
        @Bean ItineraryCollaborationApplicationService collaboration(
                CollaborationRepository repository, MemberDirectoryApplicationService directory,
                ItineraryOwnershipApplicationService ownership, TestIds ids, Clock clock
        ) {
            return new DefaultItineraryCollaborationApplicationService(
                    repository, directory, ownership, ids::next, new CollaborationCommandHasher(), clock
            );
        }
        @Bean TestCurrentMember currentMemberProvider() { return new TestCurrentMember(); }
    }

    static final class TestCurrentMember implements CurrentMemberProvider {
        private final AtomicLong memberId = new AtomicLong();
        void set(long value) { memberId.set(value); }
        @Override public long memberId() { return memberId.get(); }
    }

    static final class TestIds {
        private final AtomicLong value = new AtomicLong(3000L);
        long next() { return value.incrementAndGet(); }
    }
}
