package com.jiawa.lyw.bookingreference.api;

import com.jiawa.lyw.bookingreference.domain.BookingReferenceModels;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

public final class BookingReferenceHttpModels {
    private BookingReferenceHttpModels() {
    }

    public record SearchResponse(
            BookingReferenceModels.SearchStatus status,
            List<CandidateResponse> items,
            boolean stale
    ) {
        static SearchResponse from(BookingReferenceModels.SearchResponse response) {
            return new SearchResponse(
                    response.status(), response.candidates().stream().map(CandidateResponse::from).toList(), response.stale()
            );
        }
    }

    public record CandidateResponse(
            String candidateToken,
            BookingReferenceModels.ReferenceType type,
            String title,
            String summary,
            String placeName,
            Instant startAt,
            Instant endAt,
            BookingReferenceModels.SourceKind sourceKind,
            String sourceName,
            Instant sourceUpdatedAt,
            BigDecimal referencePrice,
            String currency,
            String externalUrl
    ) {
        static CandidateResponse from(BookingReferenceModels.Candidate candidate) {
            BookingReferenceModels.CandidateDraft value = candidate.value();
            return new CandidateResponse(
                    candidate.candidateToken(), value.type(), value.title(), value.summary(), value.placeName(),
                    value.startAt(), value.endAt(), value.sourceKind(), value.sourceName(), value.sourceUpdatedAt(),
                    value.referencePrice(), value.currency(),
                    value.externalUrl() == null ? null : value.externalUrl().toString()
            );
        }
    }

    public record ConfirmExternalRequest(UUID commandId, long expectedVersion, long dayId, String candidateToken) {
        BookingReferenceModels.ConfirmExternal command() {
            return new BookingReferenceModels.ConfirmExternal(commandId, expectedVersion, dayId, candidateToken);
        }
    }

    public record ManualReferenceRequest(
            BookingReferenceModels.ReferenceType type,
            String title,
            String summary,
            String placeName,
            Instant startAt,
            Instant endAt,
            BigDecimal referencePrice,
            String currency
    ) {
        BookingReferenceModels.ManualReference reference() {
            return new BookingReferenceModels.ManualReference(
                    type, title, summary, placeName, startAt, endAt, referencePrice, currency
            );
        }
    }

    public record ConfirmManualRequest(
            UUID commandId,
            long expectedVersion,
            long dayId,
            ManualReferenceRequest reference
    ) {
        BookingReferenceModels.ConfirmManual command() {
            return new BookingReferenceModels.ConfirmManual(
                    commandId, expectedVersion, dayId, reference == null ? null : reference.reference()
            );
        }
    }

    public record ConfirmationResponse(String referenceId, String itemId, long version, boolean replayed) {
        static ConfirmationResponse from(BookingReferenceModels.ConfirmationResult result) {
            return new ConfirmationResponse(
                    Long.toString(result.referenceId()), Long.toString(result.itemId()), result.version(), result.replayed()
            );
        }
    }

    public record ConfirmedReferenceResponse(
            String id,
            String dayId,
            String itemId,
            BookingReferenceModels.ReferenceType type,
            String title,
            String summary,
            String placeName,
            Instant startAt,
            Instant endAt,
            BookingReferenceModels.SourceKind sourceKind,
            String sourceName,
            Instant sourceUpdatedAt,
            BigDecimal referencePrice,
            String currency,
            String externalUrl,
            Instant confirmedAt
    ) {
        static ConfirmedReferenceResponse from(BookingReferenceModels.ConfirmedReference reference) {
            BookingReferenceModels.CandidateDraft value = reference.value();
            return new ConfirmedReferenceResponse(
                    Long.toString(reference.id()), Long.toString(reference.dayId()), Long.toString(reference.itemId()),
                    value.type(), value.title(), value.summary(), value.placeName(), value.startAt(), value.endAt(),
                    value.sourceKind(), value.sourceName(), value.sourceUpdatedAt(), value.referencePrice(), value.currency(),
                    value.externalUrl() == null ? null : value.externalUrl().toString(), reference.confirmedAt()
            );
        }
    }

    public record ErrorContent(String errorCode) {
    }
}
