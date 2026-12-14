package com.jiawa.lyw.bookingreference.application;

import com.jiawa.lyw.bookingreference.domain.BookingReferenceModels.CandidateDraft;
import com.jiawa.lyw.bookingreference.domain.BookingReferenceModels.ReferenceType;
import com.jiawa.lyw.bookingreference.domain.BookingReferenceModels.SourceKind;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.net.URI;
import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

class BookingReferenceCommandHasherTests {
    @Test
    void producesStableHashForSameNormalizedExternalConfirmation() {
        BookingReferenceCommandHasher hasher = new BookingReferenceCommandHasher();
        CandidateDraft candidate = candidate("  西湖畔酒店  ", new BigDecimal("688.00"));

        String first = hasher.hashExternal(42L, 701L, 30L, candidate);
        String second = hasher.hashExternal(42L, 701L, 30L, candidate("西湖畔酒店", new BigDecimal("688.0")));

        assertEquals(first, second);
    }

    @Test
    void changesHashWhenTheConfirmedPriceChanges() {
        BookingReferenceCommandHasher hasher = new BookingReferenceCommandHasher();

        String original = hasher.hashExternal(42L, 701L, 30L, candidate("西湖畔酒店", new BigDecimal("688.00")));
        String changed = hasher.hashExternal(42L, 701L, 30L, candidate("西湖畔酒店", new BigDecimal("689.00")));

        assertNotEquals(original, changed);
    }

    @Test
    void keepsManualConfirmationHashStableAcrossTheServerConfirmationTimestamp() {
        BookingReferenceCommandHasher hasher = new BookingReferenceCommandHasher();
        CandidateDraft first = manualCandidate(Instant.parse("2026-09-12T00:00:00Z"));
        CandidateDraft retry = manualCandidate(Instant.parse("2026-09-12T00:01:00Z"));

        assertEquals(
                hasher.hashManual(42L, 701L, 30L, first),
                hasher.hashManual(42L, 701L, 30L, retry)
        );
    }

    private CandidateDraft candidate(String title, BigDecimal price) {
        return new CandidateDraft(
                ReferenceType.HOTEL, title, "双床房", "杭州西湖区",
                Instant.parse("2026-09-01T06:00:00Z"), Instant.parse("2026-09-02T04:00:00Z"),
                SourceKind.EXTERNAL, "测试供应商", Instant.parse("2026-09-01T00:00:00Z"),
                price, "CNY", URI.create("https://provider.example.test/reference/1")
        );
    }

    private CandidateDraft manualCandidate(Instant sourceUpdatedAt) {
        return new CandidateDraft(
                ReferenceType.HOTEL, "西湖畔酒店", "双床房", "杭州西湖区",
                Instant.parse("2026-09-01T06:00:00Z"), Instant.parse("2026-09-02T04:00:00Z"),
                SourceKind.MANUAL, "手工录入", sourceUpdatedAt, new BigDecimal("688.00"), "CNY", null
        );
    }
}
