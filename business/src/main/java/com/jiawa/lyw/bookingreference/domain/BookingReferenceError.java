package com.jiawa.lyw.bookingreference.domain;

/** 预订参考模块对外稳定的错误类别，不包含供应商响应或私有行程内容。 */
public enum BookingReferenceError {
    INVALID_SEARCH_QUERY,
    INVALID_REFERENCE,
    INVALID_CANDIDATE_TOKEN,
    REFERENCE_DAY_NOT_FOUND,
    PROVIDER_UNAVAILABLE,
    IDEMPOTENCY_CONFLICT
}
