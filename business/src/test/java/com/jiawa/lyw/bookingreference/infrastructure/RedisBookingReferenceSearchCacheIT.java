package com.jiawa.lyw.bookingreference.infrastructure;

import com.jiawa.lyw.bookingreference.domain.BookingReferenceModels;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.data.redis.connection.RedisPassword;
import org.springframework.data.redis.connection.RedisStandaloneConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;

import java.math.BigDecimal;
import java.net.URI;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class RedisBookingReferenceSearchCacheIT {
    private static final String PASSWORD = "change-me";

    @Test
    void redisReadFailureBehavesAsCacheMiss() {
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        when(redis.opsForValue()).thenThrow(new IllegalStateException("test redis failure"));

        RedisBookingReferenceSearchCache cache = new RedisBookingReferenceSearchCache(redis);

        assertTrue(cache.find(key("a")).isEmpty());
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "LYW_INTEGRATION_CONTAINERS", matches = "true",
            disabledReason = "Requires explicit --containers mode")
    void storesOnlyTheNormalizedSearchSnapshotWithBoundedTtl() throws Exception {
        String batch = UUID.randomUUID().toString().replace("-", "");
        try (var container = redis(batch)) {
            container.start();
            LettuceConnectionFactory factory = connectionFactory(container);
            try {
                StringRedisTemplate redis = new StringRedisTemplate(factory);
                redis.afterPropertiesSet();
                RedisBookingReferenceSearchCache cache = new RedisBookingReferenceSearchCache(redis);
                BookingReferenceModels.CachedSearch expected = new BookingReferenceModels.CachedSearch(
                        List.of(candidate()), Instant.parse("2026-09-12T00:05:00Z"),
                        Instant.parse("2026-09-12T00:30:00Z")
                );

                cache.put(key("b"), expected, Duration.ofMinutes(30));

                assertEquals(expected, cache.find(key("b")).orElseThrow());
                assertTrue(redis.getExpire(rawKey("b"), java.util.concurrent.TimeUnit.MILLISECONDS)
                        <= Duration.ofMinutes(30).toMillis());
            } finally {
                factory.destroy();
            }
        }
    }

    private BookingReferenceModels.SearchCacheKey key(String character) {
        return new BookingReferenceModels.SearchCacheKey(character.repeat(64));
    }

    private String rawKey(String character) {
        return "booking-reference:search:v1:" + character.repeat(64);
    }

    private BookingReferenceModels.CandidateDraft candidate() {
        return new BookingReferenceModels.CandidateDraft(
                BookingReferenceModels.ReferenceType.TRAIN, "杭州东—上海虹桥", null, "杭州东站",
                Instant.parse("2026-09-20T01:00:00Z"), Instant.parse("2026-09-20T02:30:00Z"),
                BookingReferenceModels.SourceKind.EXTERNAL, "测试供应商", Instant.parse("2026-09-11T00:00:00Z"),
                new BigDecimal("65.00"), "CNY", URI.create("https://provider.example.test/train/1")
        );
    }

    private GenericContainer<?> redis(String batch) {
        return new GenericContainer<>("redis:7.4.5-alpine").withExposedPorts(6379).withReuse(false)
                .withLabel("lyw.purpose", "booking-reference-redis-test")
                .withLabel("lyw.test-batch", batch)
                .withCommand("redis-server", "--save", "", "--appendonly", "no", "--requirepass", PASSWORD)
                .withTmpFs(Map.of("/data", "rw,size=32m"))
                .waitingFor(Wait.forListeningPort().withStartupTimeout(Duration.ofSeconds(60)));
    }

    private LettuceConnectionFactory connectionFactory(GenericContainer<?> container) {
        RedisStandaloneConfiguration configuration = new RedisStandaloneConfiguration(
                container.getHost(), container.getMappedPort(6379)
        );
        configuration.setPassword(RedisPassword.of(PASSWORD));
        LettuceConnectionFactory factory = new LettuceConnectionFactory(configuration);
        factory.afterPropertiesSet();
        return factory;
    }
}
