package com.jiawa.lyw.itineraryexecution.api;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jiawa.lyw.identity.application.MemberDirectoryApplicationService;
import com.jiawa.lyw.itinerary.infrastructure.ItineraryConfiguration;
import com.jiawa.lyw.itinerarycollaboration.infrastructure.ItineraryCollaborationConfiguration;
import com.jiawa.lyw.itineraryexpense.infrastructure.ItineraryExpenseConfiguration;
import com.jiawa.lyw.itineraryexpense.application.ItineraryExpenseApplicationService;
import com.jiawa.lyw.itineraryexpense.domain.ExpenseModels;
import com.jiawa.lyw.itineraryexecution.application.ItineraryExecutionApplicationService;
import com.jiawa.lyw.itineraryexecution.application.ExecutionCommand;
import com.jiawa.lyw.itineraryexecution.infrastructure.ItineraryExecutionConfiguration;
import com.jiawa.lyw.support.MySqlIntegrationDatabase;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mybatis.spring.SqlSessionFactoryBean;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.http.MediaType;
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
import java.util.List;
import java.util.Optional;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = ItineraryExecutionHttpIT.Config.class)
class ItineraryExecutionHttpIT {
    private static final MySqlIntegrationDatabase DATABASE = new MySqlIntegrationDatabase();
    @Autowired private DataSource dataSource;
    @Autowired private ItineraryExecutionApplicationService executions;
    @Autowired private ItineraryExpenseApplicationService expenses;
    @Autowired private DataSourceTransactionManager transactions;
    private JdbcTemplate jdbc;

    @BeforeEach
    void prepare() {
        jdbc = new JdbcTemplate(dataSource);
        jdbc.update("DELETE FROM itinerary_execution_record WHERE itinerary_id=100");
        jdbc.update("DELETE FROM itinerary_expense_command WHERE itinerary_id=100");
        jdbc.update("DELETE FROM itinerary_expense WHERE itinerary_id=100 AND replaces_expense_id IS NOT NULL");
        jdbc.update("DELETE FROM itinerary_expense WHERE itinerary_id=100");
        jdbc.update("DELETE FROM itinerary_item_place WHERE itinerary_id=100");
        jdbc.update("DELETE FROM itinerary_item WHERE itinerary_id=100");
        jdbc.update("DELETE FROM itinerary WHERE id=100");
        jdbc.update("DELETE FROM member WHERE id IN (42,84)");
        jdbc.update("INSERT INTO member(id,name) VALUES(42,'IT-TEST-#23-owner')");
        jdbc.update("INSERT INTO member(id,name) VALUES(84,'IT-TEST-#23-reader')");
        jdbc.update("""
                INSERT INTO itinerary(id,owner_member_id,title,start_date,end_date,time_zone,base_currency,status,version)
                VALUES(100,42,'IT-TEST-#23-trip','2026-10-01','2026-10-02','Asia/Shanghai','CNY','DRAFT',1)
                """);
        jdbc.update("INSERT INTO itinerary_day(id,itinerary_id,day_date) VALUES(200,100,'2026-10-01')");
        jdbc.update("INSERT INTO itinerary_item(id,itinerary_id,itinerary_day_id,title,place_name,position) VALUES(300,100,200,'计划西湖','杭州',1024)");
        jdbc.update("""
                INSERT INTO itinerary_collaboration_member
                (id, itinerary_id, member_id, role, state, invited_by_member_id, invited_at, accepted_at)
                VALUES (1001,100,84,'READER','ACTIVE',42,CURRENT_TIMESTAMP(3),CURRENT_TIMESTAMP(3))
                """);
    }

    @AfterAll
    static void close() {
        DATABASE.close();
    }

    @Test
    void onlyActiveTripRecordsAVisitOnceAndDoesNotModifyThePlan() throws Exception {
        MockMvc mvc = mvc(42);
        String request = """
                {"commandId":"00000000-0000-0000-0000-000000002301",
                 "plannedItemId":"300","placeName":"测试数据：西湖东","experience":"测试数据：观景",
                 "visitedAt":"2026-10-01T02:00:00Z"}
                """;
        mvc.perform(post("/web/itineraries/100/execution-records").contentType(MediaType.APPLICATION_JSON)
                .content(request)).andExpect(status().isBadRequest());
        jdbc.update("UPDATE itinerary SET status='IN_PROGRESS' WHERE id=100");
        mvc.perform(post("/web/itineraries/100/execution-records").contentType(MediaType.APPLICATION_JSON)
                .content(request)).andExpect(status().isOk()).andExpect(jsonPath("$.content.replayed").value(false));
        mvc.perform(post("/web/itineraries/100/execution-records").contentType(MediaType.APPLICATION_JSON)
                .content(request)).andExpect(status().isOk()).andExpect(jsonPath("$.content.replayed").value(true));
        jdbc.update("UPDATE itinerary SET status='COMPLETED' WHERE id=100");
        mvc.perform(get("/web/itineraries/100/execution-comparison")).andExpect(status().isOk())
                .andExpect(jsonPath("$.content.planned[0].placeName").value("杭州"))
                .andExpect(jsonPath("$.content.actual.length()").value(1))
                .andExpect(jsonPath("$.content.actual[0].placeName").value("测试数据：西湖东"));
        mvc(99).perform(get("/web/itineraries/100/execution-comparison")).andExpect(status().isNotFound());
    }

    @Test
    void linkedPersonalExpenseIsAtomicAndVisibleOnlyToThePayer() throws Exception {
        jdbc.update("UPDATE itinerary SET status='IN_PROGRESS' WHERE id=100");
        String request = """
                {"commandId":"00000000-0000-0000-0000-000000002302",
                 "plannedItemId":"300","placeName":"测试数据：实际西湖",
                 "experience":"测试数据：实际体验","visitedAt":"2026-10-01T02:00:00Z",
                 "expense":{"commandId":"00000000-0000-0000-0000-000000002302",
                   "type":"ACTUAL","category":"FOOD","visibility":"PERSONAL",
                   "description":"测试数据：私人费用","amount":24.50,"currency":"CNY",
                   "participantMemberIds":[]}}
                """;
        MockMvc owner = mvc(42);
        owner.perform(post("/web/itineraries/100/execution-records").contentType(MediaType.APPLICATION_JSON)
                .content(request)).andExpect(status().isOk());
        owner.perform(post("/web/itineraries/100/execution-records").contentType(MediaType.APPLICATION_JSON)
                .content(request)).andExpect(status().isOk()).andExpect(jsonPath("$.content.replayed").value(true));
        jdbc.update("UPDATE itinerary SET status='COMPLETED' WHERE id=100");
        owner.perform(get("/web/itineraries/100/execution-comparison")).andExpect(status().isOk())
                .andExpect(jsonPath("$.content.actual[0].actualCost").value(24.50));
        mvc(84).perform(get("/web/itineraries/100/execution-comparison")).andExpect(status().isOk())
                .andExpect(jsonPath("$.content.actual[0].actualCost").doesNotExist());
        long expenseId = jdbc.queryForObject("SELECT expense_id FROM itinerary_execution_record WHERE itinerary_id=100", Long.class);
        expenses.correct(42, 100, expenseId, new ExpenseModels.Command(
                java.util.UUID.fromString("00000000-0000-0000-0000-000000002399"),
                ExpenseModels.ExpenseType.ACTUAL, ExpenseModels.Category.FOOD, ExpenseModels.Visibility.PERSONAL,
                "测试数据：更正", new java.math.BigDecimal("30.00"), "CNY", List.of()));
        expenses.create(42, 100, new ExpenseModels.Command(
                java.util.UUID.fromString("00000000-0000-0000-0000-000000002397"),
                ExpenseModels.ExpenseType.ACTUAL, ExpenseModels.Category.FOOD, ExpenseModels.Visibility.PERSONAL,
                "测试数据：独立费用", new java.math.BigDecimal("10.00"), "CNY", List.of()));
        owner.perform(get("/web/itineraries/100/execution-comparison")).andExpect(status().isOk())
                .andExpect(jsonPath("$.content.actual[0].actualCost").value(30.00))
                .andExpect(jsonPath("$.content.actualCosts.CNY").value(40.00));
        mvc(84).perform(get("/web/itineraries/100/execution-comparison")).andExpect(status().isOk())
                .andExpect(jsonPath("$.content.actual[0].actualCost").doesNotExist())
                .andExpect(jsonPath("$.content.actualCosts.CNY").doesNotExist());
        expenses.create(42, 100, new ExpenseModels.Command(
                java.util.UUID.fromString("00000000-0000-0000-0000-000000002396"),
                ExpenseModels.ExpenseType.ACTUAL, ExpenseModels.Category.FOOD, ExpenseModels.Visibility.SHARED,
                "测试数据：共同费用", new java.math.BigDecimal("5.00"), "CNY", List.of(84L)));
        owner.perform(get("/web/itineraries/100/execution-comparison")).andExpect(status().isOk())
                .andExpect(jsonPath("$.content.actualCosts.CNY").value(45.00));
        mvc(84).perform(get("/web/itineraries/100/execution-comparison")).andExpect(status().isOk())
                .andExpect(jsonPath("$.content.actualCosts.CNY").value(5.00))
                .andExpect(jsonPath("$.content.actual[0].actualCost").doesNotExist());
    }

    @Test
    void inProgressOverviewShowsTodayInTripTimezoneAndRecordedVisits() throws Exception {
        jdbc.update("UPDATE itinerary SET status='IN_PROGRESS' WHERE id=100");
        MockMvc owner = mvc(42);
        owner.perform(get("/web/itineraries/100/execution-overview"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.today").value("2026-10-01"))
                .andExpect(jsonPath("$.content.planned[0].itemId").value("300"))
                .andExpect(jsonPath("$.content.visits.length()").value(0));
        mvc(99).perform(get("/web/itineraries/100/execution-overview"))
                .andExpect(status().isNotFound());
    }

    @Test
    void confirmedPlaceIsPreferredOverOlderFreeTextInOverviewAndComparison() throws Exception {
        jdbc.update("INSERT INTO itinerary_item_place(item_id,itinerary_id,source,name,longitude,latitude,coordinate_system,confirmed_at,updated_at) " +
                "VALUES (300,100,'MANUAL','测试数据：确认地点',120.1,30.2,'GCJ02',NOW(3),NOW(3))");
        jdbc.update("UPDATE itinerary SET status='IN_PROGRESS' WHERE id=100");
        mvc(42).perform(get("/web/itineraries/100/execution-overview")).andExpect(status().isOk())
                .andExpect(jsonPath("$.content.planned[0].placeName").value("测试数据：确认地点"));
        jdbc.update("UPDATE itinerary SET status='COMPLETED' WHERE id=100");
        mvc(42).perform(get("/web/itineraries/100/execution-comparison")).andExpect(status().isOk())
                .andExpect(jsonPath("$.content.planned[0].placeName").value("测试数据：确认地点"));
    }

    @Test
    void visitAndExpenseRollbackTogether() {
        jdbc.update("UPDATE itinerary SET status='IN_PROGRESS' WHERE id=100");
        var id = java.util.UUID.fromString("00000000-0000-0000-0000-000000002398");
        var cost = new ExpenseModels.Command(id, ExpenseModels.ExpenseType.ACTUAL, ExpenseModels.Category.FOOD,
                ExpenseModels.Visibility.PERSONAL, "测试数据", new java.math.BigDecimal("10.00"), "CNY", List.of());
        new org.springframework.transaction.support.TransactionTemplate(transactions).executeWithoutResult(tx -> {
            executions.create(42, 100, new ExecutionCommand(id, 300L, "测试数据", "测试数据",
                    java.time.Instant.parse("2026-10-01T02:00:00Z"), cost));
            tx.setRollbackOnly();
        });
        org.junit.jupiter.api.Assertions.assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM itinerary_expense WHERE itinerary_id=100", Integer.class));
        org.junit.jupiter.api.Assertions.assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM itinerary_execution_record WHERE itinerary_id=100", Integer.class));
    }

    private MockMvc mvc(long actor) {
        return MockMvcBuilders.standaloneSetup(new ItineraryExecutionController(executions, () -> actor))
                .setControllerAdvice(new ItineraryExecutionExceptionHandler())
                .setMessageConverters(new MappingJackson2HttpMessageConverter(new ObjectMapper().findAndRegisterModules()
                        .disable(com.fasterxml.jackson.databind.SerializationFeature.WRITE_DATES_AS_TIMESTAMPS)))
                .build();
    }

    @Configuration
    @EnableTransactionManagement(proxyTargetClass = true)
    @Import({ItineraryConfiguration.class, ItineraryCollaborationConfiguration.class,
            ItineraryExpenseConfiguration.class, ItineraryExecutionConfiguration.class})
    static class Config {
        @Bean DataSource dataSource() {
            return new DriverManagerDataSource(DATABASE.jdbcUrl(), DATABASE.username(), DATABASE.password());
        }

        @Bean SqlSessionFactoryBean sqlSessionFactory(DataSource dataSource) throws Exception {
            var factory = new SqlSessionFactoryBean();
            factory.setDataSource(dataSource);
            factory.setMapperLocations(new PathMatchingResourcePatternResolver().getResources("classpath*:mapper/**/*.xml"));
            var configuration = new org.apache.ibatis.session.Configuration();
            configuration.setMapUnderscoreToCamelCase(true);
            factory.setConfiguration(configuration);
            return factory;
        }

        @Bean DataSourceTransactionManager transactionManager(DataSource dataSource) {
            return new DataSourceTransactionManager(dataSource);
        }
        @Bean Clock clock() { return Clock.fixed(java.time.Instant.parse("2026-10-01T02:00:00Z"), java.time.ZoneOffset.UTC); }
        @Bean ObjectMapper objectMapper() { return new ObjectMapper().findAndRegisterModules(); }
        @Bean MemberDirectoryApplicationService directory() {
            return new MemberDirectoryApplicationService() {
                @Override public Optional<MemberEntry> findVerifiedByEmail(String email) { return Optional.empty(); }
                @Override public List<MemberEntry> findByIds(List<Long> ids) {
                    return ids.stream().map(id -> new MemberEntry(id, "IT-TEST-#23-member-" + id)).toList();
                }
            };
        }
    }
}
