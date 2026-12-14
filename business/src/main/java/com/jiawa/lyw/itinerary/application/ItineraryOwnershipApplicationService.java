package com.jiawa.lyw.itinerary.application;

/** 为协作管理提供负责人校验与受版本保护的唯一负责人转让。 */
public interface ItineraryOwnershipApplicationService {
    record Ownership(long itineraryId, long ownerMemberId, long version, String title) {
    }

    Ownership requireOwnership(long actorMemberId, long itineraryId);

    Ownership requireReadable(long actorMemberId, long itineraryId);

    Ownership transfer(long actorMemberId, long itineraryId, long expectedVersion, long newOwnerMemberId);
}
