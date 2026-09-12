package com.jiawa.lyw.bookingreference.domain;

/** 供应商或派生缓存不可用时的内部降级信号，不能直接暴露其原因。 */
public final class ProviderUnavailableException extends BookingReferenceException {
    public ProviderUnavailableException() {
        super(BookingReferenceError.PROVIDER_UNAVAILABLE, "预订参考服务暂不可用");
    }
}
