package com.jiawa.lyw.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Locale;
import java.util.Set;

/** 预订参考外部检索、缓存与候选签名的唯一后端配置事实源。 */
@ConfigurationProperties(prefix = "app.booking-reference")
public record BookingReferenceProperties(
        URI providerBaseUrl,
        String providerToken,
        String providerSourceName,
        String candidateSigningKey,
        Duration connectTimeout,
        Duration responseTimeout,
        Duration freshTtl,
        Duration fallbackTtl,
        int maxResponseBytes,
        int maxResults
) {
    private static final Duration MAX_TIMEOUT = Duration.ofMinutes(2);
    private static final Duration DEFAULT_CONNECT_TIMEOUT = Duration.ofSeconds(1);
    private static final Duration DEFAULT_RESPONSE_TIMEOUT = Duration.ofSeconds(3);
    private static final Duration DEFAULT_FRESH_TTL = Duration.ofMinutes(5);
    private static final Duration DEFAULT_FALLBACK_TTL = Duration.ofMinutes(30);
    private static final int MIN_RESPONSE_BYTES = 1_024;
    private static final int MAX_RESPONSE_BYTES = 512 * 1_024;
    private static final int DEFAULT_RESPONSE_BYTES = 256 * 1_024;
    private static final int DEFAULT_MAX_RESULTS = 20;

    public BookingReferenceProperties {
        connectTimeout = connectTimeout == null ? DEFAULT_CONNECT_TIMEOUT : connectTimeout;
        responseTimeout = responseTimeout == null ? DEFAULT_RESPONSE_TIMEOUT : responseTimeout;
        freshTtl = freshTtl == null ? DEFAULT_FRESH_TTL : freshTtl;
        fallbackTtl = fallbackTtl == null ? DEFAULT_FALLBACK_TTL : fallbackTtl;
        maxResponseBytes = maxResponseBytes == 0 ? DEFAULT_RESPONSE_BYTES : maxResponseBytes;
        maxResults = maxResults == 0 ? DEFAULT_MAX_RESULTS : maxResults;
        if (providerBaseUrl != null) {
            if (providerBaseUrl.getScheme() == null
                    || !Set.of("http", "https").contains(providerBaseUrl.getScheme().toLowerCase(Locale.ROOT))
                    || providerBaseUrl.getHost() == null || providerBaseUrl.getUserInfo() != null
                    || providerBaseUrl.getRawQuery() != null || providerBaseUrl.getRawFragment() != null) {
                throw new IllegalArgumentException("Booking reference provider base URL is invalid");
            }
            providerToken = secret(providerToken, 16, "Booking reference provider token");
            providerSourceName = text(providerSourceName, 100, "Booking reference provider source name");
            candidateSigningKey = secret(candidateSigningKey, 32, "Booking reference candidate signing key");
        } else {
            providerToken = optionalSecret(providerToken, 16, "Booking reference provider token");
            providerSourceName = optionalText(providerSourceName, 100, "Booking reference provider source name");
            candidateSigningKey = optionalSecret(candidateSigningKey, 32, "Booking reference candidate signing key");
        }
        if (!positiveAtMost(connectTimeout) || !positiveAtMost(responseTimeout)) {
            throw new IllegalArgumentException("Booking reference timeout is outside the safe range");
        }
        if (!positive(freshTtl) || !positive(fallbackTtl) || fallbackTtl.compareTo(freshTtl) < 0) {
            throw new IllegalArgumentException("Booking reference cache TTL is invalid");
        }
        if (maxResponseBytes < MIN_RESPONSE_BYTES || maxResponseBytes > MAX_RESPONSE_BYTES) {
            throw new IllegalArgumentException("Booking reference response limit is outside the safe range");
        }
        if (maxResults < 1 || maxResults > 20) {
            throw new IllegalArgumentException("Booking reference result limit is outside the safe range");
        }
    }

    @Override
    public String toString() {
        return "BookingReferenceProperties[providerBaseUrl=" + providerBaseUrl
                + ", providerToken=<redacted>, providerSourceName=" + providerSourceName
                + ", candidateSigningKey=<redacted>, connectTimeout=" + connectTimeout
                + ", responseTimeout=" + responseTimeout + ", freshTtl=" + freshTtl
                + ", fallbackTtl=" + fallbackTtl + ", maxResponseBytes=" + maxResponseBytes
                + ", maxResults=" + maxResults + "]";
    }

    private static boolean positive(Duration value) {
        return value != null && !value.isNegative() && !value.isZero();
    }

    private static boolean positiveAtMost(Duration value) {
        return positive(value) && value.compareTo(MAX_TIMEOUT) <= 0;
    }

    private static String secret(String value, int minimumBytes, String name) {
        String normalized = value == null ? null : value.strip();
        if (normalized == null || normalized.isEmpty() || "change-me".equalsIgnoreCase(normalized)
                || normalized.getBytes(StandardCharsets.UTF_8).length < minimumBytes || normalized.length() > 512) {
            throw new IllegalArgumentException(name + " is missing or unsafe");
        }
        return normalized;
    }

    private static String text(String value, int maximum, String name) {
        String normalized = value == null ? null : value.strip();
        if (normalized == null || normalized.isEmpty() || normalized.length() > maximum) {
            throw new IllegalArgumentException(name + " is missing or invalid");
        }
        return normalized;
    }

    private static String optionalSecret(String value, int minimumBytes, String name) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return secret(value, minimumBytes, name);
    }

    private static String optionalText(String value, int maximum, String name) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return text(value, maximum, name);
    }
}
