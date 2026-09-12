package com.jiawa.lyw.bookingreference.infrastructure;

import com.jiawa.lyw.bookingreference.application.BookingReferenceRepository;
import com.jiawa.lyw.bookingreference.domain.BookingReferenceModels;

import java.net.URI;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public final class MyBatisBookingReferenceRepository implements BookingReferenceRepository {
    private final BookingReferenceMapper mapper;

    public MyBatisBookingReferenceRepository(BookingReferenceMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public Optional<BookingReferenceModels.ConfirmedReference> findByConfirmationCommand(UUID commandId) {
        return Optional.ofNullable(mapper.findByConfirmationCommand(commandId.toString())).map(this::confirmed);
    }

    @Override
    public List<BookingReferenceModels.ConfirmedReference> findByItinerary(long itineraryId) {
        return mapper.findByItinerary(itineraryId).stream().map(this::confirmed).toList();
    }

    @Override
    public void insert(BookingReferenceModels.NewConfirmedReference reference) {
        BookingReferenceModels.CandidateDraft value = reference.value();
        mapper.insert(new BookingReferenceRows.ReferenceRow(
                reference.id(), reference.itineraryId(), reference.dayId(), reference.itemId(),
                value.type().name(), value.sourceKind().name(), value.sourceName(), value.title(),
                value.summary(), value.placeName(), value.startAt(), value.endAt(), value.sourceUpdatedAt(),
                value.referencePrice(), value.currency(), value.externalUrl() == null ? null : value.externalUrl().toString(),
                reference.confirmationCommandId().toString(), reference.requestHash(), reference.confirmedByMemberId(),
                reference.confirmedAt(), null, null
        ));
    }

    private BookingReferenceModels.ConfirmedReference confirmed(BookingReferenceRows.ReferenceRow row) {
        BookingReferenceModels.CandidateDraft value = new BookingReferenceModels.CandidateDraft(
                BookingReferenceModels.ReferenceType.valueOf(row.referenceType()), row.title(), row.summary(),
                row.placeName(), row.startAt(), row.endAt(), BookingReferenceModels.SourceKind.valueOf(row.sourceKind()),
                row.sourceName(), row.sourceUpdatedAt(), row.referencePrice(), row.currency(),
                row.externalUrl() == null ? null : URI.create(row.externalUrl())
        );
        return new BookingReferenceModels.ConfirmedReference(
                row.id(), row.itineraryId(), row.itineraryDayId(), row.itemId(), value,
                UUID.fromString(row.confirmationCommandId()), row.requestHash(), row.confirmedByMemberId(),
                row.confirmedAt(), row.createdAt(), row.updatedAt()
        );
    }
}
