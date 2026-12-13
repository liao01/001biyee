package com.jiawa.lyw.operations;

import com.jiawa.lyw.operations.application.OperationsTasks;
import com.jiawa.lyw.support.MySqlIntegrationDatabase;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class OperationsTaskIT {
    @Test void retryBudgetLeaseRecoveryCommandDeduplicationAndSafeErrors() {
        try (var db = new MySqlIntegrationDatabase()) {
            var source = new DriverManagerDataSource(db.jdbcUrl(), db.username(), db.password());
            Clock clock = mock(Clock.class);
            var now = Instant.parse("2026-12-10T00:00:00Z");
            when(clock.instant()).thenReturn(now);
            when(clock.getZone()).thenReturn(ZoneOffset.UTC);
            var jobs = new OperationsTasks(new JdbcTemplate(source), new DataSourceTransactionManager(source), clock);
            jobs.enqueueDiscovery();
            jobs.enqueueDiscovery();
            assertEquals(1, jobs.recent().size());
            assertEquals("WAITING", jobs.recent().get(0).state().name());
            var lease = jobs.claim().orElseThrow();
            assertTrue(jobs.claim().isEmpty());
            assertEquals("RUNNING", jobs.recent().get(0).state().name());
            when(clock.instant()).thenReturn(now.plusSeconds(3600));
            assertFalse(jobs.finish(lease, null), "expired lease cannot successfully finish even before the next claim");
            assertTrue(jobs.claim().isEmpty());
            assertEquals("RETRYABLE", jobs.recent().get(0).state().name());
            assertFalse(jobs.finish(lease, null), "expired worker must not overwrite a newer state");
            for (int i=2; i<=3; i++) {
                when(clock.instant()).thenReturn(now.plusSeconds(3600L*i));
                jobs.work(() -> { throw new IllegalStateException("private.test@example.org"); });
                assertTrue(jobs.claim().isEmpty());
            }
            var exhausted = jobs.recent().get(0);
            assertEquals("FAILED", exhausted.state().name());
            assertEquals(3, exhausted.attempts());
            assertFalse(exhausted.toString().contains("example.org"));
            assertEquals(List.of(OperationsTasks.Action.RETRY, OperationsTasks.Action.TERMINATE), exhausted.actions());
            var command = new OperationsTasks.Command(UUID.randomUUID(), exhausted.version(), OperationsTasks.Action.RETRY);
            jobs.decide(7, exhausted.id(), command);
            jobs.decide(7, exhausted.id(), command);
            assertThrows(IllegalStateException.class, () -> jobs.decide(8, exhausted.id(), command));
            assertThrows(IllegalStateException.class, () -> jobs.decide(7, exhausted.id(),
                    new OperationsTasks.Command(UUID.randomUUID(), exhausted.version(), OperationsTasks.Action.TERMINATE)));
            jobs.work(() -> {});
            assertEquals("SUCCEEDED", jobs.recent().get(0).state().name());
            assertEquals(4, jobs.recent().get(0).attempts());
            assertTrue(jobs.recent().get(0).actions().isEmpty());
        }
    }
}
