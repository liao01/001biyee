package com.jiawa.lyw.moderation.application;

import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class ModerationSubmissionServiceTests {
    @Test
    void unassessedImagesRequireReviewEvenWhenTextIsLowRisk() {
        var values = new HashMap<UUID, ModerationSubmissionService.Submission>();
        var effects = new ArrayList<UUID>();
        var service = new ModerationSubmissionService(new FakeSubmissions(values),
                candidate -> new ContentRiskService.ProviderResult(ContentRiskService.Risk.LOW, "", ""),
                (value, action, permit) -> effects.add(value.candidate().id()), Clock.systemUTC());
        var candidate = new ContentRiskService.Candidate(UUID.randomUUID(), 42, ContentRiskService.Kind.POST, "测试", "测试数据");
        var entry = new ModerationReviewService.Case(candidate, "100", 0, "测试候选", ModerationReviewService.State.PENDING);

        var result = service.submitRequiringImageReview(entry);

        assertEquals(ContentRiskService.Risk.UNKNOWN, result.assessment().risk());
        assertEquals(ModerationReviewService.State.PENDING, result.reviewCase().state());
        assertTrue(effects.isEmpty());
        assertThrows(IllegalArgumentException.class, () -> service.submit(entry));
    }
    @Test
    void concurrentReplayOfTheSameCommandDoesNotPublishTwice() {
        var candidate = new ContentRiskService.Candidate(UUID.randomUUID(), 42, ContentRiskService.Kind.COMMENT,
                "测试", "测试数据");
        var request = new ModerationReviewService.Case(candidate, "100", 0, "原候选", ModerationReviewService.State.PENDING);
        var persistedCase = new ModerationReviewService.Case(candidate, "100", 0, "原候选", ModerationReviewService.State.PASSED);
        var stored = new ModerationSubmissionService.Submission(persistedCase,
                new ContentRiskService.Assessment(candidate, ContentRiskService.Risk.LOW, "", ""), java.time.Instant.EPOCH);
        var effects = new ArrayList<UUID>();
        var repository = new ModerationSubmissionService.Repository() {
            int finds;
            public Optional<ModerationSubmissionService.Submission> find(UUID id) {
                return finds++ == 0 ? Optional.empty() : Optional.of(stored);
            }
            public void insert(ModerationSubmissionService.Submission ignored) {
                throw new org.springframework.dao.DuplicateKeyException("concurrent command");
            }
        };
        var service = new ModerationSubmissionService(repository,
                item -> new ContentRiskService.ProviderResult(ContentRiskService.Risk.LOW, "", ""),
                (value, action, permit) -> effects.add(value.candidate().id()), Clock.systemUTC());

        assertEquals(stored, service.submit(request));
        assertTrue(effects.isEmpty());
    }
    @Test
    void lowRiskPublishesOnceAndRejectsReusingTheCommandForDifferentContent() {
        var values = new HashMap<UUID, ModerationSubmissionService.Submission>();
        var effects = new ArrayList<UUID>();
        var service = new ModerationSubmissionService(new FakeSubmissions(values),
                candidate -> new ContentRiskService.ProviderResult(ContentRiskService.Risk.LOW, "", ""),
                (value, action, permit) -> effects.add(value.candidate().id()), Clock.systemUTC());
        var id = UUID.randomUUID();
        var candidate = new ContentRiskService.Candidate(id, 42, ContentRiskService.Kind.COMMENT, "测试", "测试数据");
        var entry = new ModerationReviewService.Case(candidate, "100", 0, "原候选", ModerationReviewService.State.PENDING);

        assertEquals(ModerationReviewService.State.PASSED, service.submit(entry).reviewCase().state());
        service.submit(entry);
        assertEquals(List.of(id), effects);
        var changed = new ModerationReviewService.Case(candidate, "100", 0, "更改的候选", ModerationReviewService.State.PENDING);
        assertThrows(IllegalArgumentException.class, () -> service.submit(changed));
    }
    @Test
    void unknownRiskStoresTheCandidateWithoutPublishingAndReplaysSafely() {
        var values = new HashMap<UUID, ModerationSubmissionService.Submission>();
        var repository = new FakeSubmissions(values);
        var published = new ArrayList<UUID>();
        var service = new ModerationSubmissionService(repository,
                candidate -> { throw new IllegalStateException("offline"); },
                (candidate, action, permit) -> published.add(candidate.candidate().id()), Clock.systemUTC());
        var candidate = new ContentRiskService.Candidate(UUID.randomUUID(), 42, ContentRiskService.Kind.COMMENT,
                "测试评论", "测试数据");
        var draft = new ModerationReviewService.Case(candidate, "100", 0, "测试数据", ModerationReviewService.State.PENDING);

        var first = service.submit(draft);
        var repeated = service.submit(draft);

        assertEquals(ContentRiskService.Risk.UNKNOWN, first.assessment().risk());
        assertEquals(ModerationReviewService.State.PENDING, first.reviewCase().state());
        assertEquals(first, repeated);
        assertEquals(1, values.size());
        assertEquals(List.of(), published);
    }

    private record FakeSubmissions(HashMap<UUID, ModerationSubmissionService.Submission> values)
            implements ModerationSubmissionService.Repository {
        public Optional<ModerationSubmissionService.Submission> find(UUID id) { return Optional.ofNullable(values.get(id)); }
        public void insert(ModerationSubmissionService.Submission submission) {
            if (values.putIfAbsent(submission.reviewCase().candidate().id(), submission) != null)
                throw new IllegalStateException("duplicate");
        }
    }
}
