package com.jiawa.lyw.itinerarycollaboration.infrastructure;

import com.jiawa.lyw.itinerarycollaboration.application.CollaborationRepository;
import com.jiawa.lyw.itinerarycollaboration.domain.CollaborationModels.MemberRole;
import com.jiawa.lyw.itinerarycollaboration.domain.CollaborationModels.MemberState;
import com.jiawa.lyw.itinerarycollaboration.domain.CollaborationModels.NotificationType;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public final class MyBatisCollaborationRepository implements CollaborationRepository {
    private final CollaborationMapper mapper;

    public MyBatisCollaborationRepository(CollaborationMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public void insertMember(NewMember member) {
        mapper.insertMember(member);
    }

    @Override
    public Optional<MemberRecord> findMember(long itineraryId, long memberId) {
        return Optional.ofNullable(mapper.findMember(itineraryId, memberId)).map(this::toMemberRecord);
    }

    @Override
    public Optional<MemberRecord> findMemberById(long id) {
        return Optional.ofNullable(mapper.findMemberById(id)).map(this::toMemberRecord);
    }

    @Override
    public Optional<MemberRecord> lockMember(long itineraryId, long memberId) {
        return Optional.ofNullable(mapper.lockMember(itineraryId, memberId)).map(this::toMemberRecord);
    }

    @Override
    public Optional<MemberRecord> lockMemberById(long id) {
        return Optional.ofNullable(mapper.lockMemberById(id)).map(this::toMemberRecord);
    }

    @Override
    public List<MemberRecord> findMembers(long itineraryId) {
        return mapper.findMembers(itineraryId).stream().map(this::toMemberRecord).toList();
    }

    @Override
    public List<MemberRecord> findPendingInvitations(long memberId) {
        return mapper.findPendingInvitations(memberId).stream().map(this::toMemberRecord).toList();
    }

    @Override
    public int updateMember(long id, MemberRole role, MemberState state, Instant acceptedAt, Instant now) {
        return mapper.updateMember(id, role, state, acceptedAt, now);
    }

    @Override
    public Optional<MemberRole> findActiveRole(long itineraryId, long memberId) {
        return Optional.ofNullable(mapper.findActiveRole(itineraryId, memberId)).map(MemberRole::valueOf);
    }

    @Override
    public java.util.Map<Long, MemberRole> findActiveMemberships(long memberId) {
        return mapper.findActiveMemberships(memberId).stream().collect(java.util.stream.Collectors.toUnmodifiableMap(
                CollaborationMapper.ActiveMembershipRow::itineraryId, row -> MemberRole.valueOf(row.role())));
    }

    @Override
    public void reserveCommand(NewCommand command) {
        mapper.insertCommand(
                command.id(), command.commandId().toString(), command.actorMemberId(),
                command.operation(), command.itineraryId(), command.requestHash(), command.now()
        );
    }

    @Override
    public Optional<StoredCommand> findCommand(UUID commandId) {
        return Optional.ofNullable(mapper.findCommand(commandId.toString())).map(command -> new StoredCommand(
                UUID.fromString(command.commandId()), command.actorMemberId(), command.operation(),
                command.itineraryId(), command.requestHash(), command.resultMemberId(),
                command.resultItineraryVersion()
        ));
    }

    @Override
    public int completeCommand(UUID commandId, Long resultMemberId, Long resultItineraryVersion) {
        return mapper.completeCommand(commandId.toString(), resultMemberId, resultItineraryVersion);
    }

    @Override
    public void appendChange(NewChange change) {
        mapper.insertChange(change);
    }

    @Override
    public void insertNotification(NewNotification notification) {
        mapper.insertNotification(notification);
    }

    @Override
    public List<NotificationRecord> findNotifications(
            long recipientMemberId,
            Instant cursorCreatedAt,
            Long cursorId,
            int limit
    ) {
        return mapper.findNotifications(recipientMemberId, cursorCreatedAt, cursorId, limit).stream()
                .map(notification -> new NotificationRecord(
                        notification.id(), notification.itineraryId(),
                        NotificationType.valueOf(notification.notificationType()), notification.createdAt(),
                        notification.readAt()
                ))
                .toList();
    }

    @Override
    public int markNotificationRead(long notificationId, long recipientMemberId, Instant now) {
        return mapper.markNotificationRead(notificationId, recipientMemberId, now);
    }

    private MemberRecord toMemberRecord(CollaborationRows.MemberRow row) {
        return new MemberRecord(
                row.id(), row.itineraryId(), row.memberId(), MemberRole.valueOf(row.role()),
                MemberState.valueOf(row.state()), row.invitedByMemberId(), row.invitedAt(),
                row.acceptedAt(), row.updatedAt()
        );
    }
}
