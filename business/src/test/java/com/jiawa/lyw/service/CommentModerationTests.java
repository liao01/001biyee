package com.jiawa.lyw.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jiawa.lyw.mapper.CommentMapper;
import com.jiawa.lyw.mapper.CommentMapperCust;
import com.jiawa.lyw.moderation.application.ContentRiskService;
import com.jiawa.lyw.moderation.application.ModerationReviewService;
import com.jiawa.lyw.moderation.application.ModerationSubmissionService;
import com.jiawa.lyw.moderation.application.ModerationPermit;
import org.junit.jupiter.api.function.Executable;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import java.time.Clock;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class CommentModerationTests {
    @Test
    void unavailableProviderLeavesCandidateOutOfPublicComments() {
        var mapper = mock(CommentMapper.class);
        var cust = mock(CommentMapperCust.class);
        var submissions = mock(ModerationSubmissionService.class);
        var service = new CommentModerationService(mapper, cust, submissions, new ObjectMapper(), mock(com.jiawa.lyw.moderation.application.ModerationPublicationHistory.class), entries -> java.util.Set.of());
        when(cust.lockPostStatus(7L)).thenReturn("1");
        when(submissions.find(any())).thenReturn(Optional.empty());
        when(submissions.submit(any())).thenAnswer(call -> {
            var candidate = (ModerationReviewService.Case) call.getArgument(0);
            var assessment = new ContentRiskService.Assessment(candidate.candidate(), ContentRiskService.Risk.UNKNOWN, "待审核", "");
            return new ModerationSubmissionService.Submission(candidate, assessment, Instant.EPOCH);
        });
        var result = service.submit(42, UUID.randomUUID(), null, 7L, "测试评论");
        assertTrue(result.pendingReview());
        assertNull(result.comment());
        verify(mapper, never()).insert(any());
    }

    @Test
    void pendingNewCommentCannotClaimAnExistingId() throws Exception {
        var mapper = mock(CommentMapper.class);
        var cust = mock(CommentMapperCust.class);
        var service = new CommentModerationService(mapper, cust, mock(ModerationSubmissionService.class), new ObjectMapper(), mock(com.jiawa.lyw.moderation.application.ModerationPublicationHistory.class), entries -> java.util.Set.of());
        var id = UUID.randomUUID();
        var candidate = new ContentRiskService.Candidate(id, 42, ContentRiskService.Kind.COMMENT, "评论", "相同内容");
        String payload = new ObjectMapper().writeValueAsString(new CommentModerationService.Snapshot(9, 7, -1, "", true));
        var review = new ModerationReviewService.Case(candidate, "9", 0, payload, ModerationReviewService.State.PENDING);
        when(cust.lockPostStatus(7L)).thenReturn("1");
        when(cust.lockComment(9L)).thenReturn(new CommentMapperCust.LockedComment(9L, 7L, 42L, "相同内容", 0));
        var repository = mock(ModerationReviewService.Repository.class);
        when(repository.findDecision(any())).thenReturn(Optional.empty());
        when(repository.lock(id)).thenReturn(Optional.of(review));
        var reviewer = new ModerationReviewService(repository, service::apply, Clock.systemUTC());
        assertThrows(IllegalStateException.class, () -> reviewer.decide(1, UUID.randomUUID(), id, ModerationReviewService.Action.APPROVE, "同意"));
        verify(mapper, never()).insert(any());
        verify(repository, never()).record(any());
    }

    @Test
    void commentEditedBackToOriginalTextDoesNotMatchOldReviewVersion() throws Exception {
        var mapper = mock(CommentMapper.class);
        var cust = mock(CommentMapperCust.class);
        var service = new CommentModerationService(mapper, cust, mock(ModerationSubmissionService.class), new ObjectMapper(), mock(com.jiawa.lyw.moderation.application.ModerationPublicationHistory.class), entries -> java.util.Set.of());
        var id = UUID.randomUUID();
        var candidate = new ContentRiskService.Candidate(id, 42, ContentRiskService.Kind.COMMENT, "评论", "待审修改");
        String payload = new ObjectMapper().writeValueAsString(new CommentModerationService.Snapshot(9, 7, 0, "原内容", false));
        var review = new ModerationReviewService.Case(candidate, "9", 1, payload, ModerationReviewService.State.PENDING);
        when(cust.lockPostStatus(7L)).thenReturn("1");
        when(cust.lockComment(9L)).thenReturn(new CommentMapperCust.LockedComment(9L, 7L, 42L, "原内容", 2));
        var repository = mock(ModerationReviewService.Repository.class);
        when(repository.findDecision(any())).thenReturn(Optional.empty());
        when(repository.lock(id)).thenReturn(Optional.of(review));
        var reviewer = new ModerationReviewService(repository, service::apply, Clock.systemUTC());
        assertThrows(IllegalStateException.class, () -> reviewer.decide(1, UUID.randomUUID(), id, ModerationReviewService.Action.APPROVE, "同意"));
        verify(cust, never()).updateReviewed(any(), anyLong(), anyLong(), anyString());
        verify(repository, never()).record(any());
    }
}
