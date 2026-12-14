package com.jiawa.lyw.itinerarycollaboration.infrastructure;

import java.time.Instant;

public final class CollaborationRows {
    private CollaborationRows() {
    }

    public record MemberRow(
            long id,
            long itineraryId,
            long memberId,
            String role,
            String state,
            long invitedByMemberId,
            Instant invitedAt,
            Instant acceptedAt,
            Instant updatedAt
    ) {
    }

    public record CommandRow(
            String commandId,
            long actorMemberId,
            String operation,
            long itineraryId,
            String requestHash,
            Long resultMemberId,
            Long resultItineraryVersion
    ) {
    }

    public record NotificationRow(
            long id,
            long itineraryId,
            String notificationType,
            Instant createdAt,
            Instant readAt
    ) {
    }
}
