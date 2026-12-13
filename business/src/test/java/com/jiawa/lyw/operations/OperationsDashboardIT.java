package com.jiawa.lyw.operations;

import com.jiawa.lyw.Util.JwtUtil;
import com.jiawa.lyw.interceptor.AdminLoginInterceptor;
import com.jiawa.lyw.moderation.application.ModerationStatistics;
import com.jiawa.lyw.moderation.infrastructure.ModerationConfiguration;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import com.jiawa.lyw.operations.application.AiCallMetrics;
import com.jiawa.lyw.operations.application.OperationsTasks;
import com.jiawa.lyw.operations.api.OperationsController;
import com.jiawa.lyw.support.MySqlIntegrationDatabase;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.time.Clock;
import java.util.Map;
import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static org.hamcrest.Matchers.*;

class OperationsDashboardIT {
    @Test void onlyAdminsCanSeeAggregatesAndDecideWithVersionAndReplayProtection() throws Exception {
        try (var db = new MySqlIntegrationDatabase(); var context = new AnnotationConfigApplicationContext()) {
            var source = new DriverManagerDataSource(db.jdbcUrl(), db.username(), db.password());
            var jdbc = new JdbcTemplate(source);
            var clock = Clock.systemUTC();
            var manager = new DataSourceTransactionManager(source);
            var tasks = new OperationsTasks(jdbc, manager, clock);
            var metrics = new AiCallMetrics(jdbc, manager, clock);
            var planning = new AiCallMetrics.Descriptor(AiCallMetrics.Capability.ITINERARY, "model-a", "plan-v1");
            metrics.record(planning, 100, true, AiCallMetrics.Charge.of("0.005", "USD"));
            metrics.record(planning, 300, false, null);
            metrics.record(new AiCallMetrics.Descriptor(AiCallMetrics.Capability.ITINERARY,
                    "model-a", "plan-v2"), 500, true, AiCallMetrics.Charge.of("0.03", "CNY"));
            tasks.enqueueDiscovery();
            tasks.work(() -> { throw new IllegalStateException("secret.test@example.org"); });
            var task = tasks.recent().get(0);
            jdbc.update("INSERT INTO member(id,name) VALUES(31,'测试数据-运营统计')");
            jdbc.update("""
                    INSERT INTO content_moderation_case(id,author_member_id,kind,target_ref,source_version,candidate_json,
                        risk,risk_reason,risk_evidence,state,created_at) VALUES(?,31,'TRAVELOGUE','test',1,'{}','HIGH',
                        '测试数据','secret.test@example.org','PENDING',CURRENT_TIMESTAMP(3))
                    """, UUID.randomUUID().toString());
            context.registerBean(JdbcTemplate.class, () -> jdbc);
            context.registerBean(com.fasterxml.jackson.databind.ObjectMapper.class, () -> new com.fasterxml.jackson.databind.ObjectMapper());
            context.register(ModerationConfiguration.class);
            context.refresh();
            var mvc = MockMvcBuilders.standaloneSetup(new OperationsController(metrics, tasks, context.getBean(ModerationStatistics.class)))
                    .addInterceptors(new AdminLoginInterceptor()).build();
            new JwtUtil("operations-test-signing-secret-at-least-32-bytes");
            var token = JwtUtil.createLoginToken(Map.of("id", 7L, "LoginName", "测试管理员"));
            String dashboard = "/admin/operations";
            String action = dashboard + "/tasks/" + task.id() + "/decisions";
            mvc.perform(get(dashboard)).andExpect(status().isUnauthorized());
            mvc.perform(post(action)).andExpect(status().isUnauthorized());
            mvc.perform(get(dashboard).header("token",token)).andExpect(status().isOk())
                    .andExpect(header().string("Cache-Control","no-store"))
                    .andExpect(jsonPath("$.content.calls.length()").value(2))
                    .andExpect(jsonPath("$.content.calls[0].calls").value(2))
                    .andExpect(jsonPath("$.content.calls[0].averageMs").value(200))
                    .andExpect(jsonPath("$.content.calls[0].failureRate").value(0.5))
                    .andExpect(jsonPath("$.content.calls[0].unknownCosts").value(1))
                    .andExpect(jsonPath("$.content.calls[0].costs.USD").value("0.005"))
                    .andExpect(jsonPath("$.content.calls[1].costs.CNY").value("0.03"))
                    .andExpect(jsonPath("$.content.risks[0].cases").value(1))
                    .andExpect(jsonPath("$.content.risks[0].risk").value("高风险"))
                    .andExpect(content().string(not(containsString("secret.test"))));
            String body = """
                    {"commandId":"%s","expectedVersion":%d,"action":"TERMINATE"}
                    """.formatted(UUID.randomUUID(), task.version());
            for (int i=0; i<2; i++)
                mvc.perform(post(action).header("token",token).contentType("application/json").content(body))
                        .andExpect(status().isNoContent());
            mvc.perform(post(action).header("token",token).contentType("application/json").content(body.replace("TERMINATE","RETRY")))
                    .andExpect(status().isConflict());
            mvc.perform(get(dashboard).header("token",token)).andExpect(jsonPath("$.content.tasks[0].actions").isEmpty());
        }
    }
}
