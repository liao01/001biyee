package com.jiawa.lyw.itinerarycollaboration.application;

import com.jiawa.lyw.itinerarycollaboration.domain.CollaborationModels.MemberRole;
import com.jiawa.lyw.itinerarycollaboration.domain.CollaborationModels.MemberState;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public interface ItineraryCollaborationApplicationService {
    InvitationView invite(long actorMemberId, long itineraryId, InviteCommand command);

    InvitationView accept(long actorMemberId, long invitationId, MutationCommand command);

    InvitationView decline(long actorMemberId, long invitationId, MutationCommand command);

    InvitationView changeRole(long actorMemberId, long itineraryId, long memberId, ChangeRoleCommand command);

    InvitationView remove(long actorMemberId, long itineraryId, long memberId, MutationCommand command);

    TransferView transferOwnership(long actorMemberId, long itineraryId, TransferCommand command);

    List<InvitationView> listPendingInvitations(long actorMemberId);

    List<MemberView> listMembers(long actorMemberId, long itineraryId);

    NotificationPage listNotifications(long actorMemberId, String cursor, int limit);

    void markNotificationRead(long actorMemberId, long notificationId);

    record InviteCommand(UUID commandId, String inviteeEmail, MemberRole role) {
    }

    record MutationCommand(UUID commandId) {
    }

    record ChangeRoleCommand(UUID commandId, MemberRole role) {
    }

    record TransferCommand(UUID commandId, long expectedVersion, long memberId) {
    }

    record InvitationView(
            long invitationId,
            long itineraryId,
            long memberId,
            MemberRole role,
            MemberState state,
            Instant invitedAt,
            Instant acceptedAt
    ) {
    }

    record TransferView(long itineraryId, long ownerMemberId, long version) {
    }

    record MemberView(
            long memberId,
            String displayName,
            MemberRole role,
            MemberState state,
            boolean owner,
            Instant acceptedAt
    ) {
    }

    record NotificationView(
            long id,
            long itineraryId,
            com.jiawa.lyw.itinerarycollaboration.domain.CollaborationModels.NotificationType notificationType,
            Instant createdAt,
            Instant readAt
    ) {
    }

    record NotificationPage(List<NotificationView> items, String nextCursor) {
    }
}
