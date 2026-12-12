package com.jiawa.lyw.moderation.infrastructure;

import com.fasterxml.jackson.databind.json.JsonMapper;
import com.jiawa.lyw.moderation.application.ContentRiskService;
import com.jiawa.lyw.moderation.application.ModerationReviewService;
import com.jiawa.lyw.moderation.application.ModerationSubmissionService;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class ModerationPayloadLimitTests {
    @Test void imagePayloadIsBoundedAndOtherContentKeepsSmallerLimit() {
        var post = candidate(ContentRiskService.Kind.POST);
        assertDoesNotThrow(() -> new ModerationReviewService.Case(post, "1", 0, "x".repeat(100001), ModerationReviewService.State.PENDING));
        assertThrows(IllegalArgumentException.class, () -> new ModerationReviewService.Case(post, "1", 0, "x".repeat(6 * 1024 * 1024 + 1), ModerationReviewService.State.PENDING));
        assertThrows(IllegalArgumentException.class, () -> new ModerationReviewService.Case(candidate(ContentRiskService.Kind.COMMENT), "1", 0, "x".repeat(100001), ModerationReviewService.State.PENDING));
    }

    @Test void insufficientMysqlPacketFailsClosedBeforeInsert() {
        var jdbc = mock(JdbcTemplate.class);
        when(jdbc.queryForObject("SELECT @@max_allowed_packet", Long.class)).thenReturn(1024L);
        var candidate = candidate(ContentRiskService.Kind.POST);
        var entry = new ModerationReviewService.Case(candidate, "1", 0, "{}", ModerationReviewService.State.PENDING);
        var assessment = new ContentRiskService.Assessment(candidate, ContentRiskService.Risk.UNKNOWN, "review", "");
        var store = new ModerationStore(jdbc, JsonMapper.builder().build());
        assertThrows(IllegalStateException.class, () -> store.insert(new ModerationSubmissionService.Submission(entry, assessment, Instant.now())));
        verify(jdbc, never()).update(anyString(), any(Object[].class));
    }

    private ContentRiskService.Candidate candidate(ContentRiskService.Kind kind) {
        return new ContentRiskService.Candidate(UUID.randomUUID(), 7, kind, "test", "test");
    }
}
