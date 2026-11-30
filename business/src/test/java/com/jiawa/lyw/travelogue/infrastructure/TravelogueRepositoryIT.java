package com.jiawa.lyw.travelogue.infrastructure;

import com.jiawa.lyw.support.MySqlIntegrationDatabase;
import com.jiawa.lyw.travelogue.application.TravelogueApplication;
import com.jiawa.lyw.travelogue.application.TravelogueInput;
import com.jiawa.lyw.travelogue.domain.TravelogueDraft;
import org.junit.jupiter.api.Test;
import org.mybatis.spring.SqlSessionFactoryBean;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class TravelogueRepositoryIT {
    @Test
    void savesDraftAndReplaysOnlyTheReservedCommand() throws Exception {
        try (var database = new MySqlIntegrationDatabase()) {
            var dataSource = new DriverManagerDataSource(database.jdbcUrl(), database.username(), database.password());
            var jdbc = new JdbcTemplate(dataSource);
            jdbc.update("INSERT INTO member (id, name) VALUES (42, 'IT-TEST-#25-owner')");
            jdbc.update("INSERT INTO itinerary (id, owner_member_id, title, start_date, end_date, time_zone, base_currency, status, version) "
                    + "VALUES (100, 42, 'IT-TEST-#25-trip', '2026-01-01', '2026-01-01', 'Asia/Shanghai', 'CNY', 'COMPLETED', 1)");
            jdbc.update("INSERT INTO itinerary_execution_record "
                    + "(id, itinerary_id, actor_member_id, command_id, request_hash, place_name, experience, visited_at) "
                    + "VALUES (300, 100, 42, '00000000-0000-0000-0000-000000000001', ?, '测试数据', '测试数据', CURRENT_TIMESTAMP(3))",
                    "a".repeat(64));
            var factory = new SqlSessionFactoryBean();
            factory.setDataSource(dataSource);
            var config = new org.apache.ibatis.session.Configuration();
            config.setMapUnderscoreToCamelCase(true);
            config.addMapper(TravelogueMapper.class);
            factory.setConfiguration(config);
            var sessions = factory.getObject();
            try (var session = sessions.openSession(true)) {
                var repository = new MyBatisTravelogueRepository(session.getMapper(TravelogueMapper.class));
                UUID commandId = UUID.randomUUID();
                var command = new TravelogueApplication.StoredCommand(commandId, 42, 100, "generate",
                        "b".repeat(64), 200, null);
                repository.reserve(command);
                assertThrows(IllegalStateException.class, () -> repository.command(commandId));
                repository.insert(new TravelogueDraft(200, 100, 42, "测试标题", "测试正文",
                        "test-run", "test-model", 1, null), List.of(new TravelogueInput.SelectedVisit(300, "测试经历")));
                repository.record(command);
                assertEquals(200, repository.command(commandId).orElseThrow().draftId());
                assertEquals("测试正文", repository.find(200).orElseThrow().content());
                assertThrows(RuntimeException.class, () -> repository.reserve(command));
            }
        }
    }
}
