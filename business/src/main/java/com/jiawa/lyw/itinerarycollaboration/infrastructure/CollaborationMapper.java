package com.jiawa.lyw.itinerarycollaboration.infrastructure;

import com.jiawa.lyw.itinerarycollaboration.application.CollaborationRepository;
import com.jiawa.lyw.itinerarycollaboration.domain.CollaborationModels.MemberRole;
import com.jiawa.lyw.itinerarycollaboration.domain.CollaborationModels.MemberState;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.Instant;
import java.util.List;

@Mapper
public interface CollaborationMapper {
    void insertMember(CollaborationRepository.NewMember member);

    CollaborationRows.MemberRow findMember(
            @Param("itineraryId") long itineraryId,
            @Param("memberId") long memberId
    );

    CollaborationRows.MemberRow findMemberById(@Param("id") long id);

    CollaborationRows.MemberRow lockMember(
            @Param("itineraryId") long itineraryId,
            @Param("memberId") long memberId
    );

    CollaborationRows.MemberRow lockMemberById(@Param("id") long id);

    List<CollaborationRows.MemberRow> findMembers(@Param("itineraryId") long itineraryId);

    List<CollaborationRows.MemberRow> findPendingInvitations(@Param("memberId") long memberId);

    int updateMember(
            @Param("id") long id,
            @Param("role") MemberRole role,
            @Param("state") MemberState state,
            @Param("acceptedAt") Instant acceptedAt,
            @Param("now") Instant now
    );

    String findActiveRole(
            @Param("itineraryId") long itineraryId,
            @Param("memberId") long memberId
    );

    List<ActiveMembershipRow> findActiveMemberships(@Param("memberId") long memberId);

    record ActiveMembershipRow(long itineraryId, String role) {
    }

    void insertCommand(
            @Param("id") long id,
            @Param("commandId") String commandId,
            @Param("actorMemberId") long actorMemberId,
            @Param("operation") String operation,
            @Param("itineraryId") long itineraryId,
            @Param("requestHash") String requestHash,
            @Param("now") Instant now
    );

    CollaborationRows.CommandRow findCommand(@Param("commandId") String commandId);

    int completeCommand(
            @Param("commandId") String commandId,
            @Param("resultMemberId") Long resultMemberId,
            @Param("resultItineraryVersion") Long resultItineraryVersion
    );

    void insertChange(CollaborationRepository.NewChange change);

    void insertNotification(CollaborationRepository.NewNotification notification);

    List<CollaborationRows.NotificationRow> findNotifications(
            @Param("recipientMemberId") long recipientMemberId,
            @Param("cursorCreatedAt") Instant cursorCreatedAt,
            @Param("cursorId") Long cursorId,
            @Param("limit") int limit
    );

    int markNotificationRead(
            @Param("notificationId") long notificationId,
            @Param("recipientMemberId") long recipientMemberId,
            @Param("now") Instant now
    );
}
