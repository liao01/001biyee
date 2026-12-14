package com.jiawa.lyw.itinerarycollaboration.application;

import com.jiawa.lyw.identity.application.MemberDirectoryApplicationService;
import com.jiawa.lyw.itinerary.application.ItineraryOwnershipApplicationService;
import com.jiawa.lyw.itinerarycollaboration.domain.CollaborationError;
import com.jiawa.lyw.itinerarycollaboration.domain.CollaborationException;
import com.jiawa.lyw.itinerarycollaboration.domain.CollaborationModels.ChangeType;
import com.jiawa.lyw.itinerarycollaboration.domain.CollaborationModels.MemberRole;
import com.jiawa.lyw.itinerarycollaboration.domain.CollaborationModels.MemberState;
import com.jiawa.lyw.itinerarycollaboration.domain.CollaborationModels.NotificationType;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.Locale;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.LongSupplier;

/** 行程协作的事务边界；负责人与行程版本始终通过行程模块正式端口获取。 */
@Transactional(isolation = Isolation.READ_COMMITTED)
public class DefaultItineraryCollaborationApplicationService implements ItineraryCollaborationApplicationService {
    private static final String INVITE = "INVITE";
    private static final String ACCEPT = "ACCEPT";
    private static final String DECLINE = "DECLINE";
    private static final String CHANGE_ROLE = "CHANGE_ROLE";
    private static final String REMOVE = "REMOVE";
    private static final String TRANSFER_OWNERSHIP = "TRANSFER_OWNERSHIP";

    private final CollaborationRepository repository;
    private final MemberDirectoryApplicationService directory;
    private final ItineraryOwnershipApplicationService ownership;
    private final LongSupplier ids;
    private final CollaborationCommandHasher hasher;
    private final Clock clock;

    public DefaultItineraryCollaborationApplicationService(
            CollaborationRepository repository,
            MemberDirectoryApplicationService directory,
            ItineraryOwnershipApplicationService ownership,
            LongSupplier ids,
            CollaborationCommandHasher hasher,
            Clock clock
    ) {
        this.repository = repository;
        this.directory = directory;
        this.ownership = ownership;
        this.ids = ids;
        this.hasher = hasher;
        this.clock = clock;
    }

    @Override
    public InvitationView invite(long actorMemberId, long itineraryId, InviteCommand command) {
        requireRole(command == null ? null : command.role());
        requireOwner(actorMemberId, itineraryId);
        String email = normalizeEmail(command.inviteeEmail());
        MemberDirectoryApplicationService.MemberEntry invitee = directory.findVerifiedByEmail(email)
                .orElseThrow(() -> rejected(CollaborationError.INVITEE_NOT_ELIGIBLE, "受邀会员不可用"));
        if (invitee.memberId() == actorMemberId) {
            throw rejected(CollaborationError.INVITEE_NOT_ELIGIBLE, "负责人不能邀请自己");
        }
        String hash = hasher.hash(INVITE, actorMemberId, itineraryId, email + "\u001f" + command.role().name());
        CollaborationRepository.StoredCommand replay = reserveOrReplay(
                command.commandId(), actorMemberId, INVITE, itineraryId, hash
        );
        if (replay != null) {
            return replayInvitation(replay);
        }

        Instant now = clock.instant();
        CollaborationRepository.MemberRecord relationship = repository.lockMember(itineraryId, invitee.memberId())
                .orElse(null);
        if (relationship != null && relationship.state().active()) {
            throw rejected(CollaborationError.MEMBER_ALREADY_ACTIVE, "会员已是行程成员");
        }
        long relationshipId;
        if (relationship == null) {
            relationshipId = nextId();
            repository.insertMember(new CollaborationRepository.NewMember(
                    relationshipId, itineraryId, invitee.memberId(), command.role(), MemberState.INVITED,
                    actorMemberId, now, null, now
            ));
        } else {
            relationshipId = relationship.id();
            repository.updateMember(relationshipId, command.role(), MemberState.INVITED, null, now);
        }
        long changeId = appendChange(
                itineraryId, actorMemberId, invitee.memberId(), ChangeType.INVITED,
                relationship == null ? null : relationship.role(), command.role(), now
        );
        notify(changeId, invitee.memberId(), itineraryId, NotificationType.INVITATION_RECEIVED, now);
        repository.completeCommand(command.commandId(), relationshipId, null);
        return new InvitationView(relationshipId, itineraryId, invitee.memberId(), command.role(),
                MemberState.INVITED, now, null);
    }

    @Override
    public InvitationView accept(long actorMemberId, long invitationId, MutationCommand command) {
        CollaborationRepository.MemberRecord invitation = requireInvitation(invitationId);
        requireInvitee(actorMemberId, invitation);
        String hash = hasher.hash(ACCEPT, actorMemberId, invitation.itineraryId(), Long.toString(invitationId));
        CollaborationRepository.StoredCommand replay = reserveOrReplay(
                commandId(command), actorMemberId, ACCEPT, invitation.itineraryId(), hash
        );
        if (replay != null) {
            return replayInvitation(replay);
        }
        CollaborationRepository.MemberRecord locked = requireInvitationLock(invitationId);
        requireInvitee(actorMemberId, locked);
        MemberState state = locked.state().accept();
        Instant now = clock.instant();
        repository.updateMember(locked.id(), locked.role(), state, now, now);
        long changeId = appendChange(locked.itineraryId(), actorMemberId, actorMemberId,
                ChangeType.ACCEPTED, locked.role(), locked.role(), now);
        notify(changeId, locked.invitedByMemberId(), locked.itineraryId(), NotificationType.INVITATION_ACCEPTED, now);
        repository.completeCommand(command.commandId(), locked.id(), null);
        return view(locked, state, now);
    }

    @Override
    public InvitationView decline(long actorMemberId, long invitationId, MutationCommand command) {
        CollaborationRepository.MemberRecord invitation = requireInvitation(invitationId);
        requireInvitee(actorMemberId, invitation);
        String hash = hasher.hash(DECLINE, actorMemberId, invitation.itineraryId(), Long.toString(invitationId));
        CollaborationRepository.StoredCommand replay = reserveOrReplay(
                commandId(command), actorMemberId, DECLINE, invitation.itineraryId(), hash
        );
        if (replay != null) {
            return replayInvitation(replay);
        }
        CollaborationRepository.MemberRecord locked = requireInvitationLock(invitationId);
        requireInvitee(actorMemberId, locked);
        MemberState state = locked.state().decline();
        Instant now = clock.instant();
        repository.updateMember(locked.id(), locked.role(), state, null, now);
        long changeId = appendChange(locked.itineraryId(), actorMemberId, actorMemberId,
                ChangeType.DECLINED, locked.role(), null, now);
        notify(changeId, locked.invitedByMemberId(), locked.itineraryId(), NotificationType.INVITATION_DECLINED, now);
        repository.completeCommand(command.commandId(), locked.id(), null);
        return view(locked, state, null);
    }

    @Override
    public InvitationView changeRole(
            long actorMemberId,
            long itineraryId,
            long memberId,
            ChangeRoleCommand command
    ) {
        requireRole(command == null ? null : command.role());
        requireOwner(actorMemberId, itineraryId);
        String hash = hasher.hash(CHANGE_ROLE, actorMemberId, itineraryId,
                memberId + "\u001f" + command.role().name());
        CollaborationRepository.StoredCommand replay = reserveOrReplay(
                command.commandId(), actorMemberId, CHANGE_ROLE, itineraryId, hash
        );
        if (replay != null) {
            return replayInvitation(replay);
        }
        CollaborationRepository.MemberRecord member = repository.lockMember(itineraryId, memberId)
                .orElseThrow(() -> rejected(CollaborationError.MEMBER_NOT_ACTIVE, "行程成员不存在"));
        requireActive(member, CollaborationError.MEMBER_NOT_ACTIVE);
        Instant now = clock.instant();
        repository.updateMember(member.id(), command.role(), MemberState.ACTIVE, member.acceptedAt(), now);
        long changeId = appendChange(itineraryId, actorMemberId, memberId, ChangeType.ROLE_CHANGED,
                member.role(), command.role(), now);
        notify(changeId, memberId, itineraryId, NotificationType.ROLE_CHANGED, now);
        repository.completeCommand(command.commandId(), member.id(), null);
        return new InvitationView(member.id(), itineraryId, memberId, command.role(), MemberState.ACTIVE,
                member.invitedAt(), member.acceptedAt());
    }

    @Override
    public InvitationView remove(
            long actorMemberId,
            long itineraryId,
            long memberId,
            MutationCommand command
    ) {
        requireOwner(actorMemberId, itineraryId);
        String hash = hasher.hash(REMOVE, actorMemberId, itineraryId, Long.toString(memberId));
        CollaborationRepository.StoredCommand replay = reserveOrReplay(
                commandId(command), actorMemberId, REMOVE, itineraryId, hash
        );
        if (replay != null) {
            return replayInvitation(replay);
        }
        CollaborationRepository.MemberRecord member = repository.lockMember(itineraryId, memberId)
                .orElseThrow(() -> rejected(CollaborationError.MEMBER_NOT_ACTIVE, "行程成员不存在"));
        requireActive(member, CollaborationError.MEMBER_NOT_ACTIVE);
        MemberState state = member.state().remove();
        Instant now = clock.instant();
        repository.updateMember(member.id(), member.role(), state, member.acceptedAt(), now);
        long changeId = appendChange(itineraryId, actorMemberId, memberId, ChangeType.REMOVED,
                member.role(), null, now);
        notify(changeId, memberId, itineraryId, NotificationType.MEMBER_REMOVED, now);
        repository.completeCommand(command.commandId(), member.id(), null);
        return view(member, state, member.acceptedAt());
    }

    @Override
    public TransferView transferOwnership(long actorMemberId, long itineraryId, TransferCommand command) {
        if (command == null || command.memberId() <= 0 || command.expectedVersion() <= 0) {
            throw rejected(CollaborationError.TRANSFER_TARGET_NOT_ACTIVE, "负责人转让参数无效");
        }
        requireOwner(actorMemberId, itineraryId);
        String hash = hasher.hash(TRANSFER_OWNERSHIP, actorMemberId, itineraryId,
                command.memberId() + "\u001f" + command.expectedVersion());
        CollaborationRepository.StoredCommand replay = reserveOrReplay(
                command.commandId(), actorMemberId, TRANSFER_OWNERSHIP, itineraryId, hash
        );
        if (replay != null) {
            if (replay.resultItineraryVersion() == null) {
                throw rejected(CollaborationError.IDEMPOTENCY_CONFLICT, "命令没有可重放结果");
            }
            return new TransferView(itineraryId, command.memberId(), replay.resultItineraryVersion());
        }

        CollaborationRepository.MemberRecord target = repository.lockMember(itineraryId, command.memberId())
                .orElseThrow(() -> rejected(CollaborationError.TRANSFER_TARGET_NOT_ACTIVE, "转让目标不存在"));
        requireActive(target, CollaborationError.TRANSFER_TARGET_NOT_ACTIVE);
        var after = ownership.transfer(actorMemberId, itineraryId, command.expectedVersion(), command.memberId());
        Instant now = clock.instant();
        CollaborationRepository.MemberRecord priorOwner = repository.lockMember(itineraryId, actorMemberId).orElse(null);
        if (priorOwner == null) {
            repository.insertMember(new CollaborationRepository.NewMember(
                    nextId(), itineraryId, actorMemberId, MemberRole.EDITOR, MemberState.ACTIVE,
                    command.memberId(), now, now, now
            ));
        } else {
            repository.updateMember(priorOwner.id(), MemberRole.EDITOR, MemberState.ACTIVE, now, now);
        }
        repository.updateMember(target.id(), target.role(), target.state().remove(), target.acceptedAt(), now);
        long changeId = appendChange(itineraryId, actorMemberId, command.memberId(), ChangeType.OWNER_TRANSFERRED,
                target.role(), null, now);
        notify(changeId, actorMemberId, itineraryId, NotificationType.OWNERSHIP_TRANSFERRED, now);
        notify(changeId, command.memberId(), itineraryId, NotificationType.OWNERSHIP_TRANSFERRED, now);
        repository.completeCommand(command.commandId(), command.memberId(), after.version());
        return new TransferView(itineraryId, after.ownerMemberId(), after.version());
    }

    @Override
    @Transactional(readOnly = true)
    public List<InvitationView> listPendingInvitations(long actorMemberId) {
        if (actorMemberId <= 0) {
            throw rejected(CollaborationError.INVITEE_NOT_ELIGIBLE, "当前会员不可用");
        }
        return repository.findPendingInvitations(actorMemberId).stream().map(this::view).toList();
    }

    @Override
    @Transactional(readOnly = true)
    public List<MemberView> listMembers(long actorMemberId, long itineraryId) {
        ItineraryOwnershipApplicationService.Ownership context = ownership.requireReadable(actorMemberId, itineraryId);
        List<CollaborationRepository.MemberRecord> relationships = repository.findMembers(itineraryId);
        List<Long> memberIds = new java.util.ArrayList<>();
        memberIds.add(context.ownerMemberId());
        relationships.forEach(member -> memberIds.add(member.memberId()));
        Map<Long, String> displayNames = directory.findByIds(memberIds).stream()
                .filter(member -> member.displayName() != null)
                .collect(java.util.stream.Collectors.toMap(
                        MemberDirectoryApplicationService.MemberEntry::memberId,
                        MemberDirectoryApplicationService.MemberEntry::displayName,
                        (first, ignored) -> first
                ));
        List<MemberView> result = new java.util.ArrayList<>();
        result.add(new MemberView(
                context.ownerMemberId(), displayNames.get(context.ownerMemberId()), null,
                MemberState.ACTIVE, true, null
        ));
        relationships.forEach(member -> result.add(new MemberView(
                member.memberId(), displayNames.get(member.memberId()), member.role(), member.state(), false,
                member.acceptedAt()
        )));
        return List.copyOf(result);
    }

    @Override
    @Transactional(readOnly = true)
    public NotificationPage listNotifications(long actorMemberId, String cursor, int limit) {
        if (actorMemberId <= 0 || limit < 1 || limit > 100) {
            throw rejected(CollaborationError.INVALID_NOTIFICATION_CURSOR, "通知分页参数无效");
        }
        NotificationCursor decoded = NotificationCursor.parse(cursor);
        List<CollaborationRepository.NotificationRecord> notifications = repository.findNotifications(
                actorMemberId, decoded.createdAt(), decoded.id(), limit
        );
        String nextCursor = notifications.size() == limit
                ? NotificationCursor.from(notifications.get(notifications.size() - 1)).encode()
                : null;
        return new NotificationPage(notifications.stream().map(notification -> new NotificationView(
                notification.id(), notification.itineraryId(), notification.notificationType(),
                notification.createdAt(), notification.readAt()
        )).toList(), nextCursor);
    }

    @Override
    public void markNotificationRead(long actorMemberId, long notificationId) {
        if (actorMemberId <= 0 || notificationId <= 0
                || repository.markNotificationRead(notificationId, actorMemberId, clock.instant()) != 1) {
            throw rejected(CollaborationError.NOTIFICATION_NOT_FOUND, "通知不存在");
        }
    }

    private CollaborationRepository.StoredCommand reserveOrReplay(
            UUID commandId,
            long actorMemberId,
            String operation,
            long itineraryId,
            String hash
    ) {
        if (commandId == null) {
            throw rejected(CollaborationError.IDEMPOTENCY_CONFLICT, "命令标识不能为空");
        }
        Optional<CollaborationRepository.StoredCommand> existing = repository.findCommand(commandId);
        if (existing.isPresent()) {
            assertSameCommand(existing.get(), actorMemberId, operation, itineraryId, hash);
            return existing.get();
        }
        try {
            repository.reserveCommand(new CollaborationRepository.NewCommand(
                    nextId(), commandId, actorMemberId, operation, itineraryId, hash, clock.instant()
            ));
            return null;
        } catch (RuntimeException failure) {
            CollaborationRepository.StoredCommand concurrent = repository.findCommand(commandId).orElse(null);
            if (concurrent == null) {
                throw failure;
            }
            assertSameCommand(concurrent, actorMemberId, operation, itineraryId, hash);
            return concurrent;
        }
    }

    private InvitationView replayInvitation(CollaborationRepository.StoredCommand replay) {
        if (replay.resultMemberId() == null) {
            throw rejected(CollaborationError.IDEMPOTENCY_CONFLICT, "命令没有可重放结果");
        }
        return repository.findMemberById(replay.resultMemberId()).map(this::view)
                .orElseThrow(() -> rejected(CollaborationError.IDEMPOTENCY_CONFLICT, "命令结果已不存在"));
    }

    private void assertSameCommand(
            CollaborationRepository.StoredCommand stored,
            long actorMemberId,
            String operation,
            long itineraryId,
            String hash
    ) {
        if (stored.actorMemberId() != actorMemberId
                || !stored.operation().equals(operation)
                || stored.itineraryId() != itineraryId
                || !stored.requestHash().equals(hash)) {
            throw rejected(CollaborationError.IDEMPOTENCY_CONFLICT, "命令标识已用于其他请求");
        }
    }

    private CollaborationRepository.MemberRecord requireInvitation(long id) {
        return repository.findMemberById(id)
                .orElseThrow(() -> rejected(CollaborationError.INVITATION_NOT_FOUND, "邀请不存在"));
    }

    private CollaborationRepository.MemberRecord requireInvitationLock(long id) {
        return repository.lockMemberById(id)
                .orElseThrow(() -> rejected(CollaborationError.INVITATION_NOT_FOUND, "邀请不存在"));
    }

    private void requireInvitee(long actorMemberId, CollaborationRepository.MemberRecord member) {
        if (actorMemberId != member.memberId()) {
            throw rejected(CollaborationError.INVITEE_NOT_ELIGIBLE, "当前会员不是受邀人");
        }
    }

    private void requireOwner(long actorMemberId, long itineraryId) {
        ItineraryOwnershipApplicationService.Ownership context = ownership.requireReadable(actorMemberId, itineraryId);
        if (context.ownerMemberId() != actorMemberId) {
            throw rejected(CollaborationError.OWNER_OPERATION_REQUIRED, "只有负责人可以管理协作成员");
        }
        // 与负责人转让使用同一行锁，避免按过期的负责人身份写入。
        ownership.requireOwnership(actorMemberId, itineraryId);
    }

    private void requireActive(CollaborationRepository.MemberRecord member, CollaborationError error) {
        if (!member.state().active()) {
            throw rejected(error, "行程成员尚未接受邀请");
        }
    }

    private void requireRole(MemberRole role) {
        if (role == null) {
            throw rejected(CollaborationError.INVALID_MEMBER_ROLE, "协作角色无效");
        }
    }

    private String normalizeEmail(String value) {
        if (value == null) {
            throw rejected(CollaborationError.INVITEE_NOT_ELIGIBLE, "受邀会员不可用");
        }
        String normalized = value.trim().toLowerCase(Locale.ROOT);
        if (normalized.isBlank()) {
            throw rejected(CollaborationError.INVITEE_NOT_ELIGIBLE, "受邀会员不可用");
        }
        return normalized;
    }

    private UUID commandId(MutationCommand command) {
        if (command == null || command.commandId() == null) {
            throw rejected(CollaborationError.IDEMPOTENCY_CONFLICT, "命令标识不能为空");
        }
        return command.commandId();
    }

    private long appendChange(
            long itineraryId,
            long actorMemberId,
            long targetMemberId,
            ChangeType type,
            MemberRole previousRole,
            MemberRole nextRole,
            Instant now
    ) {
        long changeId = nextId();
        repository.appendChange(new CollaborationRepository.NewChange(
                changeId, itineraryId, actorMemberId, targetMemberId, type, previousRole, nextRole, now
        ));
        return changeId;
    }

    private void notify(long changeId, long recipientMemberId, long itineraryId, NotificationType type, Instant now) {
        repository.insertNotification(new CollaborationRepository.NewNotification(
                nextId(), recipientMemberId, itineraryId, changeId, type, now
        ));
    }

    private InvitationView view(CollaborationRepository.MemberRecord member) {
        return view(member, member.state(), member.acceptedAt());
    }

    private InvitationView view(CollaborationRepository.MemberRecord member, MemberState state, Instant acceptedAt) {
        return new InvitationView(member.id(), member.itineraryId(), member.memberId(), member.role(),
                state, member.invitedAt(), acceptedAt);
    }

    private long nextId() {
        long id = ids.getAsLong();
        if (id <= 0) {
            throw new IllegalStateException("collaboration id generator returned a non-positive value");
        }
        return id;
    }

    private static CollaborationException rejected(CollaborationError error, String message) {
        return new CollaborationException(error, message);
    }

    private record NotificationCursor(Instant createdAt, Long id) {
        private static NotificationCursor parse(String cursor) {
            if (cursor == null || cursor.isBlank()) {
                return new NotificationCursor(null, null);
            }
            String[] values = cursor.split("\\|", -1);
            if (values.length != 2) {
                throw rejected(CollaborationError.INVALID_NOTIFICATION_CURSOR, "通知游标无效");
            }
            try {
                return new NotificationCursor(Instant.parse(values[0]), Long.parseLong(values[1]));
            } catch (RuntimeException exception) {
                throw rejected(CollaborationError.INVALID_NOTIFICATION_CURSOR, "通知游标无效");
            }
        }

        private static NotificationCursor from(CollaborationRepository.NotificationRecord notification) {
            return new NotificationCursor(notification.createdAt(), notification.id());
        }

        private String encode() {
            return createdAt + "|" + id;
        }
    }
}
