package com.jiawa.lyw.itinerarycollaboration.infrastructure;

import com.jiawa.lyw.itinerarycollaboration.application.CollaborationRepository;
import com.jiawa.lyw.itinerarycollaboration.domain.CollaborationModels.ChangeType;
import com.jiawa.lyw.itinerarycollaboration.domain.CollaborationModels.MemberRole;
import com.jiawa.lyw.itinerarycollaboration.domain.CollaborationModels.MemberState;
import com.jiawa.lyw.itinerarycollaboration.domain.CollaborationModels.NotificationType;
import com.jiawa.lyw.support.MySqlIntegrationDatabase;
import org.apache.ibatis.annotations.Mapper;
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
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import javax.sql.DataSource;
import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = CollaborationRepositoryIT.Config.class)
class CollaborationRepositoryIT {
    private static final MySqlIntegrationDatabase DATABASE = new MySqlIntegrationDatabase();
    private static final Instant NOW = Instant.parse("2026-09-12T12:00:00Z");

    @Autowired
    private CollaborationRepository repository;
    @Autowired
    private DataSource dataSource;
    private JdbcTemplate jdbc;

    @BeforeEach
    void setUp() {
        jdbc = new JdbcTemplate(dataSource);
        jdbc.update("DELETE FROM itinerary_collaboration_notification");
        jdbc.update("DELETE FROM itinerary_member_change");
        jdbc.update("DELETE FROM itinerary_collaboration_command");
        jdbc.update("DELETE FROM itinerary_collaboration_member");
        jdbc.update("DELETE FROM itinerary");
        jdbc.update("DELETE FROM member");
        jdbc.update(
                "INSERT INTO member (id, name, email, email_verified_at, account_status) VALUES "
                        + "(42, 'IT-TEST-#21-owner', 'it21-owner@example.com', CURRENT_TIMESTAMP(3), 'ACTIVE'), "
                        + "(88, 'IT-TEST-#21-invitee', 'it21-invitee@example.com', CURRENT_TIMESTAMP(3), 'ACTIVE')"
        );
        jdbc.update(
                "INSERT INTO itinerary "
                        + "(id, owner_member_id, title, start_date, end_date, time_zone, base_currency, status, version) "
                        + "VALUES (100, 42, 'IT-TEST-#21-协作行程', '2026-09-12', '2026-09-13', 'Asia/Shanghai', 'CNY', 'DRAFT', 1)"
        );
    }

    @AfterEach
    void tearDown() {
        jdbc.update("DELETE FROM itinerary_collaboration_notification");
        jdbc.update("DELETE FROM itinerary_member_change");
        jdbc.update("DELETE FROM itinerary_collaboration_command");
        jdbc.update("DELETE FROM itinerary_collaboration_member");
        jdbc.update("DELETE FROM itinerary");
        jdbc.update("DELETE FROM member WHERE name LIKE 'IT-TEST-#21-%'");
    }

    @AfterAll
    static void closeDatabase() {
        DATABASE.close();
    }

    @Test
    void persistsMemberLocksUniqueCommandsChangesAndNotifications() {
        repository.insertMember(new CollaborationRepository.NewMember(
                1001L, 100L, 88L, MemberRole.EDITOR, MemberState.INVITED, 42L, NOW, null, NOW
        ));

        assertEquals(MemberState.INVITED, repository.lockMember(100L, 88L).orElseThrow().state());
        assertEquals(1001L, repository.findPendingInvitations(88L).get(0).id());

        UUID commandId = UUID.fromString("00000000-0000-0000-0000-000000000211");
        CollaborationRepository.NewCommand command = new CollaborationRepository.NewCommand(
                1002L, commandId, 42L, "INVITE", 100L, "a".repeat(64), NOW
        );
        repository.reserveCommand(command);
        assertEquals("INVITE", repository.findCommand(commandId).orElseThrow().operation());
        assertThrows(RuntimeException.class, () -> repository.reserveCommand(command));

        repository.appendChange(new CollaborationRepository.NewChange(
                1003L, 100L, 42L, 88L, ChangeType.INVITED, null, MemberRole.EDITOR, NOW
        ));
        repository.insertNotification(new CollaborationRepository.NewNotification(
                1004L, 88L, 100L, 1003L, NotificationType.INVITATION_RECEIVED, NOW
        ));

        assertEquals(1, jdbc.queryForObject(
                "SELECT COUNT(*) FROM itinerary_member_change WHERE id = 1003", Integer.class
        ));
        assertEquals(1, jdbc.queryForObject(
                "SELECT COUNT(*) FROM itinerary_collaboration_notification WHERE id = 1004", Integer.class
        ));
    }

    @Configuration
    @MapperScan(basePackageClasses = CollaborationMapper.class, annotationClass = Mapper.class)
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
                    .getResources("classpath:mapper/itinerarycollaboration/*.xml"));
            org.apache.ibatis.session.Configuration configuration = new org.apache.ibatis.session.Configuration();
            configuration.setMapUnderscoreToCamelCase(true);
            factory.setConfiguration(configuration);
            return factory;
        }

        @Bean
        CollaborationRepository collaborationRepository(CollaborationMapper mapper) {
            return new MyBatisCollaborationRepository(mapper);
        }
    }
}
