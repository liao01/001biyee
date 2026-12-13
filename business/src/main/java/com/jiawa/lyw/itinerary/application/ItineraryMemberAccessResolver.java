package com.jiawa.lyw.itinerary.application;

import java.util.Map;

/** 为行程核心解析已接受非负责人行程成员的最小权限。 */
public interface ItineraryMemberAccessResolver {
    enum Access {
        NONE,
        READER,
        EDITOR
    }

    Access findActiveAccess(long itineraryId, long memberId);

    /** 当前会员作为已接受成员可访问的行程及其权限；未装配协作模块时没有共享行程。 */
    default Map<Long, Access> findActiveItineraries(long memberId) {
        return Map.of();
    }
}
