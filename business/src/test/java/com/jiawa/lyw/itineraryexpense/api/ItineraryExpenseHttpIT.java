package com.jiawa.lyw.itineraryexpense.api;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jiawa.lyw.identity.application.MemberDirectoryApplicationService;
import com.jiawa.lyw.itinerary.infrastructure.ItineraryConfiguration;
import com.jiawa.lyw.itinerarycollaboration.infrastructure.ItineraryCollaborationConfiguration;
import com.jiawa.lyw.itineraryexpense.application.ItineraryExpenseApplicationService;
import com.jiawa.lyw.itineraryexpense.domain.ExpenseModels.Category;
import com.jiawa.lyw.itineraryexpense.domain.ExpenseModels.Command;
import com.jiawa.lyw.itineraryexpense.domain.ExpenseModels.ExpenseType;
import com.jiawa.lyw.itineraryexpense.infrastructure.ItineraryExpenseConfiguration;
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
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import org.springframework.transaction.support.TransactionTemplate;

import javax.sql.DataSource;
import java.math.BigDecimal;
import java.time.Clock;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = ItineraryExpenseHttpIT.Config.class)
class ItineraryExpenseHttpIT {
    private static final MySqlIntegrationDatabase DATABASE = new MySqlIntegrationDatabase();
    private static final String ROOT = "/web/itineraries/{itineraryId}/expenses";
    private static final ObjectMapper JSON = new ObjectMapper().findAndRegisterModules();
    @Autowired private DataSource dataSource;
    @Autowired private ItineraryExpenseApplicationService expenses;
    @Autowired private DataSourceTransactionManager transactionManager;

    @BeforeEach
    void prepare() {
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        jdbc.update("DELETE FROM itinerary_expense_command WHERE itinerary_id = 100");
        // Remove child corrections before their predecessors.
        jdbc.update("DELETE FROM itinerary_expense WHERE itinerary_id = 100 ORDER BY id DESC");
        jdbc.update("DELETE FROM itinerary WHERE id IN (100, 200)");
        jdbc.update("DELETE FROM member WHERE id IN (42, 84, 88, 92)");
        jdbc.update("""
                INSERT INTO member (id, name) VALUES
                (42, 'IT-TEST-#22-owner'), (84, 'IT-TEST-#22-reader'),
                (88, 'IT-TEST-#22-editor'), (92, 'IT-TEST-#22-invitee')
                """);
        jdbc.update("""
                INSERT INTO itinerary
                (id, owner_member_id, title, start_date, end_date, time_zone, base_currency, status, version)
                VALUES (100, 42, 'IT-TEST-#22-trip', '2026-09-12', '2026-09-13',
                        'Asia/Shanghai', 'CNY', 'IN_PROGRESS', 1)
                """);
        jdbc.update("""
                INSERT INTO itinerary_collaboration_member
                (id, itinerary_id, member_id, role, state, invited_by_member_id, invited_at, accepted_at)
                VALUES (1001, 100, 84, 'READER', 'ACTIVE', 42, CURRENT_TIMESTAMP(3), CURRENT_TIMESTAMP(3)),
                       (1002, 100, 88, 'EDITOR', 'ACTIVE', 42, CURRENT_TIMESTAMP(3), CURRENT_TIMESTAMP(3)),
                       (1003, 100, 92, 'EDITOR', 'INVITED', 42, CURRENT_TIMESTAMP(3), NULL)
                """);
    }

    @AfterAll
    static void closeDatabase() {
        DATABASE.close();
    }

    @Test
    void sharedExpenseCanBeReadButNotWrittenByReaderAndPersonalExpenseStaysPrivate() throws Exception {
        var editor = mvc(88);
        create(editor, request("ACTUAL", "PERSONAL", "14.00", "[]"))
                .andExpect(status().isOk());
        String command = request("ACTUAL", "SHARED", "10.00", "[\"88\",\"84\",\"42\"]");
        var created = create(editor, command).andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.content.entry.shares[0].memberId").value("42"))
                .andExpect(jsonPath("$.content.entry.shares[0].amount").value("3.34"));
        String id = entryId(created);
        create(editor, command).andExpect(status().isOk())
                .andExpect(jsonPath("$.content.replayed").value(true))
                .andExpect(jsonPath("$.content.entry.id").value(id));
        create(editor, command.replace("10.00", "11.00")).andExpect(status().isConflict());

        var reader = mvc(84);
        reader.perform(get(ROOT, 100)).andExpect(status().isOk())
                .andExpect(jsonPath("$.content.entries.length()").value(1))
                .andExpect(jsonPath("$.content.entries[0].id").value(id))
                .andExpect(jsonPath("$.content.settlements[0].amount").value("3.33"));
        create(reader, request("ACTUAL", "PERSONAL", "14.00", "[]")).andExpect(status().isNotFound());
        mvc(92).perform(get(ROOT, 100)).andExpect(status().isNotFound());
        create(editor, request("ACTUAL", "SHARED", "1.00", "[\"92\"]"))
                .andExpect(status().isBadRequest());
        create(editor, request("ACTUAL", "SHARED", "1.00", "[84.1]"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.content.errorCode").value("INVALID_PARTICIPANT"));
    }

    @Test
    void participantDoesNotReceivePartialSettlementBetweenOtherMembers() throws Exception {
        create(mvc(42), request("ACTUAL", "SHARED", "10.00", "[\"84\",\"88\"]"))
                .andExpect(status().isOk());
        create(mvc(42), request("ACTUAL", "SHARED", "5.00", "[\"88\"]"))
                .andExpect(status().isOk());
        mvc(84).perform(get(ROOT, 100)).andExpect(status().isOk())
                .andExpect(jsonPath("$.content.settlements.length()").value(1))
                .andExpect(jsonPath("$.content.settlements[0].fromMemberId").value("84"))
                .andExpect(jsonPath("$.content.settlements[0].toMemberId").value("42"))
                .andExpect(jsonPath("$.content.settlements[0].amount").value("5.00"))
                .andExpect(jsonPath("$.content.balances.length()").value(1))
                .andExpect(jsonPath("$.content.balances[0].memberId").value("84"));
        mvc(88).perform(get(ROOT, 100)).andExpect(status().isOk())
                .andExpect(jsonPath("$.content.settlements.length()").value(1))
                .andExpect(jsonPath("$.content.settlements[0].amount").value("10.00"))
                .andExpect(jsonPath("$.content.balances.length()").value(1))
                .andExpect(jsonPath("$.content.balances[0].memberId").value("88"));
    }

    @Test
    void settlementUsesVisiblePairwiseSharesWithoutChangingOtherMembersObligations() throws Exception {
        String first = request("ACTUAL", "SHARED", "10.00", "[\"88\"]");
        String second = request("ACTUAL", "SHARED", "10.00", "[\"84\"]");
        create(mvc(42), first).andExpect(status().isOk());
        create(mvc(42), first).andExpect(status().isOk()).andExpect(jsonPath("$.content.replayed").value(true));
        create(mvc(88), second).andExpect(status().isOk());
        mvc(42).perform(get(ROOT, 100)).andExpect(status().isOk())
                .andExpect(jsonPath("$.content.settlements.length()").value(1))
                .andExpect(jsonPath("$.content.settlements[0].fromMemberId").value("88"))
                .andExpect(jsonPath("$.content.settlements[0].toMemberId").value("42"));
        mvc(88).perform(get(ROOT, 100)).andExpect(status().isOk())
                .andExpect(jsonPath("$.content.settlements.length()").value(2))
                .andExpect(jsonPath("$.content.settlements[0].fromMemberId").value("88"))
                .andExpect(jsonPath("$.content.settlements[0].toMemberId").value("42"))
                .andExpect(jsonPath("$.content.settlements[1].fromMemberId").value("84"))
                .andExpect(jsonPath("$.content.settlements[1].toMemberId").value("88"));
        mvc(84).perform(get(ROOT, 100)).andExpect(status().isOk())
                .andExpect(jsonPath("$.content.settlements.length()").value(1))
                .andExpect(jsonPath("$.content.settlements[0].fromMemberId").value("84"))
                .andExpect(jsonPath("$.content.settlements[0].toMemberId").value("88"));
    }

    @Test
    void sharedExpenseIsVisibleOnlyToCurrentPayerAndParticipantsAcrossCorrections() throws Exception {
        var editor = mvc(88);
        String original = entryId(create(editor, request("ACTUAL", "SHARED", "9.00", "[\"42\"]"))
                .andExpect(status().isOk()));
        mvc(84).perform(get(ROOT, 100)).andExpect(status().isOk())
                .andExpect(jsonPath("$.content.entries.length()").value(0))
                .andExpect(jsonPath("$.content.totals.length()").value(0))
                .andExpect(jsonPath("$.content.settlements.length()").value(0));
        mvc(42).perform(get(ROOT, 100)).andExpect(status().isOk())
                .andExpect(jsonPath("$.content.entries[0].id").value(original));
        mvc(42).perform(get(ROOT + "/{id}/history", 100, original)).andExpect(status().isNotFound());
        mvc(42).perform(post(ROOT + "/{id}/corrections", 100, original)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(request("ACTUAL", "SHARED", "11.00", "[\"42\"]")))
                .andExpect(status().isNotFound());
        editor.perform(post(ROOT + "/{id}/corrections", 100, original)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(request("ACTUAL", "SHARED", "11.00", "[\"84\"]")))
                .andExpect(status().isOk());
        mvc(42).perform(get(ROOT, 100)).andExpect(status().isOk())
                .andExpect(jsonPath("$.content.entries.length()").value(0))
                .andExpect(jsonPath("$.content.totals.length()").value(0));
        mvc(84).perform(get(ROOT, 100)).andExpect(status().isOk())
                .andExpect(jsonPath("$.content.entries.length()").value(1))
                .andExpect(jsonPath("$.content.totals[0].amount").value("11.00"));
        editor.perform(get(ROOT + "/{id}/history", 100, original)).andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(2));
        new JdbcTemplate(dataSource).update("UPDATE itinerary_collaboration_member SET state = 'REMOVED' WHERE member_id = 84 AND itinerary_id = 100");
        mvc(84).perform(get(ROOT, 100)).andExpect(status().isNotFound());
    }

    @Test
    void correctionReplacesCurrentTotalAndPreservesOriginalForPayer() throws Exception {
        var owner = mvc(42);
        String id = entryId(create(owner, request("ESTIMATED", "PERSONAL", "3.00", "[]"))
                .andExpect(status().isOk()));
        String correction = request("ESTIMATED", "PERSONAL", "5.00", "[]");
        var update = post(ROOT + "/{id}/corrections", 100, id)
                .contentType(MediaType.APPLICATION_JSON).content(correction);
        owner.perform(update).andExpect(status().isOk())
                .andExpect(jsonPath("$.content.entry.replacesExpenseId").value(id));
        owner.perform(update).andExpect(status().isOk()).andExpect(jsonPath("$.content.replayed").value(true));
        owner.perform(get(ROOT, 100)).andExpect(status().isOk())
                .andExpect(jsonPath("$.content.entries.length()").value(1))
                .andExpect(jsonPath("$.content.totals[0].amount").value("5.00"));
        owner.perform(get(ROOT + "/{id}/history", 100, id)).andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].amount").value("3.00"))
                .andExpect(jsonPath("$.content[1].amount").value("5.00"));
        mvc(88).perform(get(ROOT + "/{id}/history", 100, id)).andExpect(status().isNotFound());
        owner.perform(post(ROOT + "/{id}/corrections", 100, id)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(request("ESTIMATED", "PERSONAL", "8.00", "[]")))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.content.errorCode").value("EXPENSE_ALREADY_CORRECTED"));
    }

    @Test
    void rejectsForeignCurrencyAndActualExpenseWhileDraftWithoutPersistingThem() throws Exception {
        var owner = mvc(42);
        create(owner, request("ACTUAL", "PERSONAL", "14.00", "[]").replace("CNY", "EUR"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.content.errorCode").value("CURRENCY_MISMATCH"));
        new JdbcTemplate(dataSource).update("UPDATE itinerary SET status = 'DRAFT' WHERE id = 100");
        create(owner, request("ACTUAL", "PERSONAL", "14.00", "[]"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.content.errorCode").value("EXPENSE_STATUS_NOT_ALLOWED"));
        owner.perform(get(ROOT, 100)).andExpect(status().isOk())
                .andExpect(jsonPath("$.content.writableTypes.length()").value(1))
                .andExpect(jsonPath("$.content.writableTypes[0]").value("ESTIMATED"))
                .andExpect(jsonPath("$.content.entries.length()").value(0));
    }

    @Test
    void concurrentIdenticalCommandsProduceOneSharedExpense() throws Exception {
        var owner = mvc(42);
        String command = request("ACTUAL", "SHARED", "1.00", "[\"42\",\"84\"]");
        var executor = Executors.newFixedThreadPool(2);
        var ready = new CountDownLatch(2);
        var start = new CountDownLatch(1);
        try {
            java.util.concurrent.Callable<String> write = () -> {
                ready.countDown();
                if (!start.await(5, TimeUnit.SECONDS)) {
                    throw new IllegalStateException("Workers did not start together");
                }
                return entryId(create(owner, command).andExpect(status().isOk()));
            };
            var first = executor.submit(write);
            var second = executor.submit(write);
            org.junit.jupiter.api.Assertions.assertTrue(ready.await(5, TimeUnit.SECONDS));
            start.countDown();
            assertEquals(first.get(15, TimeUnit.SECONDS), second.get(15, TimeUnit.SECONDS));
        } finally {
            executor.shutdownNow();
        }
        mvc(84).perform(get(ROOT, 100)).andExpect(status().isOk())
                .andExpect(jsonPath("$.content.entries.length()").value(1))
                .andExpect(jsonPath("$.content.settlements[0].amount").value("0.50"));
    }

    @Test
    void expenseAndIdempotencyRecordRollBackWithCallingTransaction() throws Exception {
        UUID commandId = UUID.randomUUID();
        var command = new Command(commandId, ExpenseType.ACTUAL, Category.FOOD, null,
                "IT-TEST-#22-rollback", new BigDecimal("14.00"), "CNY", List.of());
        new TransactionTemplate(transactionManager).executeWithoutResult(transaction -> {
            expenses.create(42, 100, command);
            transaction.setRollbackOnly();
        });
        var owner = mvc(42);
        owner.perform(get(ROOT, 100)).andExpect(status().isOk())
                .andExpect(jsonPath("$.content.entries.length()").value(0));
        org.junit.jupiter.api.Assertions.assertFalse(expenses.create(42, 100, command).replayed());
    }

    private MockMvc mvc(long memberId) {
        return MockMvcBuilders.standaloneSetup(new ItineraryExpenseController(expenses, () -> memberId))
                .setControllerAdvice(new ItineraryExpenseExceptionHandler())
                .setMessageConverters(new MappingJackson2HttpMessageConverter(JSON))
                .build();
    }

    private ResultActions create(MockMvc mvc, String command) throws Exception {
        return mvc.perform(post(ROOT, 100).contentType(MediaType.APPLICATION_JSON).content(command));
    }

    private String entryId(ResultActions response) throws Exception {
        return JSON.readTree(response.andReturn().getResponse().getContentAsString())
                .path("content").path("entry").path("id").asText();
    }

    private String request(String type, String visibility, String amount, String participantIds) {
        return """
                {"commandId":"%s","type":"%s","visibility":"%s","category":"FOOD",
                 "amount":"%s","currency":"CNY","participantMemberIds":%s}
                """.formatted(UUID.randomUUID(), type, visibility, amount, participantIds);
    }

    @Configuration
    @EnableTransactionManagement(proxyTargetClass = true)
    @Import({ItineraryConfiguration.class, ItineraryCollaborationConfiguration.class, ItineraryExpenseConfiguration.class})
    static class Config {
        @Bean DataSource dataSource() {
            return new DriverManagerDataSource(DATABASE.jdbcUrl(), DATABASE.username(), DATABASE.password());
        }

        @Bean SqlSessionFactoryBean sqlSessionFactory(DataSource dataSource) throws Exception {
            var factory = new SqlSessionFactoryBean();
            factory.setDataSource(dataSource);
            factory.setMapperLocations(new PathMatchingResourcePatternResolver()
                    .getResources("classpath*:mapper/itinerary*/**/*.xml"));
            var configuration = new org.apache.ibatis.session.Configuration();
            configuration.setMapUnderscoreToCamelCase(true);
            factory.setConfiguration(configuration);
            return factory;
        }

        @Bean DataSourceTransactionManager transactionManager(DataSource dataSource) {
            return new DataSourceTransactionManager(dataSource);
        }

        @Bean Clock clock() { return Clock.systemUTC(); }

        @Bean MemberDirectoryApplicationService directory() {
            return new MemberDirectoryApplicationService() {
                @Override public Optional<MemberEntry> findVerifiedByEmail(String email) { return Optional.empty(); }
                @Override public List<MemberEntry> findByIds(List<Long> ids) {
                    return ids.stream().map(id -> new MemberEntry(id, id == 84L ? null : "IT-TEST-#22-member-" + id))
                            .toList();
                }
            };
        }
    }
}
