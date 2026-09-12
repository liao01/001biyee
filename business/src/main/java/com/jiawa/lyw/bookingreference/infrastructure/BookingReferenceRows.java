package com.jiawa.lyw.bookingreference.infrastructure;

import java.math.BigDecimal;
import java.time.Instant;

public final class BookingReferenceRows {
    private BookingReferenceRows() {
    }

    public record ReferenceRow(
            long id,
            long itineraryId,
            long itineraryDayId,
            long itemId,
            String referenceType,
            String sourceKind,
            String sourceName,
            String title,
            String summary,
            String placeName,
            Instant startAt,
            Instant endAt,
            Instant sourceUpdatedAt,
            BigDecimal referencePrice,
            String currency,
            String externalUrl,
            String confirmationCommandId,
            String requestHash,
            long confirmedByMemberId,
            Instant confirmedAt,
            Instant createdAt,
            Instant updatedAt
    ) {
    }
}
