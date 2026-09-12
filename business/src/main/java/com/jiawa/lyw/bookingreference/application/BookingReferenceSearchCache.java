package com.jiawa.lyw.bookingreference.application;

import com.jiawa.lyw.bookingreference.domain.BookingReferenceModels.CachedSearch;
import com.jiawa.lyw.bookingreference.domain.BookingReferenceModels.SearchCacheKey;

import java.time.Duration;
import java.util.Optional;

/** 只保存可再生标准化检索结果的缓存端口。 */
public interface BookingReferenceSearchCache {
    Optional<CachedSearch> find(SearchCacheKey key);

    void put(SearchCacheKey key, CachedSearch search, Duration ttl);
}
