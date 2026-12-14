package com.jiawa.lyw.travelogue.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jiawa.lyw.moderation.application.ModerationSubmissionService;
import com.jiawa.lyw.travelogue.domain.TravelogueDraft;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.support.TransactionOperations;

import java.time.Clock;
import java.util.HashMap;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.*;

class TravelogueModerationTests {
    @Test
    void unavailableClassifierQueuesTheReviewedDraftWithoutCreatingAPost() {
        var drafts = new TravelogueApplicationTests.Drafts();
        var posts = new TravelogueApplicationTests.Posts();
        drafts.entries.put(101L, new TravelogueDraft(101, 10, 42, "测试标题", "测试数据-游记", "test-run", "fixture", 2, null));
        var entries = new HashMap<UUID, ModerationSubmissionService.Submission>();
        var repository = new ModerationSubmissionService.Repository() {
            public Optional<ModerationSubmissionService.Submission> find(UUID id) { return Optional.ofNullable(entries.get(id)); }
            public void insert(ModerationSubmissionService.Submission submission) { entries.put(submission.reviewCase().candidate().id(), submission); }
        };
        var moderation = new ModerationSubmissionService(repository,
                candidate -> { throw new IllegalStateException("offline"); },
                (reviewed, action, permit) -> fail("未知风险不能发布"), Clock.systemUTC());
        var service = new TravelogueApplication(new TravelogueApplicationTests.Source(), drafts,
                (actor, input) -> fail("此测试不生成游记"), posts, new AtomicLong(200)::incrementAndGet,
                new ObjectMapper(), TransactionOperations.withoutTransaction(), moderation);
        UUID commandId = UUID.randomUUID();

        var result = service.publish(42, 10, 101, commandId, 2, true, "FOOD");

        assertTrue(result.pendingReview());
        assertEquals(commandId, result.reviewId());
        assertNull(result.draft().postId());
        assertTrue(posts.posts.isEmpty());
        assertFalse(entries.get(commandId).assessment().publishable());
        var status = service.status(42, 10, commandId);
        assertEquals("pending", status.state());
        assertTrue(status.pendingReview());
        assertEquals("101", status.draftId());
        assertThrows(IllegalArgumentException.class, () -> service.status(84, 10, commandId));
    }
}
