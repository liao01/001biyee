package com.jiawa.lyw.location.application;

import java.util.Optional;

/** 地点模块对外的地理编码接口；供应商适配器留在地点基础设施包内。 */
public interface AddressGeocoding {
    record GeocodedAddress(double longitude, double latitude, String formattedAddress,
                           String province, String city, String district) { }

    /** 地址为空、未配置供应商或供应商不可用时返回空。 */
    Optional<GeocodedAddress> geocode(String address);
}
