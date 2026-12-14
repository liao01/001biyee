package com.jiawa.lyw.bookingreference.application;

import com.jiawa.lyw.bookingreference.domain.BookingReferenceModels.CandidateDraft;

import java.math.BigDecimal;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.HexFormat;

/** 为确认重试保留供应商无关的规范化摘要，不保存请求原文。 */
public final class BookingReferenceCommandHasher {
    private static final String SEPARATOR = "\u001f";

    public String hashExternal(long actorMemberId, long itineraryId, long dayId, CandidateDraft candidate) {
        return hash("EXTERNAL", actorMemberId, itineraryId, dayId, candidate, true);
    }

    public String hashManual(long actorMemberId, long itineraryId, long dayId, CandidateDraft candidate) {
        return hash("MANUAL", actorMemberId, itineraryId, dayId, candidate, false);
    }

    private String hash(
            String operation,
            long actorMemberId,
            long itineraryId,
            long dayId,
            CandidateDraft candidate,
            boolean includeSourceUpdatedAt
    ) {
        if (actorMemberId <= 0 || itineraryId <= 0 || dayId <= 0 || candidate == null) {
            throw new IllegalArgumentException("confirmation identity and candidate are required");
        }
        String canonical = String.join(SEPARATOR,
                operation,
                Long.toString(actorMemberId), Long.toString(itineraryId), Long.toString(dayId),
                candidate.type().name(), candidate.title(), value(candidate.summary()), value(candidate.placeName()),
                instant(candidate.startAt()), instant(candidate.endAt()), candidate.sourceKind().name(),
                candidate.sourceName(), includeSourceUpdatedAt ? instant(candidate.sourceUpdatedAt()) : "",
                decimal(candidate.referencePrice()),
                value(candidate.currency()), value(candidate.externalUrl() == null ? null : candidate.externalUrl().toString())
        );
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(
                    canonical.getBytes(java.nio.charset.StandardCharsets.UTF_8)
            ));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is unavailable", exception);
        }
    }

    private static String value(String value) {
        return value == null ? "" : value;
    }

    private static String instant(Instant value) {
        return value == null ? "" : value.toString();
    }

    private static String decimal(BigDecimal value) {
        return value == null ? "" : value.stripTrailingZeros().toPlainString();
    }
}
