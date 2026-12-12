package com.jiawa.lyw.moderation.application;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Optional;
import java.util.UUID;
import java.time.Clock;

import static org.junit.jupiter.api.Assertions.*;

class ModerationPermitTests {
    @Test
    void releasePermitCannotBeReusedForChangedContentOrAnotherAction() {
        var entries = new HashMap<UUID, ModerationSubmissionService.Submission>();
        var repository = new ModerationSubmissionService.Repository() {
            public Optional<ModerationSubmissionService.Submission> find(UUID id) { return Optional.ofNullable(entries.get(id)); }
            public void insert(ModerationSubmissionService.Submission item) { entries.put(item.reviewCase().candidate().id(), item); }
        };
        var effects = new ArrayList<UUID>();
        var service = new ModerationSubmissionService(repository,
                value -> new ContentRiskService.ProviderResult(ContentRiskService.Risk.LOW, "", ""),
                (reviewed, action, permit) -> {
                    permit.require(reviewed, action);
                    var changed = new ModerationReviewService.Case(reviewed.candidate(), reviewed.target(),
                            reviewed.sourceVersion(), "不同的候选", reviewed.state());
                    assertThrows(IllegalArgumentException.class, () -> permit.require(changed, action));
                    assertThrows(IllegalArgumentException.class, () -> permit.require(reviewed, ModerationReviewService.Action.DELETE));
                    assertThrows(IllegalStateException.class, () -> permit.require(reviewed, action));
                    effects.add(reviewed.candidate().id());
                }, Clock.systemUTC());
        var candidate = new ContentRiskService.Candidate(UUID.randomUUID(), 42,
                ContentRiskService.Kind.COMMENT, "测试", "测试数据");
        service.submit(new ModerationReviewService.Case(candidate, "100", 0, "原候选", ModerationReviewService.State.PENDING));
        assertEquals(1, effects.size());
    }
}
