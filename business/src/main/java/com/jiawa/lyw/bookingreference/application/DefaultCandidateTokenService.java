package com.jiawa.lyw.bookingreference.application;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.jiawa.lyw.bookingreference.domain.BookingReferenceError;
import com.jiawa.lyw.bookingreference.domain.BookingReferenceException;
import com.jiawa.lyw.bookingreference.domain.BookingReferenceModels.CandidateDraft;
import com.jiawa.lyw.bookingreference.domain.BookingReferenceModels.VerifiedCandidate;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.Base64;
import java.util.Objects;

/** HMAC-SHA-256 紧凑令牌；载荷仅包含已规范化的供应商无关候选快照。 */
public final class DefaultCandidateTokenService implements CandidateTokenService {
    private static final int TOKEN_VERSION = 1;
    private static final int MAX_TOKEN_LENGTH = 4096;

    private final byte[] key;
    private final ObjectMapper json;

    public DefaultCandidateTokenService(String signingKey) {
        this(signingKey, new ObjectMapper().findAndRegisterModules());
    }

    DefaultCandidateTokenService(String signingKey, ObjectMapper json) {
        this.key = requireKey(signingKey);
        this.json = Objects.requireNonNull(json, "json").copy().findAndRegisterModules();
    }

    @Override
    public String issue(CandidateDraft candidate, Instant expiresAt) {
        if (candidate == null || expiresAt == null) {
            throw invalidToken();
        }
        try {
            byte[] payload = json.writeValueAsBytes(new TokenPayload(TOKEN_VERSION, candidate, expiresAt));
            String encodedPayload = Base64.getUrlEncoder().withoutPadding().encodeToString(payload);
            String token = encodedPayload + "." + Base64.getUrlEncoder().withoutPadding()
                    .encodeToString(signature(encodedPayload.getBytes(StandardCharsets.US_ASCII)));
            if (token.length() > MAX_TOKEN_LENGTH) {
                throw invalidToken();
            }
            return token;
        } catch (JsonProcessingException exception) {
            throw invalidToken();
        }
    }

    @Override
    public VerifiedCandidate verifySignature(String token) {
        if (token == null || token.length() > MAX_TOKEN_LENGTH) {
            throw invalidToken();
        }
        int separator = token.indexOf('.');
        if (separator <= 0 || separator != token.lastIndexOf('.') || separator == token.length() - 1) {
            throw invalidToken();
        }
        try {
            String encodedPayload = token.substring(0, separator);
            byte[] provided = Base64.getUrlDecoder().decode(token.substring(separator + 1));
            byte[] expected = signature(encodedPayload.getBytes(StandardCharsets.US_ASCII));
            if (!MessageDigest.isEqual(expected, provided)) {
                throw invalidToken();
            }
            TokenPayload payload = json.readValue(Base64.getUrlDecoder().decode(encodedPayload), TokenPayload.class);
            if (payload.version() != TOKEN_VERSION || payload.candidate() == null || payload.expiresAt() == null) {
                throw invalidToken();
            }
            return new VerifiedCandidate(payload.candidate(), payload.expiresAt());
        } catch (IllegalArgumentException | IOException exception) {
            throw invalidToken();
        }
    }

    @Override
    public void requireUnexpired(VerifiedCandidate candidate, Instant now) {
        if (candidate == null || now == null || !candidate.expiresAt().isAfter(now)) {
            throw invalidToken();
        }
    }

    private byte[] signature(byte[] value) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(key, "HmacSHA256"));
            return mac.doFinal(value);
        } catch (GeneralSecurityException exception) {
            throw new IllegalStateException("HMAC-SHA-256 is unavailable", exception);
        }
    }

    private static byte[] requireKey(String signingKey) {
        if (signingKey == null || signingKey.isBlank()) {
            throw new IllegalArgumentException("Candidate signing key is missing or unsafe");
        }
        byte[] value = signingKey.strip().getBytes(StandardCharsets.UTF_8);
        if (value.length < 32 || value.length > 512 || "change-me".equalsIgnoreCase(signingKey.strip())) {
            throw new IllegalArgumentException("Candidate signing key is missing or unsafe");
        }
        return value.clone();
    }

    private static BookingReferenceException invalidToken() {
        return new BookingReferenceException(BookingReferenceError.INVALID_CANDIDATE_TOKEN, "预订候选无效");
    }

    private record TokenPayload(int version, CandidateDraft candidate, Instant expiresAt) {
    }
}
