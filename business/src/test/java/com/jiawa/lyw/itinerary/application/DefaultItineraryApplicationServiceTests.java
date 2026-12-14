package com.jiawa.lyw.itinerary.application;

import com.jiawa.lyw.itinerary.domain.ItineraryModels;
import com.jiawa.lyw.itinerary.domain.ItineraryError;
import com.jiawa.lyw.itinerary.domain.ItineraryException;
import com.jiawa.lyw.itinerary.domain.ItineraryStatus;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.Currency;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class DefaultItineraryApplicationServiceTests {
    @Test
    void exposesOnlyTheReferenceDayContextNeededByBookingReference() {
        ItineraryRepository repository = mock(ItineraryRepository.class);
        when(repository.findSnapshot(701L)).thenReturn(Optional.of(snapshot()));
        ItineraryArrangementApplicationService arrangements = service(repository);

        var day = arrangements.requireReferenceDay(42L, 701L, 30L);

        assertEquals(701L, day.itineraryId());
        assertEquals(30L, day.dayId());
        assertEquals(LocalDate.of(2026, 9, 1), day.date());
        assertEquals("CNY", day.baseCurrency());
    }

    @Test
    void verifiesReferenceReadAccessEvenWhenNoConfirmedReferenceExistsYet() {
        ItineraryRepository repository = mock(ItineraryRepository.class);
        when(repository.findSnapshot(701L)).thenReturn(Optional.of(snapshot()));

        assertDoesNotThrow(() -> service(repository).requireReferenceItinerary(42L, 701L));
    }

    @Test
    void appendReferenceItemDelegatesToTheExistingItineraryCommandBoundary() {
        ItineraryRepository repository = mock(ItineraryRepository.class);
        ItineraryCommands.CommandEnvelope<ItineraryCommands.AddItem> command = new ItineraryCommands.CommandEnvelope<>(
                UUID.fromString("00000000-0000-0000-0000-000000002001"), 1L,
                new ItineraryCommands.AddItem(30L, "入住西湖畔酒店", "杭州西湖区", null, null, null, null)
        );
        ItineraryCommands.CommandResult expected = new ItineraryCommands.CommandResult(701L, 801L, 2L, false);
        DefaultItineraryApplicationService service = new DefaultItineraryApplicationService(
                repository, new OwnerOnlyItineraryAccessPolicy(), new AtomicLong(900L)::incrementAndGet,
                new ItineraryCommandHasher(), fixedClock()
        ) {
            @Override
            public ItineraryCommands.CommandResult addItem(
                    long actorMemberId,
                    long itineraryId,
                    ItineraryCommands.CommandEnvelope<ItineraryCommands.AddItem> value
            ) {
                assertEquals(42L, actorMemberId);
                assertEquals(701L, itineraryId);
                assertSame(command, value);
                return expected;
            }
        };

        assertSame(expected, ((ItineraryArrangementApplicationService) service)
                .appendReferenceItem(42L, 701L, command));
    }

    @Test
    void appendReferenceItemOwnsTheSameTransactionBoundaryAsAddingAnItem() throws NoSuchMethodException {
        Transactional transaction = DefaultItineraryApplicationService.class
                .getMethod("appendReferenceItem", long.class, long.class, ItineraryCommands.CommandEnvelope.class)
                .getAnnotation(Transactional.class);

        assertNotNull(transaction);
        assertEquals(Isolation.READ_COMMITTED, transaction.isolation());
    }

    @Test
    void ownerTransferAdvancesTheCoreVersionAndChangesTheSingleOwner() {
        ItineraryRepository repository = mock(ItineraryRepository.class);
        when(repository.findSnapshotForUpdate(701L)).thenReturn(Optional.of(snapshot(3L)));
        when(repository.updateOwnerMemberId(eq(701L), eq(3L), eq(88L), eq(4L), any(Instant.class)))
                .thenReturn(1);
        ItineraryOwnershipApplicationService ownership = (ItineraryOwnershipApplicationService) service(repository);

        var transferred = ownership.transfer(42L, 701L, 3L, 88L);

        assertEquals(701L, transferred.itineraryId());
        assertEquals(88L, transferred.ownerMemberId());
        assertEquals(4L, transferred.version());
        verify(repository).updateOwnerMemberId(eq(701L), eq(3L), eq(88L), eq(4L), any(Instant.class));
    }

    @Test
    void nonOwnerCannotTransferTheItinerary() {
        ItineraryRepository repository = mock(ItineraryRepository.class);
        when(repository.findSnapshotForUpdate(701L)).thenReturn(Optional.of(snapshot(3L)));
        ItineraryOwnershipApplicationService ownership = (ItineraryOwnershipApplicationService) service(repository);

        var exception = assertThrows(ItineraryException.class, () -> ownership.transfer(7L, 701L, 3L, 88L));

        assertEquals(ItineraryError.ITINERARY_NOT_FOUND, exception.error());
    }

    @Test
    void readableOwnershipContextUsesTheSingleItineraryAccessPolicy() {
        ItineraryRepository repository = mock(ItineraryRepository.class);
        ItineraryAccessPolicy accessPolicy = mock(ItineraryAccessPolicy.class);
        when(repository.findSnapshot(701L)).thenReturn(Optional.of(snapshot(3L)));
        ItineraryOwnershipApplicationService ownership = new DefaultItineraryApplicationService(
                repository, accessPolicy, new AtomicLong(900L)::incrementAndGet,
                new ItineraryCommandHasher(), fixedClock()
        );

        var context = ownership.requireReadable(88L, 701L);

        assertEquals(42L, context.ownerMemberId());
        verify(accessPolicy).assertCanRead(88L, 701L, 42L);
    }

    private ItineraryArrangementApplicationService service(ItineraryRepository repository) {
        return new DefaultItineraryApplicationService(
                repository, new OwnerOnlyItineraryAccessPolicy(), new AtomicLong(900L)::incrementAndGet,
                new ItineraryCommandHasher(), fixedClock()
        );
    }

    private ItineraryModels.Snapshot snapshot() {
        return snapshot(1L);
    }

    private ItineraryModels.Snapshot snapshot(long version) {
        return new ItineraryModels.Snapshot(
                701L, 42L, "杭州周末", LocalDate.of(2026, 9, 1), LocalDate.of(2026, 9, 2),
                ZoneId.of("Asia/Shanghai"), Currency.getInstance("CNY"), ItineraryStatus.DRAFT, version,
                List.of(), List.of(new ItineraryModels.Day(30L, LocalDate.of(2026, 9, 1), List.of()))
        );
    }

    private Clock fixedClock() {
        return Clock.fixed(Instant.parse("2026-09-12T00:00:00Z"), ZoneOffset.UTC);
    }
}
