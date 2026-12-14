package com.jiawa.lyw.itinerary.application;

import com.jiawa.lyw.itinerary.domain.ItineraryError;
import com.jiawa.lyw.itinerary.domain.ItineraryException;

import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

/** 负责人保留全部权限；已接受成员仅获得其角色对应的最小访问权。 */
public final class CollaborativeItineraryAccessPolicy implements ItineraryAccessPolicy {
    private final ItineraryMemberAccessResolver members;

    public CollaborativeItineraryAccessPolicy(ItineraryMemberAccessResolver members) {
        this.members = Objects.requireNonNull(members, "members");
    }

    @Override
    public void assertCanRead(long actorMemberId, long itineraryId, long ownerMemberId) {
        if (isOwner(actorMemberId, ownerMemberId)) {
            return;
        }
        ItineraryMemberAccessResolver.Access access = accessFor(actorMemberId, itineraryId);
        if (access == ItineraryMemberAccessResolver.Access.READER
                || access == ItineraryMemberAccessResolver.Access.EDITOR) {
            return;
        }
        throw notFound();
    }

    @Override
    public void assertCanEdit(long actorMemberId, long itineraryId, long ownerMemberId) {
        if (isOwner(actorMemberId, ownerMemberId)) {
            return;
        }
        if (accessFor(actorMemberId, itineraryId) == ItineraryMemberAccessResolver.Access.EDITOR) {
            return;
        }
        throw notFound();
    }

    @Override
    public Map<Long, ItineraryMemberAccessResolver.Access> sharedItineraries(long memberId) {
        return members.findActiveItineraries(memberId).entrySet().stream()
                .filter(entry -> entry.getValue() == ItineraryMemberAccessResolver.Access.READER
                        || entry.getValue() == ItineraryMemberAccessResolver.Access.EDITOR)
                .collect(Collectors.toUnmodifiableMap(Map.Entry::getKey, Map.Entry::getValue));
    }

    private ItineraryMemberAccessResolver.Access accessFor(long actorMemberId, long itineraryId) {
        if (actorMemberId <= 0 || itineraryId <= 0) {
            return ItineraryMemberAccessResolver.Access.NONE;
        }
        return Objects.requireNonNullElse(
                members.findActiveAccess(itineraryId, actorMemberId),
                ItineraryMemberAccessResolver.Access.NONE
        );
    }

    private static boolean isOwner(long actorMemberId, long ownerMemberId) {
        return actorMemberId > 0 && ownerMemberId > 0 && actorMemberId == ownerMemberId;
    }

    private static ItineraryException notFound() {
        return new ItineraryException(ItineraryError.ITINERARY_NOT_FOUND, "行程不存在");
    }
}
