package com.jiawa.lyw.itinerarycollaboration.application;

import com.jiawa.lyw.itinerarycollaboration.domain.CollaborationModels.ChangeType;
import com.jiawa.lyw.itinerarycollaboration.domain.CollaborationModels.MemberRole;
import com.jiawa.lyw.itinerarycollaboration.domain.CollaborationModels.MemberState;
import com.jiawa.lyw.itinerarycollaboration.domain.CollaborationModels.NotificationType;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/** 行程协作关系及其审计、通知与幂等事实的唯一持久化端口。 */
public interface CollaborationRepository {
    void insertMember(NewMember member);

    Optional<MemberRecord> findMember(long itineraryId, long memberId);

    Optional<MemberRecord> findMemberById(long id);

    /** 在调用方事务内锁定唯一的非负责人协作关系。 */
    Optional<MemberRecord> lockMember(long itineraryId, long memberId);

    Optional<MemberRecord> lockMemberById(long id);

    List<MemberRecord> findMembers(long itineraryId);

    /** 只用于当前受邀会员读取其尚未回应的邀请；不授予行程读取权限。 */
    List<MemberRecord> findPendingInvitations(long memberId);

    int updateMember(
            long id,
            MemberRole role,
            MemberState state,
            Instant acceptedAt,
            Instant now
    );

    Optional<MemberRole> findActiveRole(long itineraryId, long memberId);

    Map<Long, MemberRole> findActiveMemberships(long memberId);

    void reserveCommand(NewCommand command);

    Optional<StoredCommand> findCommand(UUID commandId);

    int completeCommand(UUID commandId, Long resultMemberId, Long resultItineraryVersion);

    void appendChange(NewChange change);

    void insertNotification(NewNotification notification);

    List<NotificationRecord> findNotifications(
            long recipientMemberId,
            Instant cursorCreatedAt,
            Long cursorId,
            int limit
    );

    int markNotificationRead(long notificationId, long recipientMemberId, Instant now);

    record MemberRecord(
            long id,
            long itineraryId,
            long memberId,
            MemberRole role,
            MemberState state,
            long invitedByMemberId,
            Instant invitedAt,
            Instant acceptedAt,
            Instant updatedAt
    ) {
    }

    record NewMember(
            long id,
            long itineraryId,
            long memberId,
            MemberRole role,
            MemberState state,
            long invitedByMemberId,
            Instant invitedAt,
            Instant acceptedAt,
            Instant now
    ) {
    }

    record StoredCommand(
            UUID commandId,
            long actorMemberId,
            String operation,
            long itineraryId,
            String requestHash,
            Long resultMemberId,
            Long resultItineraryVersion
    ) {
    }

    record NewCommand(
            long id,
            UUID commandId,
            long actorMemberId,
            String operation,
            long itineraryId,
            String requestHash,
            Instant now
    ) {
    }

    record NewChange(
            long id,
            long itineraryId,
            long actorMemberId,
            long targetMemberId,
            ChangeType changeType,
            MemberRole previousRole,
            MemberRole nextRole,
            Instant occurredAt
    ) {
    }

    record NewNotification(
            long id,
            long recipientMemberId,
            long itineraryId,
            long changeId,
            NotificationType notificationType,
            Instant now
    ) {
    }

    record NotificationRecord(
            long id,
            long itineraryId,
            NotificationType notificationType,
            Instant createdAt,
            Instant readAt
    ) {
    }
}
