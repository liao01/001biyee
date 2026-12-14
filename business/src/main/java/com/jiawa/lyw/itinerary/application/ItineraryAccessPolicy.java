package com.jiawa.lyw.itinerary.application;

import java.util.Map;

public interface ItineraryAccessPolicy {
    void assertCanRead(long actorMemberId, long itineraryId, long ownerMemberId);

    void assertCanEdit(long actorMemberId, long itineraryId, long ownerMemberId);

    /** 以已接受成员身份共享给当前会员的行程；只有负责人权限的策略没有共享行程。 */
    default Map<Long, ItineraryMemberAccessResolver.Access> sharedItineraries(long memberId) {
        return Map.of();
    }
}
