package com.jiawa.lyw.bookingreference.domain;

import java.math.BigDecimal;
import java.net.URI;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;

/** 预订参考的供应商无关模型；确认后的快照由独立模块保存，不进入行程核心契约。 */
public final class BookingReferenceModels {
    private BookingReferenceModels() {
    }

    public enum ReferenceType {
        HOTEL,
        TRAIN,
        FLIGHT
    }

    public enum SourceKind {
        EXTERNAL,
        MANUAL
    }

    public enum SearchStatus {
        LIVE,
        CACHED,
        MANUAL_REQUIRED
    }

    public record SearchQuery(
            ReferenceType type,
            long targetDayId,
            String origin,
            String destination,
            LocalDate startDate,
            LocalDate endDate,
            int limit
    ) {
        public SearchQuery {
            if (type == null || targetDayId <= 0 || limit < 1 || limit > 20) {
                throw invalidSearchQuery();
            }
            origin = optionalText(origin, 80, BookingReferenceModels::invalidSearchQuery);
            destination = requiredText(destination, 80, BookingReferenceModels::invalidSearchQuery);
            if (startDate == null || (endDate != null && endDate.isBefore(startDate))) {
                throw invalidSearchQuery();
            }
            if ((type == ReferenceType.TRAIN || type == ReferenceType.FLIGHT)
                    && origin == null) {
                throw invalidSearchQuery();
            }
        }
    }

    public record CandidateDraft(
            ReferenceType type,
            String title,
            String summary,
            String placeName,
            Instant startAt,
            Instant endAt,
            SourceKind sourceKind,
            String sourceName,
            Instant sourceUpdatedAt,
            BigDecimal referencePrice,
            String currency,
            URI externalUrl
    ) {
        public CandidateDraft {
            if (type == null || sourceKind == null || sourceUpdatedAt == null
                    || (startAt != null && endAt != null && endAt.isBefore(startAt))) {
                throw invalidReference();
            }
            title = requiredText(title, 200, BookingReferenceModels::invalidReference);
            summary = optionalText(summary, 500);
            placeName = optionalText(placeName, 200);
            sourceName = requiredText(sourceName, 100, BookingReferenceModels::invalidReference);
            referencePrice = normalizePrice(referencePrice);
            currency = normalizeCurrency(referencePrice, currency);
            externalUrl = validateExternalUrl(sourceKind, externalUrl);
        }
    }

    public record Candidate(String candidateToken, CandidateDraft value) {
        public Candidate {
            candidateToken = requiredText(candidateToken, 4096, BookingReferenceModels::invalidCandidateToken);
            value = Objects.requireNonNull(value, "value");
        }
    }

    public record SearchCacheKey(String value) {
        public SearchCacheKey {
            if (value == null || !value.matches("^[0-9a-f]{64}$")) {
                throw invalidSearchQuery();
            }
        }
    }

    public record CachedSearch(List<CandidateDraft> candidates, Instant freshUntil, Instant validUntil) {
        public CachedSearch {
            candidates = candidates == null ? List.of() : List.copyOf(candidates);
            if (freshUntil == null || validUntil == null || validUntil.isBefore(freshUntil)) {
                throw invalidReference();
            }
        }
    }

    public record VerifiedCandidate(CandidateDraft candidate, Instant expiresAt) {
        public VerifiedCandidate {
            candidate = Objects.requireNonNull(candidate, "candidate");
            expiresAt = Objects.requireNonNull(expiresAt, "expiresAt");
        }
    }

    public record SearchResponse(SearchStatus status, List<Candidate> candidates, boolean stale) {
        public SearchResponse {
            if (status == null) {
                throw invalidReference();
            }
            candidates = candidates == null ? List.of() : List.copyOf(candidates);
            if (status == SearchStatus.MANUAL_REQUIRED && (!candidates.isEmpty() || stale)) {
                throw invalidReference();
            }
        }

        public static SearchResponse manualRequired() {
            return new SearchResponse(SearchStatus.MANUAL_REQUIRED, List.of(), false);
        }
    }

    public record ConfirmExternal(UUID commandId, long expectedVersion, long dayId, String candidateToken) {
        public ConfirmExternal {
            if (commandId == null || expectedVersion < 1 || dayId <= 0) {
                throw invalidReference();
            }
            candidateToken = requiredText(candidateToken, 4096, BookingReferenceModels::invalidCandidateToken);
        }
    }

    public record ManualReference(
            ReferenceType type,
            String title,
            String summary,
            String placeName,
            Instant startAt,
            Instant endAt,
            BigDecimal referencePrice,
            String currency
    ) {
        public ManualReference {
            new CandidateDraft(type, title, summary, placeName, startAt, endAt,
                    SourceKind.MANUAL, "手工录入", Instant.EPOCH, referencePrice, currency, null);
            title = requiredText(title, 200, BookingReferenceModels::invalidReference);
            summary = optionalText(summary, 500);
            placeName = optionalText(placeName, 200);
            referencePrice = normalizePrice(referencePrice);
            currency = normalizeCurrency(referencePrice, currency);
        }
    }

    public record ConfirmManual(UUID commandId, long expectedVersion, long dayId, ManualReference reference) {
        public ConfirmManual {
            if (commandId == null || expectedVersion < 1 || dayId <= 0 || reference == null) {
                throw invalidReference();
            }
        }
    }

    public record ConfirmedReference(
            long id,
            long itineraryId,
            long dayId,
            long itemId,
            CandidateDraft value,
            UUID confirmationCommandId,
            String requestHash,
            long confirmedByMemberId,
            Instant confirmedAt,
            Instant createdAt,
            Instant updatedAt
    ) {
        public ConfirmedReference {
            if (id <= 0 || itineraryId <= 0 || dayId <= 0 || itemId <= 0 || confirmedByMemberId <= 0
                    || value == null || confirmationCommandId == null || requestHash == null
                    || !requestHash.matches("^[0-9a-f]{64}$") || confirmedAt == null
                    || createdAt == null || updatedAt == null) {
                throw invalidReference();
            }
        }
    }

    public record NewConfirmedReference(
            long id,
            long itineraryId,
            long dayId,
            long itemId,
            CandidateDraft value,
            UUID confirmationCommandId,
            String requestHash,
            long confirmedByMemberId,
            Instant confirmedAt
    ) {
        public NewConfirmedReference {
            if (id <= 0 || itineraryId <= 0 || dayId <= 0 || itemId <= 0 || confirmedByMemberId <= 0
                    || value == null || confirmationCommandId == null || requestHash == null
                    || !requestHash.matches("^[0-9a-f]{64}$") || confirmedAt == null) {
                throw invalidReference();
            }
        }
    }

    public record ConfirmationResult(long referenceId, long itemId, long version, boolean replayed) {
        public ConfirmationResult {
            if (referenceId <= 0 || itemId <= 0 || version < 1) {
                throw invalidReference();
            }
        }
    }

    public static CandidateDraft manualDraft(ManualReference reference, Instant confirmedAt) {
        return new CandidateDraft(
                reference.type(), reference.title(), reference.summary(), reference.placeName(),
                reference.startAt(), reference.endAt(), SourceKind.MANUAL, "手工录入", confirmedAt,
                reference.referencePrice(), reference.currency(), null
        );
    }

    private static BigDecimal normalizePrice(BigDecimal value) {
        if (value == null) {
            return null;
        }
        if (value.signum() < 0 || value.scale() > 2 || value.precision() > 12) {
            throw invalidReference();
        }
        return value.stripTrailingZeros();
    }

    private static String normalizeCurrency(BigDecimal price, String value) {
        String normalized = optionalText(value, 3);
        if (price == null) {
            if (normalized != null) {
                throw invalidReference();
            }
            return null;
        }
        if (normalized == null) {
            throw invalidReference();
        }
        normalized = normalized.toUpperCase(Locale.ROOT);
        if (!normalized.matches("^[A-Z]{3}$")) {
            throw invalidReference();
        }
        return normalized;
    }

    private static URI validateExternalUrl(SourceKind sourceKind, URI value) {
        if (sourceKind == SourceKind.MANUAL) {
            if (value != null) {
                throw invalidReference();
            }
            return null;
        }
        if (value == null) {
            return null;
        }
        if (!"https".equalsIgnoreCase(value.getScheme()) || value.getHost() == null || value.getUserInfo() != null
                || value.toString().length() > 2048) {
            throw invalidReference();
        }
        return value.normalize();
    }

    private static String requiredText(String value, int maximum, InvalidFactory factory) {
        String normalized = optionalText(value, maximum, factory);
        if (normalized == null) {
            throw factory.create();
        }
        return normalized;
    }

    private static String optionalText(String value, int maximum) {
        return optionalText(value, maximum, BookingReferenceModels::invalidReference);
    }

    private static String optionalText(String value, int maximum, InvalidFactory factory) {
        if (value == null) {
            return null;
        }
        String normalized = value.strip();
        if (normalized.isEmpty()) {
            return null;
        }
        if (normalized.length() > maximum) {
            throw factory.create();
        }
        return normalized;
    }

    private static BookingReferenceException invalidSearchQuery() {
        return new BookingReferenceException(BookingReferenceError.INVALID_SEARCH_QUERY, "预订检索条件无效");
    }

    private static BookingReferenceException invalidReference() {
        return new BookingReferenceException(BookingReferenceError.INVALID_REFERENCE, "预订参考信息无效");
    }

    private static BookingReferenceException invalidCandidateToken() {
        return new BookingReferenceException(BookingReferenceError.INVALID_CANDIDATE_TOKEN, "预订候选无效");
    }

    @FunctionalInterface
    private interface InvalidFactory {
        BookingReferenceException create();
    }
}
