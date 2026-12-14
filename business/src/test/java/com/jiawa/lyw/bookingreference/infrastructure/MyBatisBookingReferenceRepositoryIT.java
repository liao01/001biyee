package com.jiawa.lyw.bookingreference.infrastructure;

import com.jiawa.lyw.bookingreference.application.BookingReferenceRepository;
import com.jiawa.lyw.bookingreference.domain.BookingReferenceModels;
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
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;
import org.springframework.transaction.annotation.EnableTransactionManagement;

import javax.sql.DataSource;
import java.math.BigDecimal;
import java.net.URI;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = MyBatisBookingReferenceRepositoryIT.Config.class)
class MyBatisBookingReferenceRepositoryIT {
    private static final MySqlIntegrationDatabase DATABASE = new MySqlIntegrationDatabase();
    private static final String TEST_PREFIX = "IT-TEST-#20-BOOKING-";

    @Autowired
    private BookingReferenceRepository repository;
    @Autowired
    private DataSource dataSource;
    private JdbcTemplate jdbc;

    @BeforeEach
    void prepare() {
        jdbc = new JdbcTemplate(dataSource);
        cleanup();
        jdbc.update("INSERT INTO member (id, name, email, email_verified_at, account_status) "
                        + "VALUES (42, ?, 'booking-reference@example.com', CURRENT_TIMESTAMP(3), 'ACTIVE')",
                TEST_PREFIX + "member");
        jdbc.update("INSERT INTO itinerary "
                        + "(id, owner_member_id, title, start_date, end_date, time_zone, base_currency, status, version) "
                        + "VALUES (701, 42, ?, '2026-09-01', '2026-09-02', 'Asia/Shanghai', 'CNY', 'DRAFT', 1)",
                TEST_PREFIX + "itinerary");
        jdbc.update("INSERT INTO itinerary_day (id, itinerary_id, day_date) VALUES (702, 701, '2026-09-01')");
        jdbc.update("INSERT INTO itinerary_item "
                        + "(id, itinerary_id, itinerary_day_id, title, position) "
                        + "VALUES (703, 701, 702, ?, 1024)",
                TEST_PREFIX + "item");
    }

    @AfterEach
    void cleanupAndVerify() {
        cleanup();
        assertEquals(0, jdbc.queryForObject(
                "SELECT COUNT(*) FROM itinerary_booking_reference", Integer.class
        ));
        assertEquals(0, jdbc.queryForObject(
                "SELECT COUNT(*) FROM member WHERE name LIKE 'IT-TEST-#20-BOOKING-%'", Integer.class
        ));
    }

    @AfterAll
    static void closeDatabase() {
        DATABASE.close();
    }

    @Test
    void persistsAndReadsTheConfirmedSupplierIndependentSnapshot() {
        UUID commandId = UUID.fromString("00000000-0000-0000-0000-000000002031");
        assertTrue(repository.findByConfirmationCommand(commandId).isEmpty());

        repository.insert(new BookingReferenceModels.NewConfirmedReference(
                704, 701, 702, 703, candidate(), commandId, "a".repeat(64), 42,
                Instant.parse("2026-09-01T01:00:00Z")
        ));

        BookingReferenceModels.ConfirmedReference found = repository
                .findByConfirmationCommand(commandId).orElseThrow();
        assertEquals(704, found.id());
        assertEquals(BookingReferenceModels.ReferenceType.HOTEL, found.value().type());
        assertEquals(BookingReferenceModels.SourceKind.EXTERNAL, found.value().sourceKind());
        assertEquals("CNY", found.value().currency());
        assertEquals(URI.create("https://provider.example.test/hotel/1"), found.value().externalUrl());
        assertEquals(List.of(found), repository.findByItinerary(701));
    }

    private BookingReferenceModels.CandidateDraft candidate() {
        return new BookingReferenceModels.CandidateDraft(
                BookingReferenceModels.ReferenceType.HOTEL, TEST_PREFIX + "酒店", "双床房", "杭州西湖区",
                Instant.parse("2026-09-01T06:00:00Z"), Instant.parse("2026-09-02T04:00:00Z"),
                BookingReferenceModels.SourceKind.EXTERNAL, "测试供应商", Instant.parse("2026-08-31T12:00:00Z"),
                new BigDecimal("688.00"), "CNY", URI.create("https://provider.example.test/hotel/1")
        );
    }

    private void cleanup() {
        jdbc.update("DELETE FROM itinerary_booking_reference");
        jdbc.update("DELETE FROM itinerary_item");
        jdbc.update("DELETE FROM itinerary_day");
        jdbc.update("DELETE FROM itinerary");
        jdbc.update("DELETE FROM member WHERE name LIKE 'IT-TEST-#20-BOOKING-%'");
    }

    @Configuration
    @EnableTransactionManagement
    @MapperScan(basePackageClasses = BookingReferenceMapper.class)
    static class Config {
        @Bean
        DataSource dataSource() {
            return new DriverManagerDataSource(DATABASE.jdbcUrl(), DATABASE.username(), DATABASE.password());
        }

        @Bean
        SqlSessionFactoryBean sqlSessionFactory(DataSource dataSource) throws Exception {
            SqlSessionFactoryBean factory = new SqlSessionFactoryBean();
            factory.setDataSource(dataSource);
            factory.setMapperLocations(new PathMatchingResourcePatternResolver()
                    .getResources("classpath:mapper/bookingreference/*.xml"));
            org.apache.ibatis.session.Configuration configuration = new org.apache.ibatis.session.Configuration();
            configuration.setMapUnderscoreToCamelCase(true);
            factory.setConfiguration(configuration);
            return factory;
        }

        @Bean
        DataSourceTransactionManager transactionManager(DataSource dataSource) {
            return new DataSourceTransactionManager(dataSource);
        }

        @Bean
        BookingReferenceRepository bookingReferenceRepository(BookingReferenceMapper mapper) {
            return new MyBatisBookingReferenceRepository(mapper);
        }
    }
}
