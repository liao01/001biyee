package com.jiawa.lyw.itinerarycollaboration.application;

import com.jiawa.lyw.identity.application.MemberDirectoryApplicationService;
import com.jiawa.lyw.itinerary.application.ItineraryOwnershipApplicationService;
import com.jiawa.lyw.itinerary.domain.ItineraryError;
import com.jiawa.lyw.itinerary.domain.ItineraryException;
import com.jiawa.lyw.itinerarycollaboration.domain.CollaborationModels.ChangeType;
import com.jiawa.lyw.itinerarycollaboration.domain.CollaborationModels.MemberRole;
import com.jiawa.lyw.itinerarycollaboration.domain.CollaborationModels.MemberState;
import com.jiawa.lyw.itinerarycollaboration.domain.CollaborationModels.NotificationType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.LongSupplier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class DefaultItineraryCollaborationApplicationServiceTests {
    private static final Instant NOW = Instant.parse("2026-09-12T12:00:00Z");

    private final CollaborationRepository repository = mock(CollaborationRepository.class);
    private final MemberDirectoryApplicationService directory = mock(MemberDirectoryApplicationService.class);
    private final ItineraryOwnershipApplicationService ownership = mock(ItineraryOwnershipApplicationService.class);
    private final AtomicLong sequence = new AtomicLong(1000L);
    private ItineraryCollaborationApplicationService service;

    @BeforeEach
    void setUp() {
        LongSupplier ids = sequence::incrementAndGet;
        service = new DefaultItineraryCollaborationApplicationService(
                repository, directory, ownership, ids, new CollaborationCommandHasher(),
                Clock.fixed(NOW, ZoneOffset.UTC)
        );
    }

    @Test
    void inviteCreatesPendingRelationshipAndDoesNotGrantAccessBeforeAcceptance() {
        when(ownership.requireReadable(42L, 100L)).thenReturn(ownership());
        when(directory.findVerifiedByEmail("invitee@example.com"))
                .thenReturn(Optional.of(new MemberDirectoryApplicationService.MemberEntry(88L, "受邀人")));
        when(repository.findCommand(any())).thenReturn(Optional.empty());
        when(repository.lockMember(100L, 88L)).thenReturn(Optional.empty());

        var invited = service.invite(42L, 100L, new ItineraryCollaborationApplicationService.InviteCommand(
                uuid(1), "  INVITEE@example.com  ", MemberRole.EDITOR
        ));

        assertEquals(MemberState.INVITED, invited.state());
        assertEquals(MemberRole.EDITOR, invited.role());
        ArgumentCaptor<CollaborationRepository.NewMember> member = ArgumentCaptor.forClass(
                CollaborationRepository.NewMember.class
        );
        verify(repository).insertMember(member.capture());
        assertEquals(88L, member.getValue().memberId());
        assertEquals(MemberState.INVITED, member.getValue().state());
        verify(repository).appendChange(any(CollaborationRepository.NewChange.class));
        verify(repository).insertNotification(any(CollaborationRepository.NewNotification.class));
    }

    @Test
    void identicalInviteCommandReplaysButTheSameIdWithDifferentPayloadIsRejected() {
        UUID commandId = uuid(7);
        CollaborationRepository.MemberRecord invitation = invitation(MemberState.INVITED, MemberRole.EDITOR);
        String hash = new CollaborationCommandHasher().hash(
                "INVITE", 42L, 100L, "invitee@example.com\u001fEDITOR"
        );
        when(ownership.requireReadable(42L, 100L)).thenReturn(ownership());
        when(directory.findVerifiedByEmail("invitee@example.com"))
                .thenReturn(Optional.of(new MemberDirectoryApplicationService.MemberEntry(88L, "受邀人")));
        when(repository.findCommand(commandId)).thenReturn(Optional.of(new CollaborationRepository.StoredCommand(
                commandId, 42L, "INVITE", 100L, hash, 1001L, null
        )));
        when(repository.findMemberById(1001L)).thenReturn(Optional.of(invitation));

        assertEquals(MemberState.INVITED, service.invite(42L, 100L,
                new ItineraryCollaborationApplicationService.InviteCommand(
                        commandId, "invitee@example.com", MemberRole.EDITOR
                )).state());
        assertThrows(com.jiawa.lyw.itinerarycollaboration.domain.CollaborationException.class,
                () -> service.invite(42L, 100L,
                        new ItineraryCollaborationApplicationService.InviteCommand(
                                commandId, "invitee@example.com", MemberRole.READER
                        )));
        verify(repository, never()).reserveCommand(any(CollaborationRepository.NewCommand.class));
    }

    @Test
    void acceptActivatesOnlyTheInvitedMemberAndWritesBothChangeAndNotification() {
        CollaborationRepository.MemberRecord invitation = invitation(MemberState.INVITED, MemberRole.EDITOR);
        when(repository.findMemberById(1001L)).thenReturn(Optional.of(invitation));
        when(repository.findCommand(any())).thenReturn(Optional.empty());
        when(repository.lockMemberById(1001L)).thenReturn(Optional.of(invitation));

        var accepted = service.accept(88L, 1001L, new ItineraryCollaborationApplicationService.MutationCommand(uuid(2)));

        assertEquals(MemberState.ACTIVE, accepted.state());
        ArgumentCaptor<CollaborationRepository.NewChange> change = ArgumentCaptor.forClass(
                CollaborationRepository.NewChange.class
        );
        verify(repository).updateMember(eq(1001L), eq(MemberRole.EDITOR), eq(MemberState.ACTIVE), eq(NOW), eq(NOW));
        verify(repository).appendChange(change.capture());
        assertEquals(ChangeType.ACCEPTED, change.getValue().changeType());
        ArgumentCaptor<CollaborationRepository.NewNotification> notification = ArgumentCaptor.forClass(
                CollaborationRepository.NewNotification.class
        );
        verify(repository).insertNotification(notification.capture());
        assertEquals(42L, notification.getValue().recipientMemberId());
        assertEquals(NotificationType.INVITATION_ACCEPTED, notification.getValue().notificationType());
    }

    @Test
    void declineAndRemovalChangeStateImmediatelyAndDoNotLeaveAnActiveRelationship() {
        CollaborationRepository.MemberRecord invitation = invitation(MemberState.INVITED, MemberRole.READER);
        when(repository.findMemberById(1001L)).thenReturn(Optional.of(invitation));
        when(repository.findCommand(any())).thenReturn(Optional.empty());
        when(repository.lockMemberById(1001L)).thenReturn(Optional.of(invitation));

        assertEquals(MemberState.DECLINED, service.decline(88L, 1001L,
                new ItineraryCollaborationApplicationService.MutationCommand(uuid(3))).state());
        verify(repository).updateMember(eq(1001L), eq(MemberRole.READER), eq(MemberState.DECLINED), eq(null), eq(NOW));

        CollaborationRepository.MemberRecord active = invitation(MemberState.ACTIVE, MemberRole.READER);
        when(ownership.requireReadable(42L, 100L)).thenReturn(ownership());
        when(repository.lockMember(100L, 88L)).thenReturn(Optional.of(active));
        assertEquals(MemberState.REMOVED, service.remove(42L, 100L, 88L,
                new ItineraryCollaborationApplicationService.MutationCommand(uuid(4))).state());
        verify(repository).updateMember(eq(1001L), eq(MemberRole.READER), eq(MemberState.REMOVED), eq(NOW), eq(NOW));
    }

    @Test
    void readerCannotBePromotedToEditorByAccessResolverAndOnlyOwnerCanManageMembers() {
        RepositoryBackedItineraryMemberAccessResolver resolver =
                new RepositoryBackedItineraryMemberAccessResolver(repository);
        when(repository.findActiveRole(100L, 88L)).thenReturn(Optional.of(MemberRole.READER));
        assertEquals(com.jiawa.lyw.itinerary.application.ItineraryMemberAccessResolver.Access.READER,
                resolver.findActiveAccess(100L, 88L));

        when(ownership.requireReadable(84L, 100L)).thenReturn(ownership());
        var rejection = assertThrows(com.jiawa.lyw.itinerarycollaboration.domain.CollaborationException.class,
                () -> service.changeRole(84L, 100L, 88L,
                        new ItineraryCollaborationApplicationService.ChangeRoleCommand(uuid(5), MemberRole.EDITOR)));
        assertEquals(com.jiawa.lyw.itinerarycollaboration.domain.CollaborationError.OWNER_OPERATION_REQUIRED,
                rejection.error());
        verify(repository, never()).updateMember(anyLong(), any(), any(), any(), any());
    }

    @Test
    void removeRequiresCurrentOwnershipBeforeReservingAnInvitationCommand() {
        when(ownership.requireReadable(42L, 100L)).thenReturn(ownership());
        when(ownership.requireOwnership(42L, 100L)).thenThrow(
                new ItineraryException(ItineraryError.ITINERARY_NOT_FOUND, "行程不存在")
        );

        var rejection = assertThrows(ItineraryException.class,
                () -> service.remove(42L, 100L, 88L,
                        new ItineraryCollaborationApplicationService.MutationCommand(uuid(8))));
        assertEquals(ItineraryError.ITINERARY_NOT_FOUND, rejection.error());
        verify(repository, never()).reserveCommand(any(CollaborationRepository.NewCommand.class));
    }

    @Test
    void listsOnlyTheCurrentMembersPendingInvitationsWithoutRequiringItineraryReadAccess() {
        CollaborationRepository.MemberRecord invitation = invitation(MemberState.INVITED, MemberRole.READER);
        when(repository.findPendingInvitations(88L)).thenReturn(java.util.List.of(invitation));

        var pending = service.listPendingInvitations(88L);

        assertEquals(1, pending.size());
        assertEquals(1001L, pending.get(0).invitationId());
        assertEquals(MemberState.INVITED, pending.get(0).state());
    }

    @Test
    void transferMakesTargetTheOnlyOwnerAndDemotesThePreviousOwnerToEditor() {
        CollaborationRepository.MemberRecord target = invitation(MemberState.ACTIVE, MemberRole.READER);
        when(ownership.requireReadable(42L, 100L)).thenReturn(ownership());
        when(repository.findCommand(any())).thenReturn(Optional.empty());
        when(repository.lockMember(100L, 88L)).thenReturn(Optional.of(target));
        when(repository.lockMember(100L, 42L)).thenReturn(Optional.empty());
        when(ownership.transfer(42L, 100L, 3L, 88L)).thenReturn(new ItineraryOwnershipApplicationService.Ownership(
                100L, 88L, 4L, "行程"
        ));

        var transferred = service.transferOwnership(42L, 100L,
                new ItineraryCollaborationApplicationService.TransferCommand(uuid(6), 3L, 88L));

        assertEquals(88L, transferred.ownerMemberId());
        assertEquals(4L, transferred.version());
        ArgumentCaptor<CollaborationRepository.NewMember> priorOwner = ArgumentCaptor.forClass(
                CollaborationRepository.NewMember.class
        );
        verify(repository).insertMember(priorOwner.capture());
        assertEquals(42L, priorOwner.getValue().memberId());
        assertEquals(MemberRole.EDITOR, priorOwner.getValue().role());
        assertEquals(MemberState.ACTIVE, priorOwner.getValue().state());
        verify(repository).updateMember(eq(target.id()), eq(MemberRole.READER), eq(MemberState.REMOVED), eq(NOW), eq(NOW));
        verify(repository, times(2)).insertNotification(any(CollaborationRepository.NewNotification.class));
    }

    private ItineraryOwnershipApplicationService.Ownership ownership() {
        return new ItineraryOwnershipApplicationService.Ownership(100L, 42L, 3L, "行程");
    }

    private CollaborationRepository.MemberRecord invitation(MemberState state, MemberRole role) {
        return new CollaborationRepository.MemberRecord(1001L, 100L, 88L, role, state, 42L, NOW, NOW, NOW);
    }

    private static UUID uuid(long value) {
        return new UUID(0L, value);
    }
}
