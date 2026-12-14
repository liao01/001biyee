package com.jiawa.lyw.moderation.application;

import com.jiawa.lyw.moderation.infrastructure.GovernanceStore;
import com.jiawa.lyw.moderation.infrastructure.ModerationStore;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.springframework.dao.DuplicateKeyException;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 举报与审核决定必须按“案件在前、公开内容在后”的顺序加锁，并发重试按幂等处理。 */
class GovernanceReportOrderingTests {
    private static final Instant NOW = Instant.parse("2026-12-13T08:00:00Z");
    private static final long REPORTER = 42;
    private static final long AUTHOR = 7;
    private static final ReportSource.Surface POST = ReportSource.Surface.POST;

    private final GovernanceStore store = mock(GovernanceStore.class);
    private final ModerationStore moderation = mock(ModerationStore.class);
    private final ReportSource source = mock(ReportSource.class);
    private final GovernanceService service = new GovernanceService(store, moderation,
            mock(ModerationReviewService.class), List.of(source), Clock.fixed(NOW, ZoneOffset.UTC));

    private final UUID caseId = UUID.randomUUID();
    private final ReportSource.Evidence evidence = new ReportSource.Evidence(ContentRiskService.Kind.POST, "9", AUTHOR, 0,
            "标题", "正文", null, "{}");
    private final ModerationReviewService.Case reviewed = new ModerationReviewService.Case(
            new ContentRiskService.Candidate(caseId, AUTHOR, ContentRiskService.Kind.POST, "标题", "正文"),
            "9", 0, "payload", ModerationReviewService.State.PASSED);

    GovernanceReportOrderingTests() {
        when(source.supports(any())).thenReturn(true);
        when(store.reportsSince(any(Long.class), any())).thenReturn(0);
    }

    @Test
    void locksTheExistingCaseBeforeTheContent() {
        UUID command = UUID.randomUUID();
        when(store.request(command, false)).thenReturn(Optional.empty());
        when(source.readPublic(POST, "9")).thenReturn(evidence);
        when(source.lockPublic(POST, "9")).thenReturn(evidence);
        when(store.publishedCase(evidence)).thenReturn(Optional.of(caseId));
        when(moderation.lock(caseId)).thenReturn(Optional.of(reviewed));

        service.report(REPORTER, command, POST, "9", "垃圾广告");

        InOrder order = inOrder(source, moderation, store);
        order.verify(source).readPublic(POST, "9");
        order.verify(moderation).lock(caseId);
        order.verify(source).lockPublic(POST, "9");
        order.verify(store).insert(any());
    }

    @Test
    void rejectsContentThatChangedBetweenLocatingAndLocking() {
        UUID command = UUID.randomUUID();
        when(store.request(command, false)).thenReturn(Optional.empty());
        when(source.readPublic(POST, "9")).thenReturn(evidence);
        when(source.lockPublic(POST, "9")).thenReturn(new ReportSource.Evidence(ContentRiskService.Kind.POST, "9", AUTHOR, 0,
                "标题", "已修改的正文", null, "{}"));
        when(store.publishedCase(evidence)).thenReturn(Optional.of(caseId));
        when(moderation.lock(caseId)).thenReturn(Optional.of(reviewed));

        assertThrows(IllegalStateException.class, () -> service.report(REPORTER, command, POST, "9", "垃圾广告"));
        verify(store, never()).insert(any());
    }

    @Test
    void legacyRegistrationGivesUpWhenAConcurrentReportRegisteredTheCaseFirst() {
        UUID command = UUID.randomUUID();
        when(store.request(command, false)).thenReturn(Optional.empty());
        when(source.readPublic(POST, "9")).thenReturn(evidence);
        when(source.lockPublic(POST, "9")).thenReturn(evidence);
        // 定位时还没有案件；拿到内容锁后发现另一笔举报已经登记。
        when(store.publishedCase(evidence)).thenReturn(Optional.empty(), Optional.of(caseId));

        assertThrows(IllegalStateException.class, () -> service.report(REPORTER, command, POST, "9", "垃圾广告"));
        verify(moderation, never()).insert(any());
        verify(moderation, never()).lock(any());
    }

    @Test
    void aConcurrentRetryOfTheSameReportSucceedsOnceTheFirstCommitted() {
        UUID command = UUID.randomUUID();
        var committed = new GovernanceService.Request(command, caseId, REPORTER, null, "POST/9", "垃圾广告", NOW, 0);
        // 进入时还没有记录；插入因并发的同一命令先提交而冲突，随后能读到那条记录。
        when(store.request(command, false)).thenReturn(Optional.empty(), Optional.of(committed));
        when(source.readPublic(POST, "9")).thenReturn(evidence);
        when(source.lockPublic(POST, "9")).thenReturn(evidence);
        when(store.publishedCase(evidence)).thenReturn(Optional.of(caseId));
        when(moderation.lock(caseId)).thenReturn(Optional.of(reviewed));
        doThrow(new DuplicateKeyException("duplicate command")).when(store).insert(any());

        assertDoesNotThrow(() -> service.report(REPORTER, command, POST, "9", "垃圾广告"));
    }

    @Test
    void aDuplicateThatIsNotTheSameCommandIsStillRejected() {
        UUID command = UUID.randomUUID();
        // 同一会员已用另一个命令举报过该案件：唯一键冲突，但按本命令查不到记录。
        when(store.request(command, false)).thenReturn(Optional.empty());
        when(source.readPublic(POST, "9")).thenReturn(evidence);
        when(source.lockPublic(POST, "9")).thenReturn(evidence);
        when(store.publishedCase(evidence)).thenReturn(Optional.of(caseId));
        when(moderation.lock(caseId)).thenReturn(Optional.of(reviewed));
        doThrow(new DuplicateKeyException("duplicate reporter")).when(store).insert(any());

        assertThrows(DuplicateKeyException.class, () -> service.report(REPORTER, command, POST, "9", "垃圾广告"));
    }
}
