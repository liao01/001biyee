package com.jiawa.lyw.bookingreference.application;

import com.jiawa.lyw.bookingreference.domain.BookingReferenceException;
import com.jiawa.lyw.bookingreference.domain.BookingReferenceModels;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.net.URI;
import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class DefaultCandidateTokenServiceTests {
    private static final Instant EXPIRES_AT = Instant.parse("2026-09-12T00:05:00Z");
    private final CandidateTokenService tokens = new DefaultCandidateTokenService("a".repeat(32));

    @Test
    void restoresTheOriginalCandidateWhenTheSignatureIsValid() {
        String token = tokens.issue(candidate(), EXPIRES_AT);

        BookingReferenceModels.VerifiedCandidate verified = tokens.verifySignature(token);

        assertEquals(candidate(), verified.candidate());
        assertEquals(EXPIRES_AT, verified.expiresAt());
    }

    @Test
    void rejectsTamperedOrExpiredCandidateTokens() {
        String token = tokens.issue(candidate(), EXPIRES_AT);
        assertThrows(BookingReferenceException.class, () -> tokens.verifySignature(token + "x"));

        BookingReferenceModels.VerifiedCandidate verified = tokens.verifySignature(token);
        assertThrows(BookingReferenceException.class, () ->
                tokens.requireUnexpired(verified, Instant.parse("2026-09-12T00:06:00Z")));
    }

    private BookingReferenceModels.CandidateDraft candidate() {
        return new BookingReferenceModels.CandidateDraft(
                BookingReferenceModels.ReferenceType.FLIGHT, "杭州—北京航班", "经济舱", "杭州萧山机场",
                Instant.parse("2026-09-20T01:30:00Z"), Instant.parse("2026-09-20T04:00:00Z"),
                BookingReferenceModels.SourceKind.EXTERNAL, "测试供应商", Instant.parse("2026-09-10T00:00:00Z"),
                new BigDecimal("850.00"), "CNY", URI.create("https://provider.example.test/flight/1")
        );
    }
}
