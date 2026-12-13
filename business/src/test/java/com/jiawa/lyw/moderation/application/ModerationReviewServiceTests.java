package com.jiawa.lyw.moderation.application;

import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class ModerationReviewServiceTests {
    @Test
    void approvingAnOutdatedCandidateKeepsItUnapproved() {
        var candidate = new ContentRiskService.Candidate(UUID.randomUUID(), 42, ContentRiskService.Kind.ITINERARY,
                "测试行程", "测试数据：行程");
        var entry = new ModerationReviewService.Case(candidate, "100", 3, "测试数据", ModerationReviewService.State.PENDING);
        var decisions = new ArrayList<ModerationReviewService.Decision>();
        var repo = new FakeCases(entry, decisions);
        var service = new ModerationReviewService(repo, (value, action, permit) -> { throw new IllegalStateException("原行程已变更"); },
                Clock.fixed(Instant.parse("2026-01-01T00:00:00Z"), ZoneOffset.UTC));

        assertThrows(IllegalStateException.class, () -> service.decide(7, UUID.randomUUID(), candidate.id(), ModerationReviewService.Action.APPROVE, "审核通过"));
        assertTrue(decisions.isEmpty());
    }

    @Test
    void administratorCanRestrictAnAlreadyPublicCandidateAndRecordsTheDecision() {
        var candidate = new ContentRiskService.Candidate(UUID.randomUUID(), 42, ContentRiskService.Kind.COMMENT,
                "测试评论", "测试数据");
        var entry = new ModerationReviewService.Case(candidate, "100", 0, "测试数据", ModerationReviewService.State.PASSED);
        var decisions = new ArrayList<ModerationReviewService.Decision>();
        var effects = new ArrayList<ModerationReviewService.Action>();
        var service = new ModerationReviewService(new FakeCases(entry, decisions), (value, action, permit) -> effects.add(action),
                Clock.fixed(Instant.parse("2026-01-01T00:00:00Z"), ZoneOffset.UTC));

        var commandId = UUID.randomUUID();
        service.decide(7, commandId, candidate.id(), ModerationReviewService.Action.RESTRICT, "违规内容");
        service.decide(7, commandId, candidate.id(), ModerationReviewService.Action.RESTRICT, "违规内容");

        assertEquals(List.of(ModerationReviewService.Action.RESTRICT), effects);
        assertEquals(new ModerationReviewService.Decision(commandId, candidate.id(), 7, ModerationReviewService.Action.RESTRICT,
                "违规内容", Instant.parse("2026-01-01T00:00:00Z")), decisions.get(0));
        assertEquals(1, decisions.size());
        assertThrows(IllegalArgumentException.class, () -> service.decide(7, commandId, candidate.id(),
                ModerationReviewService.Action.DELETE, "另一个决定"));
    }

    private record FakeCases(ModerationReviewService.Case value, List<ModerationReviewService.Decision> decisions)
            implements ModerationReviewService.Repository {
        public Optional<ModerationReviewService.Case> lock(UUID id) { return Optional.of(value); }
        public Optional<ModerationReviewService.Decision> findDecision(UUID id) {
            return decisions.stream().filter(decision -> decision.commandId().equals(id)).findFirst();
        }
        public boolean pendingAppeal(UUID caseId) { return false; }
        public void record(ModerationReviewService.Decision decision) { decisions.add(decision); }
    }
}
