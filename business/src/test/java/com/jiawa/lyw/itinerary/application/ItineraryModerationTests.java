package com.jiawa.lyw.itinerary.application;

import com.fasterxml.jackson.databind.json.JsonMapper;
import com.jiawa.lyw.itinerary.domain.ItineraryModels;
import com.jiawa.lyw.itinerary.domain.ItineraryStatus;
import com.jiawa.lyw.moderation.application.ModerationSubmissionService;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Currency;
import java.util.HashMap;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.*;

class ItineraryModerationTests {
    @Test
    void unavailableClassifierKeepsTheExistingPublicationAndQueuesTheCandidate() {
        var repository = mock(ItineraryRepository.class);
        var snapshot = new ItineraryModels.Snapshot(701L, 42L, "私人标题", LocalDate.of(2026, 9, 1),
                LocalDate.of(2026, 9, 1), ZoneId.of("Asia/Shanghai"), Currency.getInstance("CNY"),
                ItineraryStatus.DRAFT, 3L, List.of(), List.of(new ItineraryModels.Day(30L, LocalDate.of(2026, 9, 1), List.of())));
        when(repository.findSnapshotForUpdate(701L)).thenReturn(Optional.of(snapshot));
        when(repository.findCommand(any())).thenReturn(Optional.empty());
        var stored = new HashMap<UUID, ModerationSubmissionService.Submission>();
        var moderationRepository = new ModerationSubmissionService.Repository() {
            public Optional<ModerationSubmissionService.Submission> find(UUID id) { return Optional.ofNullable(stored.get(id)); }
            public void insert(ModerationSubmissionService.Submission submission) { stored.put(submission.reviewCase().candidate().id(), submission); }
        };
        var moderation = new ModerationSubmissionService(moderationRepository,
                candidate -> { throw new IllegalStateException("offline"); },
                (reviewed, action, permit) -> fail("未知风险不能发布"), Clock.systemUTC());
        var service = new DefaultItineraryApplicationService(repository, new OwnerOnlyItineraryAccessPolicy(),
                new AtomicLong(900)::incrementAndGet, new ItineraryCommandHasher(), Clock.systemUTC(), event -> { }, moderation,
                JsonMapper.builder().findAndAddModules().build());
        var commandId = UUID.randomUUID();
        var command = new ItineraryCommands.CommandEnvelope<>(commandId, 3,
                new ItineraryCommands.ChangePublication(true, new ItineraryCommands.PublicLabels("公开标题", List.of(), List.of())));

        var outcome = service.changePublication(42, 701, command);

        assertTrue(outcome.pendingReview());
        assertEquals(commandId, outcome.reviewId());
        assertFalse(stored.get(commandId).assessment().publishable());
        verify(repository, never()).withdrawPublication(anyLong());
        verify(repository, never()).savePublication(anyLong(), any());
    }
}
