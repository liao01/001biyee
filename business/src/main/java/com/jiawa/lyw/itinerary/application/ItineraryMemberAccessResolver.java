package com.jiawa.lyw.itinerary.application;

/** 为行程核心解析已接受非负责人行程成员的最小权限。 */
public interface ItineraryMemberAccessResolver {
    enum Access {
        NONE,
        READER,
        EDITOR
    }

    Access findActiveAccess(long itineraryId, long memberId);
}
