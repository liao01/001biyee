package com.jiawa.lyw.itinerary.application;

public interface ItineraryAccessPolicy {
    void assertCanRead(long actorMemberId, long itineraryId, long ownerMemberId);

    void assertCanEdit(long actorMemberId, long itineraryId, long ownerMemberId);
}
