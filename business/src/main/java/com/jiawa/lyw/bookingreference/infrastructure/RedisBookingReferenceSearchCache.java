package com.jiawa.lyw.bookingreference.infrastructure;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.jiawa.lyw.bookingreference.application.BookingReferenceSearchCache;
import com.jiawa.lyw.bookingreference.domain.BookingReferenceModels.CachedSearch;
import com.jiawa.lyw.bookingreference.domain.BookingReferenceModels.SearchCacheKey;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.time.Duration;
import java.util.Objects;
import java.util.Optional;
import java.util.regex.Pattern;

/** Redis 搜索缓存是可丢失派生数据；Redis 或缓存值异常均按未命中处理。 */
public final class RedisBookingReferenceSearchCache implements BookingReferenceSearchCache {
    private static final Logger LOG = LoggerFactory.getLogger(RedisBookingReferenceSearchCache.class);
    private static final Pattern KEY = Pattern.compile("booking-reference:search:v1:[0-9a-f]{64}");

    private final StringRedisTemplate redis;
    private final ObjectMapper json;

    public RedisBookingReferenceSearchCache(StringRedisTemplate redis) {
        this(redis, new ObjectMapper().findAndRegisterModules());
    }

    RedisBookingReferenceSearchCache(StringRedisTemplate redis, ObjectMapper json) {
        this.redis = Objects.requireNonNull(redis, "redis");
        this.json = Objects.requireNonNull(json, "json").copy().findAndRegisterModules();
    }

    @Override
    public Optional<CachedSearch> find(SearchCacheKey key) {
        String redisKey = redisKey(key);
        if (redisKey == null) {
            return Optional.empty();
        }
        try {
            String value = redis.opsForValue().get(redisKey);
            if (value == null) {
                return Optional.empty();
            }
            return Optional.of(json.readValue(value, CachedSearch.class));
        } catch (JsonProcessingException | RuntimeException exception) {
            deleteMalformedValue(redisKey);
            LOG.warn("booking-reference search cache read failed [BOOKING_REFERENCE_CACHE_READ_FAILURE]");
            return Optional.empty();
        }
    }

    @Override
    public void put(SearchCacheKey key, CachedSearch search, Duration ttl) {
        String redisKey = redisKey(key);
        if (redisKey == null || search == null || ttl == null || ttl.isNegative() || ttl.isZero()) {
            return;
        }
        try {
            redis.opsForValue().set(redisKey, json.writeValueAsString(search), ttl);
        } catch (JsonProcessingException | RuntimeException exception) {
            LOG.warn("booking-reference search cache write failed [BOOKING_REFERENCE_CACHE_WRITE_FAILURE]");
        }
    }

    private void deleteMalformedValue(String redisKey) {
        try {
            redis.delete(redisKey);
        } catch (RuntimeException exception) {
            LOG.warn("booking-reference search cache cleanup failed [BOOKING_REFERENCE_CACHE_DELETE_FAILURE]");
        }
    }

    private static String redisKey(SearchCacheKey key) {
        if (key == null || key.value() == null) {
            return null;
        }
        String value = "booking-reference:search:v1:" + key.value();
        return KEY.matcher(value).matches() ? value : null;
    }
}
