package com.jiawa.lyw.bookingreference.domain;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.net.URI;
import java.time.Instant;
import java.time.LocalDate;

import static com.jiawa.lyw.bookingreference.domain.BookingReferenceModels.ReferenceType;
import static com.jiawa.lyw.bookingreference.domain.BookingReferenceModels.SearchQuery;
import static com.jiawa.lyw.bookingreference.domain.BookingReferenceModels.SourceKind;
import static com.jiawa.lyw.bookingreference.domain.BookingReferenceModels.CandidateDraft;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class BookingReferenceModelsTests {
    @Test
    void hotelSearchRequiresDestinationAndStartDate() {
        assertThrows(BookingReferenceException.class, () -> new SearchQuery(
                ReferenceType.HOTEL, 30L, null, "杭州", null, null, 10
        ));
    }

    @Test
    void transportSearchRequiresOriginDestinationAndStartDate() {
        assertThrows(BookingReferenceException.class, () -> new SearchQuery(
                ReferenceType.TRAIN, 30L, null, "杭州", LocalDate.of(2026, 9, 1), null, 10
        ));
    }

    @Test
    void searchTextValidationReportsAQueryError() {
        BookingReferenceException exception = assertThrows(BookingReferenceException.class, () -> new SearchQuery(
                ReferenceType.HOTEL, 30L, null, "杭".repeat(81), LocalDate.of(2026, 9, 1), null, 10
        ));

        assertEquals(BookingReferenceError.INVALID_SEARCH_QUERY, exception.error());
    }

    @Test
    void manualCandidateCannotClaimAnExternalLink() {
        assertThrows(BookingReferenceException.class, () -> candidate(
                SourceKind.MANUAL, URI.create("https://provider.example.test/reference/1")
        ));
    }

    @Test
    void externalCandidateAcceptsNormalizedSourcePriceAndHttpsLink() {
        assertDoesNotThrow(() -> candidate(
                SourceKind.EXTERNAL, URI.create("https://provider.example.test/reference/1")
        ));
    }

    private CandidateDraft candidate(SourceKind sourceKind, URI externalUrl) {
        return new CandidateDraft(
                ReferenceType.HOTEL, "西湖畔酒店", "双床房", "杭州西湖区",
                Instant.parse("2026-09-01T06:00:00Z"), Instant.parse("2026-09-02T04:00:00Z"),
                sourceKind, sourceKind == SourceKind.MANUAL ? "手工录入" : "测试供应商",
                Instant.parse("2026-09-01T00:00:00Z"), new BigDecimal("688.00"), "CNY", externalUrl
        );
    }
}
