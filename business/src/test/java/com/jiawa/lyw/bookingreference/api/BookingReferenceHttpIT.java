package com.jiawa.lyw.bookingreference.api;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.jiawa.lyw.bookingreference.application.BookingReferenceApplicationService;
import com.jiawa.lyw.bookingreference.application.BookingReferenceCommandHasher;
import com.jiawa.lyw.bookingreference.application.BookingReferenceRepository;
import com.jiawa.lyw.bookingreference.application.BookingReferenceSearchCache;
import com.jiawa.lyw.bookingreference.application.BookingReferenceSearchGateway;
import com.jiawa.lyw.bookingreference.application.CandidateTokenService;
import com.jiawa.lyw.bookingreference.application.DefaultBookingReferenceApplicationService;
import com.jiawa.lyw.bookingreference.application.DefaultCandidateTokenService;
import com.jiawa.lyw.bookingreference.domain.BookingReferenceModels;
import com.jiawa.lyw.bookingreference.infrastructure.BookingReferenceMapper;
import com.jiawa.lyw.bookingreference.infrastructure.MyBatisBookingReferenceRepository;
import com.jiawa.lyw.identity.application.CurrentMemberProvider;
import com.jiawa.lyw.itinerary.application.DefaultItineraryApplicationService;
import com.jiawa.lyw.itinerary.application.ItineraryAccessPolicy;
import com.jiawa.lyw.itinerary.application.ItineraryArrangementApplicationService;
import com.jiawa.lyw.itinerary.application.ItineraryCommandHasher;
import com.jiawa.lyw.itinerary.application.ItineraryIdGenerator;
import com.jiawa.lyw.itinerary.application.ItineraryRepository;
import com.jiawa.lyw.itinerary.application.OwnerOnlyItineraryAccessPolicy;
import com.jiawa.lyw.itinerary.infrastructure.ItineraryMapper;
import com.jiawa.lyw.itinerary.infrastructure.MyBatisItineraryRepository;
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
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter;
import org.springframework.transaction.annotation.EnableTransactionManagement;

import javax.sql.DataSource;
import java.math.BigDecimal;
import java.net.URI;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** #20 的隔离 HTTP 契约：使用 Testcontainers MySQL，不触及宿主业务库或外部供应商。 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BookingReferenceHttpIT.Config.class)
class BookingReferenceHttpIT {
    private static final MySqlIntegrationDatabase DATABASE = new MySqlIntegrationDatabase();
    private static final String TEST_PREFIX = "IT-TEST-#20-BOOKING-";
    private static final ObjectMapper HTTP_JSON = new ObjectMapper().findAndRegisterModules()
            .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);

    @Autowired private BookingReferenceApplicationService references;
    @Autowired private CurrentMemberProvider currentMember;
    @Autowired private DataSource dataSource;
    private JdbcTemplate jdbc;
    private MockMvc mvc;

    @BeforeEach
    void prepare() {
        jdbc = new JdbcTemplate(dataSource);
        cleanup();
        jdbc.update("INSERT INTO member (id, name, email, email_verified_at, account_status) "
                        + "VALUES (42, ?, 'booking-http@example.com', CURRENT_TIMESTAMP(3), 'ACTIVE')",
                TEST_PREFIX + "member");
        jdbc.update("INSERT INTO itinerary "
                        + "(id, owner_member_id, title, start_date, end_date, time_zone, base_currency, status, version) "
                        + "VALUES (701, 42, ?, '2026-09-20', '2026-09-21', 'Asia/Shanghai', 'CNY', 'DRAFT', 1)",
                TEST_PREFIX + "itinerary");
        jdbc.update("INSERT INTO itinerary_day (id, itinerary_id, day_date) VALUES (702, 701, '2026-09-20')");
        mvc = MockMvcBuilders.standaloneSetup(new BookingReferenceController(references, currentMember))
                .setControllerAdvice(new BookingReferenceExceptionHandler())
                .setMessageConverters(new MappingJackson2HttpMessageConverter(HTTP_JSON))
                .build();
    }

    @AfterEach
    void cleanupAndVerify() {
        cleanup();
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM itinerary_booking_reference", Integer.class));
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM itinerary", Integer.class));
        assertEquals(0, jdbc.queryForObject(
                "SELECT COUNT(*) FROM member WHERE name LIKE 'IT-TEST-#20-BOOKING-%'", Integer.class
        ));
    }

    @AfterAll
    static void closeDatabase() {
        DATABASE.close();
    }

    @Test
    void searchShowsAllReferenceTypesAndExternalConfirmationReplaysAsOneFact() throws Exception {
        for (String type : List.of("HOTEL", "TRAIN", "FLIGHT")) {
            mvc.perform(get("/web/itineraries/701/booking-references/search")
                            .param("type", type).param("dayId", "702").param("origin", "上海")
                            .param("destination", "杭州").param("startDate", "2026-09-20"))
                    .andExpect(status().isOk())
                    .andExpect(header().string("Cache-Control", "no-store"))
                    .andExpect(jsonPath("$.content.status").value("LIVE"))
                    .andExpect(jsonPath("$.content.items[0].type").value(type))
                    .andExpect(jsonPath("$.content.items[0].sourceName").value("测试供应商"))
                    .andExpect(jsonPath("$.content.items[0].sourceUpdatedAt").isString())
                    .andExpect(jsonPath("$.content.items[0].referencePrice").value(688));
        }

        String token = mvc.perform(get("/web/itineraries/701/booking-references/search")
                        .param("type", "HOTEL").param("dayId", "702").param("destination", "杭州")
                        .param("startDate", "2026-09-20"))
                .andReturn().getResponse().getContentAsString()
                .replaceAll("(?s).*\\\"candidateToken\\\":\\\"([^\\\"]+)\\\".*", "$1");
        String body = """
                {"commandId":"00000000-0000-0000-0000-000000002051","expectedVersion":1,
                "dayId":702,"candidateToken":"%s"}
                """.formatted(token);

        mvc.perform(post("/web/itineraries/701/booking-references/confirm")
                        .contentType("application/json").content(body))
                .andExpect(status().isOk()).andExpect(jsonPath("$.content.replayed").value(false))
                .andExpect(jsonPath("$.content.version").value(2));
        mvc.perform(post("/web/itineraries/701/booking-references/confirm")
                        .contentType("application/json").content(body))
                .andExpect(status().isOk()).andExpect(jsonPath("$.content.replayed").value(true))
                .andExpect(jsonPath("$.content.version").value(2));

        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM itinerary_booking_reference", Integer.class));
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM itinerary_item", Integer.class));
    }

    @Test
    void tamperedTokenAndManualConfirmationUseOnlyStableResponses() throws Exception {
        mvc.perform(post("/web/itineraries/701/booking-references/confirm")
                        .contentType("application/json")
                        .content("""
                                {"commandId":"00000000-0000-0000-0000-000000002052","expectedVersion":1,
                                "dayId":702,"candidateToken":"tampered"}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.content.errorCode").value("INVALID_CANDIDATE_TOKEN"));

        mvc.perform(post("/web/itineraries/701/booking-references/manual")
                        .contentType("application/json")
                        .content("""
                                {"commandId":"00000000-0000-0000-0000-000000002053","expectedVersion":1,"dayId":702,
                                "reference":{"type":"HOTEL","title":"IT-TEST-#20-BOOKING-手工酒店",
                                "placeName":"杭州西湖区","referencePrice":688.00,"currency":"CNY"}}
                                """))
                .andExpect(status().isOk()).andExpect(jsonPath("$.content.replayed").value(false));
        mvc.perform(get("/web/itineraries/701/booking-references"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.content[0].sourceKind").value("MANUAL"));
    }

    private void cleanup() {
        jdbc.update("DELETE FROM itinerary_booking_reference");
        jdbc.update("DELETE FROM itinerary_command");
        jdbc.update("DELETE FROM itinerary_item");
        jdbc.update("DELETE FROM itinerary_day");
        jdbc.update("DELETE FROM itinerary_destination");
        jdbc.update("DELETE FROM itinerary");
        jdbc.update("DELETE FROM member WHERE name LIKE 'IT-TEST-#20-BOOKING-%'");
    }

    @Configuration
    @EnableTransactionManagement
    @MapperScan(basePackageClasses = {ItineraryMapper.class, BookingReferenceMapper.class})
    static class Config {
        @Bean DataSource dataSource() {
            return new DriverManagerDataSource(DATABASE.jdbcUrl(), DATABASE.username(), DATABASE.password());
        }

        @Bean SqlSessionFactoryBean sqlSessionFactory(DataSource dataSource) throws Exception {
            SqlSessionFactoryBean factory = new SqlSessionFactoryBean();
            factory.setDataSource(dataSource);
            PathMatchingResourcePatternResolver resources = new PathMatchingResourcePatternResolver();
            factory.setMapperLocations(concat(
                    resources.getResources("classpath:mapper/itinerary/*.xml"),
                    resources.getResources("classpath:mapper/bookingreference/*.xml")
            ));
            org.apache.ibatis.session.Configuration configuration = new org.apache.ibatis.session.Configuration();
            configuration.setMapUnderscoreToCamelCase(true);
            factory.setConfiguration(configuration);
            return factory;
        }

        @Bean DataSourceTransactionManager transactionManager(DataSource dataSource) {
            return new DataSourceTransactionManager(dataSource);
        }

        @Bean @Primary Clock clock() { return Clock.fixed(Instant.parse("2026-09-12T00:00:00Z"), ZoneOffset.UTC); }
        @Bean @Primary TestIds ids() { return new TestIds(); }
        @Bean ItineraryIdGenerator itineraryIdGenerator(TestIds ids) { return ids::next; }
        @Bean ItineraryRepository itineraryRepository(ItineraryMapper mapper) { return new MyBatisItineraryRepository(mapper); }
        @Bean ItineraryAccessPolicy itineraryAccessPolicy() { return new OwnerOnlyItineraryAccessPolicy(); }
        @Bean DefaultItineraryApplicationService itineraries(
                ItineraryRepository repository, ItineraryAccessPolicy access, ItineraryIdGenerator ids, Clock clock
        ) { return new DefaultItineraryApplicationService(repository, access, ids, new ItineraryCommandHasher(), clock); }
        @Bean BookingReferenceRepository references(BookingReferenceMapper mapper) { return new MyBatisBookingReferenceRepository(mapper); }
        @Bean CandidateTokenService candidateTokens() { return new DefaultCandidateTokenService("k".repeat(32)); }
        @Bean BookingReferenceSearchCache cache() { return new InMemoryCache(); }
        @Bean BookingReferenceSearchGateway gateway() { return query -> List.of(candidate(query.type())); }
        @Bean BookingReferenceApplicationService bookingReferenceApplicationService(
                BookingReferenceRepository repository, ItineraryArrangementApplicationService itineraries,
                BookingReferenceSearchGateway gateway, BookingReferenceSearchCache cache, CandidateTokenService tokens,
                ItineraryIdGenerator ids, Clock clock
        ) {
            return new DefaultBookingReferenceApplicationService(
                    repository, itineraries, gateway, cache, tokens, new BookingReferenceCommandHasher(), ids, clock,
                    Duration.ofMinutes(5), Duration.ofMinutes(30)
            );
        }
        @Bean CurrentMemberProvider currentMemberProvider() { return () -> 42L; }

        private static org.springframework.core.io.Resource[] concat(
                org.springframework.core.io.Resource[] first, org.springframework.core.io.Resource[] second
        ) {
            org.springframework.core.io.Resource[] result = new org.springframework.core.io.Resource[first.length + second.length];
            System.arraycopy(first, 0, result, 0, first.length);
            System.arraycopy(second, 0, result, first.length, second.length);
            return result;
        }

        private static BookingReferenceModels.CandidateDraft candidate(BookingReferenceModels.ReferenceType type) {
            return new BookingReferenceModels.CandidateDraft(
                    type, TEST_PREFIX + type + "参考", null, "杭州西湖区",
                    Instant.parse("2026-09-20T01:00:00Z"), Instant.parse("2026-09-20T04:00:00Z"),
                    BookingReferenceModels.SourceKind.EXTERNAL, "测试供应商", Instant.parse("2026-09-11T00:00:00Z"),
                    new BigDecimal("688.00"), "CNY", URI.create("https://provider.example.test/reference/1")
            );
        }
    }

    static final class TestIds {
        private final AtomicLong value = new AtomicLong(800L);
        long next() { return value.incrementAndGet(); }
    }

    static final class InMemoryCache implements BookingReferenceSearchCache {
        private final Map<BookingReferenceModels.SearchCacheKey, BookingReferenceModels.CachedSearch> values = new ConcurrentHashMap<>();
        @Override public Optional<BookingReferenceModels.CachedSearch> find(BookingReferenceModels.SearchCacheKey key) {
            return Optional.ofNullable(values.get(key));
        }
        @Override public void put(BookingReferenceModels.SearchCacheKey key, BookingReferenceModels.CachedSearch value, Duration ttl) {
            values.put(key, value);
        }
    }
}
