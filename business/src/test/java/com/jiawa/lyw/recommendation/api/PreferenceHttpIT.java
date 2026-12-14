package com.jiawa.lyw.recommendation.api;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jiawa.lyw.recommendation.application.PreferenceService;
import com.jiawa.lyw.recommendation.infrastructure.JdbcPreferenceRepository;
import com.jiawa.lyw.support.MySqlIntegrationDatabase;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class PreferenceHttpIT {
    @Test
    void membersCanMaintainTheirOwnPreferencesWithoutExposingThemToOthers() throws Exception {
        try (var database = new MySqlIntegrationDatabase()) {
            var source = new DriverManagerDataSource(database.jdbcUrl(), database.username(), database.password());
            var jdbc = new JdbcTemplate(source);
            jdbc.update("INSERT INTO member (id, name) VALUES (27, '测试数据-偏好-本人'), (28, '测试数据-偏好-其他会员')");
            var service = new PreferenceService(new JdbcPreferenceRepository(jdbc, new ObjectMapper()));
            var first = MockMvcBuilders.standaloneSetup(new PreferenceController(service, () -> 27L))
                    .setControllerAdvice(new PreferenceExceptionHandler()).build();
            var other = MockMvcBuilders.standaloneSetup(new PreferenceController(service, () -> 28L))
                    .setControllerAdvice(new PreferenceExceptionHandler()).build();
            first.perform(put("/web/recommendations/preferences").contentType(MediaType.APPLICATION_JSON)
                    .content("""
                            {"destinationTypes":["海滨"],"budgetAmount":2000.00,"budgetCurrency":"CNY",
                             "pace":"RELAXED","interests":["美食"]}
                            """))
                    .andExpect(status().isOk()).andExpect(header().string("Cache-Control", "no-store"));
            first.perform(get("/web/recommendations/preferences")).andExpect(status().isOk())
                    .andExpect(jsonPath("$.content.destinationTypes[0]").value("海滨"))
                    .andExpect(jsonPath("$.content.budgetAmount").value(2000.00));
            other.perform(get("/web/recommendations/preferences")).andExpect(status().isOk())
                    .andExpect(jsonPath("$.content.destinationTypes.length()").value(0))
                    .andExpect(jsonPath("$.content.budgetAmount").doesNotExist());
        }
    }
}
