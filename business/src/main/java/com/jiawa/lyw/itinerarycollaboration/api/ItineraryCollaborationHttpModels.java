package com.jiawa.lyw.itinerarycollaboration.api;

import com.jiawa.lyw.itinerarycollaboration.application.ItineraryCollaborationApplicationService;
import com.jiawa.lyw.itinerarycollaboration.domain.CollaborationModels.MemberRole;
import com.jiawa.lyw.itinerarycollaboration.domain.CollaborationModels.MemberState;
import com.jiawa.lyw.itinerarycollaboration.domain.CollaborationModels.NotificationType;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public final class ItineraryCollaborationHttpModels {
    private ItineraryCollaborationHttpModels() {
    }

    public record InviteRequest(
            @NotNull UUID commandId,
            @Email @NotNull String inviteeEmail,
            @NotNull MemberRole role
    ) {
        ItineraryCollaborationApplicationService.InviteCommand command() {
            return new ItineraryCollaborationApplicationService.InviteCommand(commandId, inviteeEmail, role);
        }
    }

    public record MutationRequest(@NotNull UUID commandId) {
        ItineraryCollaborationApplicationService.MutationCommand command() {
            return new ItineraryCollaborationApplicationService.MutationCommand(commandId);
        }
    }

    public record ChangeRoleRequest(@NotNull UUID commandId, @NotNull MemberRole role) {
        ItineraryCollaborationApplicationService.ChangeRoleCommand command() {
            return new ItineraryCollaborationApplicationService.ChangeRoleCommand(commandId, role);
        }
    }

    public record TransferRequest(@NotNull UUID commandId, @Positive long expectedVersion, @Positive long memberId) {
        ItineraryCollaborationApplicationService.TransferCommand command() {
            return new ItineraryCollaborationApplicationService.TransferCommand(commandId, expectedVersion, memberId);
        }
    }

    public record InvitationResponse(
            String invitationId,
            String itineraryId,
            String memberId,
            MemberRole role,
            MemberState state,
            Instant invitedAt,
            Instant acceptedAt
    ) {
        static InvitationResponse from(ItineraryCollaborationApplicationService.InvitationView invitation) {
            return new InvitationResponse(
                    Long.toString(invitation.invitationId()), Long.toString(invitation.itineraryId()),
                    Long.toString(invitation.memberId()), invitation.role(), invitation.state(),
                    invitation.invitedAt(), invitation.acceptedAt()
            );
        }
    }

    public record MemberResponse(
            String memberId,
            String displayName,
            MemberRole role,
            MemberState state,
            boolean owner,
            Instant acceptedAt
    ) {
        static MemberResponse from(ItineraryCollaborationApplicationService.MemberView member) {
            return new MemberResponse(
                    Long.toString(member.memberId()), member.displayName(), member.role(), member.state(),
                    member.owner(), member.acceptedAt()
            );
        }
    }

    public record TransferResponse(String itineraryId, String ownerMemberId, long version) {
        static TransferResponse from(ItineraryCollaborationApplicationService.TransferView transfer) {
            return new TransferResponse(
                    Long.toString(transfer.itineraryId()), Long.toString(transfer.ownerMemberId()), transfer.version()
            );
        }
    }

    public record NotificationResponse(
            String id,
            String itineraryId,
            NotificationType notificationType,
            Instant createdAt,
            Instant readAt
    ) {
        static NotificationResponse from(ItineraryCollaborationApplicationService.NotificationView notification) {
            return new NotificationResponse(
                    Long.toString(notification.id()), Long.toString(notification.itineraryId()),
                    notification.notificationType(), notification.createdAt(), notification.readAt()
            );
        }
    }

    public record NotificationPageResponse(List<NotificationResponse> items, String nextCursor) {
        static NotificationPageResponse from(ItineraryCollaborationApplicationService.NotificationPage page) {
            return new NotificationPageResponse(
                    page.items().stream().map(NotificationResponse::from).toList(), page.nextCursor()
            );
        }
    }

    public record ErrorContent(String errorCode) {
    }
}
