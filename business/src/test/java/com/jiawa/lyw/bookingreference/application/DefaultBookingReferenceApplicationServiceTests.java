package com.jiawa.lyw.bookingreference.application;

import com.jiawa.lyw.bookingreference.domain.BookingReferenceModels;
import com.jiawa.lyw.bookingreference.domain.ProviderUnavailableException;
import com.jiawa.lyw.itinerary.application.ItineraryArrangementApplicationService;
import com.jiawa.lyw.itinerary.application.ItineraryCommands;
import com.jiawa.lyw.itinerary.application.ItineraryIdGenerator;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.math.BigDecimal;
import java.net.URI;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class DefaultBookingReferenceApplicationServiceTests {
    private static final long ACTOR = 42L;
    private static final long ITINERARY = 701L;
    private static final long DAY = 30L;
    private static final Instant NOW = Instant.parse("2026-09-12T00:00:00Z");

    @Test
    void externalConfirmationCreatesOneReferenceAndReplaysThroughTheItineraryCommandBoundary() {
        BookingReferenceRepository repository = mock(BookingReferenceRepository.class);
        ItineraryArrangementApplicationService arrangements = mock(ItineraryArrangementApplicationService.class);
        CandidateTokenService tokens = mock(CandidateTokenService.class);
        BookingReferenceModels.CandidateDraft candidate = candidate();
        UUID commandId = UUID.fromString("00000000-0000-0000-0000-000000002041");
        when(tokens.verifySignature("signed")).thenReturn(new BookingReferenceModels.VerifiedCandidate(
                candidate, NOW.plusSeconds(60)
        ));
        when(repository.findByConfirmationCommand(commandId)).thenReturn(Optional.empty());
        when(arrangements.requireReferenceDay(ACTOR, ITINERARY, DAY)).thenReturn(referenceDay());
        when(arrangements.appendReferenceItem(eq(ACTOR), eq(ITINERARY), any())).thenReturn(
                new ItineraryCommands.CommandResult(ITINERARY, 801L, 2L, false)
        );

        BookingReferenceModels.ConfirmationResult result = service(repository, arrangements, tokens)
                .confirmExternal(ACTOR, ITINERARY, new BookingReferenceModels.ConfirmExternal(
                        commandId, 1L, DAY, "signed"
                ));

        assertEquals(901L, result.referenceId());
        assertEquals(801L, result.itemId());
        assertEquals(2L, result.version());
        assertFalse(result.replayed());
        ArgumentCaptor<BookingReferenceModels.NewConfirmedReference> captured = ArgumentCaptor.forClass(
                BookingReferenceModels.NewConfirmedReference.class
        );
        verify(repository).insert(captured.capture());
        assertEquals(candidate, captured.getValue().value());
        assertEquals(ACTOR, captured.getValue().confirmedByMemberId());
        verify(tokens).requireUnexpired(any(), eq(NOW));
    }

    @Test
    void existingExternalConfirmationCanReplayAfterTheCandidateTokenExpires() {
        BookingReferenceRepository repository = mock(BookingReferenceRepository.class);
        ItineraryArrangementApplicationService arrangements = mock(ItineraryArrangementApplicationService.class);
        CandidateTokenService tokens = mock(CandidateTokenService.class);
        BookingReferenceModels.CandidateDraft candidate = candidate();
        UUID commandId = UUID.fromString("00000000-0000-0000-0000-000000002042");
        when(tokens.verifySignature("expired-but-signed")).thenReturn(new BookingReferenceModels.VerifiedCandidate(
                candidate, NOW.minusSeconds(1)
        ));
        when(repository.findByConfirmationCommand(commandId)).thenReturn(Optional.of(confirmed(commandId, candidate)));
        when(arrangements.requireReferenceDay(ACTOR, ITINERARY, DAY)).thenReturn(referenceDay());
        when(arrangements.appendReferenceItem(eq(ACTOR), eq(ITINERARY), any())).thenReturn(
                new ItineraryCommands.CommandResult(ITINERARY, 801L, 2L, true)
        );

        BookingReferenceModels.ConfirmationResult result = service(repository, arrangements, tokens)
                .confirmExternal(ACTOR, ITINERARY, new BookingReferenceModels.ConfirmExternal(
                        commandId, 1L, DAY, "expired-but-signed"
                ));

        assertTrue(result.replayed());
        verify(tokens, never()).requireUnexpired(any(), any());
        verify(repository, never()).insert(any());
    }

    @Test
    void liveSearchSignsAndCachesNormalizedCandidates() {
        BookingReferenceRepository repository = mock(BookingReferenceRepository.class);
        ItineraryArrangementApplicationService arrangements = mock(ItineraryArrangementApplicationService.class);
        CandidateTokenService tokens = mock(CandidateTokenService.class);
        BookingReferenceSearchGateway gateway = mock(BookingReferenceSearchGateway.class);
        BookingReferenceSearchCache cache = mock(BookingReferenceSearchCache.class);
        BookingReferenceModels.SearchQuery query = new BookingReferenceModels.SearchQuery(
                BookingReferenceModels.ReferenceType.HOTEL, DAY, null, "杭州",
                LocalDate.of(2026, 9, 20), LocalDate.of(2026, 9, 21), 10
        );
        when(arrangements.requireReferenceDay(ACTOR, ITINERARY, DAY)).thenReturn(referenceDay());
        when(cache.find(any())).thenReturn(Optional.empty());
        when(gateway.search(query)).thenReturn(List.of(candidate()));
        when(tokens.issue(any(), any())).thenReturn("signed-candidate");

        BookingReferenceModels.SearchResponse response = service(repository, arrangements, tokens, gateway, cache)
                .search(ACTOR, ITINERARY, query);

        assertEquals(BookingReferenceModels.SearchStatus.LIVE, response.status());
        assertEquals("signed-candidate", response.candidates().get(0).candidateToken());
        verify(cache).put(any(), any(), eq(Duration.ofMinutes(30)));
    }

    @Test
    void unavailableSearchWithoutAValidCacheFallsBackToManualEntry() {
        BookingReferenceRepository repository = mock(BookingReferenceRepository.class);
        ItineraryArrangementApplicationService arrangements = mock(ItineraryArrangementApplicationService.class);
        CandidateTokenService tokens = mock(CandidateTokenService.class);
        BookingReferenceSearchGateway gateway = mock(BookingReferenceSearchGateway.class);
        BookingReferenceSearchCache cache = mock(BookingReferenceSearchCache.class);
        BookingReferenceModels.SearchQuery query = new BookingReferenceModels.SearchQuery(
                BookingReferenceModels.ReferenceType.HOTEL, DAY, null, "杭州",
                LocalDate.of(2026, 9, 20), null, 10
        );
        when(arrangements.requireReferenceDay(ACTOR, ITINERARY, DAY)).thenReturn(referenceDay());
        when(cache.find(any())).thenReturn(Optional.empty());
        when(gateway.search(query)).thenThrow(new ProviderUnavailableException());

        BookingReferenceModels.SearchResponse response = service(repository, arrangements, tokens, gateway, cache)
                .search(ACTOR, ITINERARY, query);

        assertEquals(BookingReferenceModels.SearchStatus.MANUAL_REQUIRED, response.status());
        assertTrue(response.candidates().isEmpty());
    }

    @Test
    void manualConfirmationReplaysWhenTheServerGeneratedSnapshotTimeChanges() {
        BookingReferenceRepository repository = mock(BookingReferenceRepository.class);
        ItineraryArrangementApplicationService arrangements = mock(ItineraryArrangementApplicationService.class);
        CandidateTokenService tokens = mock(CandidateTokenService.class);
        UUID commandId = UUID.fromString("00000000-0000-0000-0000-000000002043");
        BookingReferenceModels.ManualReference manual = new BookingReferenceModels.ManualReference(
                BookingReferenceModels.ReferenceType.HOTEL, "西湖边酒店", null, "杭州",
                null, null, new BigDecimal("688.00"), "CNY"
        );
        BookingReferenceModels.CandidateDraft previousSnapshot = BookingReferenceModels.manualDraft(
                manual, NOW.minusSeconds(60)
        );
        BookingReferenceModels.ConfirmedReference existing = new BookingReferenceModels.ConfirmedReference(
                901L, ITINERARY, DAY, 801L, previousSnapshot, commandId,
                new BookingReferenceCommandHasher().hashManual(ACTOR, ITINERARY, DAY, previousSnapshot), ACTOR,
                NOW.minusSeconds(60), NOW.minusSeconds(60), NOW.minusSeconds(60)
        );
        when(repository.findByConfirmationCommand(commandId)).thenReturn(Optional.of(existing));
        when(arrangements.requireReferenceDay(ACTOR, ITINERARY, DAY)).thenReturn(referenceDay());
        when(arrangements.appendReferenceItem(eq(ACTOR), eq(ITINERARY), any())).thenReturn(
                new ItineraryCommands.CommandResult(ITINERARY, 801L, 2L, true)
        );

        BookingReferenceModels.ConfirmationResult result = service(repository, arrangements, tokens)
                .confirmManual(ACTOR, ITINERARY, new BookingReferenceModels.ConfirmManual(
                        commandId, 1L, DAY, manual
                ));

        assertTrue(result.replayed());
        verify(repository, never()).insert(any());
    }

    private DefaultBookingReferenceApplicationService service(
            BookingReferenceRepository repository,
            ItineraryArrangementApplicationService arrangements,
            CandidateTokenService tokens
    ) {
        return service(repository, arrangements, tokens, mock(BookingReferenceSearchGateway.class), mock(BookingReferenceSearchCache.class));
    }

    private DefaultBookingReferenceApplicationService service(
            BookingReferenceRepository repository,
            ItineraryArrangementApplicationService arrangements,
            CandidateTokenService tokens,
            BookingReferenceSearchGateway gateway,
            BookingReferenceSearchCache cache
    ) {
        ItineraryIdGenerator ids = new java.util.concurrent.atomic.AtomicLong(901L)::getAndIncrement;
        return new DefaultBookingReferenceApplicationService(
                repository, arrangements, gateway, cache, tokens, new BookingReferenceCommandHasher(), ids,
                Clock.fixed(NOW, ZoneOffset.UTC), Duration.ofMinutes(5), Duration.ofMinutes(30)
        );
    }

    private ItineraryArrangementApplicationService.ReferenceDay referenceDay() {
        return new ItineraryArrangementApplicationService.ReferenceDay(
                ITINERARY, DAY, LocalDate.of(2026, 9, 20), "CNY"
        );
    }

    private BookingReferenceModels.ConfirmedReference confirmed(
            UUID commandId,
            BookingReferenceModels.CandidateDraft candidate
    ) {
        return new BookingReferenceModels.ConfirmedReference(
                901L, ITINERARY, DAY, 801L, candidate, commandId,
                new BookingReferenceCommandHasher().hashExternal(ACTOR, ITINERARY, DAY, candidate), ACTOR,
                NOW, NOW, NOW
        );
    }

    private BookingReferenceModels.CandidateDraft candidate() {
        return new BookingReferenceModels.CandidateDraft(
                BookingReferenceModels.ReferenceType.HOTEL, "西湖畔酒店", "双床房", "杭州西湖区",
                Instant.parse("2026-09-20T06:00:00Z"), Instant.parse("2026-09-21T04:00:00Z"),
                BookingReferenceModels.SourceKind.EXTERNAL, "测试供应商", Instant.parse("2026-09-11T00:00:00Z"),
                new BigDecimal("688.00"), "CNY", URI.create("https://provider.example.test/hotel/1")
        );
    }
}
