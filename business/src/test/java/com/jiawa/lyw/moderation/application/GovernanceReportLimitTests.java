package com.jiawa.lyw.moderation.application;

import com.jiawa.lyw.moderation.infrastructure.GovernanceStore;
import com.jiawa.lyw.moderation.infrastructure.ModerationStore;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class GovernanceReportLimitTests {
    private static final Instant NOW = Instant.parse("2026-12-13T08:00:00Z");
    private static final long MEMBER = 42;

    private final GovernanceStore store = mock(GovernanceStore.class);
    private final ReportSource source = mock(ReportSource.class);
    private final GovernanceService service = new GovernanceService(store, mock(ModerationStore.class),
            mock(ModerationReviewService.class), List.of(source), Clock.fixed(NOW, ZoneOffset.UTC));

    GovernanceReportLimitTests() {
        when(source.supports(any())).thenReturn(true);
        // 越过上限检查后由来源模块读取公开内容；这里让它以冲突结束，只验证是否走到这一步。
        when(source.readPublic(any(), anyString())).thenThrow(new IllegalStateException("stop after limit check"));
    }

    @Test
    void rejectsANewReportOnceTheRollingWindowIsFull() {
        UUID command = UUID.randomUUID();
        when(store.request(command, false)).thenReturn(Optional.empty());
        when(store.reportsSince(MEMBER, NOW.minus(GovernanceService.REPORT_WINDOW))).thenReturn(GovernanceService.REPORT_LIMIT);

        assertThrows(GovernanceService.ReportLimitExceeded.class,
                () -> service.report(MEMBER, command, ReportSource.Surface.POST, "7", "垃圾广告"));
        verify(source, never()).readPublic(any(), anyString());
        verify(store, never()).insert(any());
    }

    @Test
    void allowsTheLastReportBelowTheLimit() {
        UUID command = UUID.randomUUID();
        when(store.request(command, false)).thenReturn(Optional.empty());
        when(store.reportsSince(eq(MEMBER), any())).thenReturn(GovernanceService.REPORT_LIMIT - 1);

        assertThrows(IllegalStateException.class,
                () -> service.report(MEMBER, command, ReportSource.Surface.POST, "7", "垃圾广告"));
        verify(source).readPublic(ReportSource.Surface.POST, "7");
    }

    @Test
    void replayingAnAcceptedReportIsNotCountedAgainstTheLimit() {
        UUID command = UUID.randomUUID();
        when(store.request(command, false)).thenReturn(Optional.of(new GovernanceService.Request(
                command, UUID.randomUUID(), MEMBER, null, "POST/7", "垃圾广告", NOW.minusSeconds(60), 0)));

        service.report(MEMBER, command, ReportSource.Surface.POST, "7", "垃圾广告");

        verify(store, never()).reportsSince(anyLong(), any());
        verify(store, never()).insert(any());
    }
}
