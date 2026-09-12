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
    private static final int MIN_RESPONSE_BYTES = 1_024;
    private static final int MAX_RESPONSE_BYTES = 512 * 1_024;

    public BookingReferenceProperties {
        if (providerBaseUrl == null || providerBaseUrl.getScheme() == null
                || !Set.of("http", "https").contains(providerBaseUrl.getScheme().toLowerCase(Locale.ROOT))
                || providerBaseUrl.getHost() == null || providerBaseUrl.getUserInfo() != null
                || providerBaseUrl.getRawQuery() != null || providerBaseUrl.getRawFragment() != null) {
            throw new IllegalArgumentException("Booking reference provider base URL is invalid");
        }
        providerToken = secret(providerToken, 16, "Booking reference provider token");
        providerSourceName = text(providerSourceName, 100, "Booking reference provider source name");
        candidateSigningKey = secret(candidateSigningKey, 32, "Booking reference candidate signing key");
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
}
