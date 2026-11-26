package com.jiawa.lyw.itinerarycollaboration.api;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jiawa.lyw.identity.application.CurrentMemberProvider;
import com.jiawa.lyw.itinerarycollaboration.application.ItineraryCollaborationApplicationService;
import com.jiawa.lyw.itinerarycollaboration.domain.CollaborationError;
import com.jiawa.lyw.itinerarycollaboration.domain.CollaborationException;
import com.jiawa.lyw.itinerarycollaboration.domain.CollaborationModels.MemberRole;
import com.jiawa.lyw.itinerarycollaboration.domain.CollaborationModels.MemberState;
import com.jiawa.lyw.itinerarycollaboration.domain.CollaborationModels.NotificationType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class ItineraryCollaborationControllerTests {
    private final ItineraryCollaborationApplicationService collaboration =
            mock(ItineraryCollaborationApplicationService.class);
    private final CurrentMemberProvider currentMember = mock(CurrentMemberProvider.class);
    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        when(currentMember.memberId()).thenReturn(42L);
        mvc = MockMvcBuilders.standaloneSetup(
                        new ItineraryCollaborationController(collaboration, currentMember)
                )
                .setControllerAdvice(new ItineraryCollaborationExceptionHandler())
                .build();
    }

    @Test
    void routesInviteAndAcceptThroughTheApplicationBoundaryWithNoStoreResponses() throws Exception {
        UUID inviteCommand = uuid(1);
        UUID acceptCommand = uuid(2);
        when(collaboration.invite(eq(42L), eq(100L), any())).thenReturn(invitation(MemberState.INVITED));
        when(collaboration.accept(eq(42L), eq(1001L), any())).thenReturn(invitation(MemberState.ACTIVE));

        mvc.perform(post("/web/itineraries/100/member-invitations")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"commandId":"%s","inviteeEmail":"invitee@example.com","role":"EDITOR"}
                                """.formatted(inviteCommand)))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.content.state").value("INVITED"));
        mvc.perform(post("/web/itinerary-member-invitations/1001/accept")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"commandId\":\"" + acceptCommand + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.state").value("ACTIVE"));

        ArgumentCaptor<ItineraryCollaborationApplicationService.InviteCommand> invite =
                ArgumentCaptor.forClass(ItineraryCollaborationApplicationService.InviteCommand.class);
        verify(collaboration).invite(eq(42L), eq(100L), invite.capture());
        assertEquals("invitee@example.com", invite.getValue().inviteeEmail());
        verify(collaboration).accept(eq(42L), eq(1001L),
                any(ItineraryCollaborationApplicationService.MutationCommand.class));
    }

    @Test
    void exposesMemberAndNotificationProjectionsOnlyForTheCurrentMember() throws Exception {
        when(collaboration.listMembers(42L, 100L)).thenReturn(List.of(
                new ItineraryCollaborationApplicationService.MemberView(
                        42L, "负责人", null, MemberState.ACTIVE, true, null
                ),
                new ItineraryCollaborationApplicationService.MemberView(
                        88L, "成员", MemberRole.READER, MemberState.ACTIVE, false,
                        Instant.parse("2026-09-12T12:00:00Z")
                )
        ));
        when(collaboration.listNotifications(42L, null, 20)).thenReturn(
                new ItineraryCollaborationApplicationService.NotificationPage(List.of(
                        new ItineraryCollaborationApplicationService.NotificationView(
                                2001L, 100L, NotificationType.INVITATION_ACCEPTED,
                                Instant.parse("2026-09-12T12:00:00Z"), null
                        )
                ), null)
        );

        mvc.perform(get("/web/itineraries/100/members"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].owner").value(true))
                .andExpect(jsonPath("$.content[1].role").value("READER"));
        mvc.perform(get("/web/itinerary-collaboration-notifications"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.items[0].id").value("2001"));

        verify(collaboration).listMembers(42L, 100L);
        verify(collaboration).listNotifications(42L, null, 20);
    }

    @Test
    void exposesOnlyTheCurrentMembersPendingInvitationsForAcceptOrDecline() throws Exception {
        when(collaboration.listPendingInvitations(42L)).thenReturn(List.of(invitation(MemberState.INVITED)));

        mvc.perform(get("/web/itinerary-member-invitations/pending"))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.content[0].invitationId").value("1001"))
                .andExpect(jsonPath("$.content[0].state").value("INVITED"));

        verify(collaboration).listPendingInvitations(42L);
    }

    @Test
    void sendsOwnerOnlyRoleRemovalTransferAndCurrentRecipientReadCommandsToTheService() throws Exception {
        when(collaboration.changeRole(eq(42L), eq(100L), eq(88L), any())).thenReturn(invitation(MemberState.ACTIVE));
        when(collaboration.remove(eq(42L), eq(100L), eq(88L), any())).thenReturn(invitation(MemberState.REMOVED));
        when(collaboration.transferOwnership(eq(42L), eq(100L), any())).thenReturn(
                new ItineraryCollaborationApplicationService.TransferView(100L, 88L, 4L)
        );

        mvc.perform(patch("/web/itineraries/100/members/88")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"commandId\":\"" + uuid(3) + "\",\"role\":\"EDITOR\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.role").value("EDITOR"));
        mvc.perform(delete("/web/itineraries/100/members/88")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"commandId\":\"" + uuid(4) + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.state").value("REMOVED"));
        mvc.perform(post("/web/itineraries/100/ownership-transfers")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"commandId\":\"" + uuid(5)
                                + "\",\"expectedVersion\":3,\"memberId\":88}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.ownerMemberId").value("88"));
        mvc.perform(patch("/web/itinerary-collaboration-notifications/2001/read")
                        .contentType(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"));

        verify(collaboration).changeRole(eq(42L), eq(100L), eq(88L), any());
        verify(collaboration).remove(eq(42L), eq(100L), eq(88L), any());
        verify(collaboration).transferOwnership(eq(42L), eq(100L), any());
        verify(collaboration).markNotificationRead(42L, 2001L);
    }

    @Test
    void mapsOwnerOnlyRejectionToASafeForbiddenResponseWithoutPersistingAnything() throws Exception {
        when(collaboration.invite(eq(42L), eq(100L), any())).thenThrow(
                new CollaborationException(CollaborationError.OWNER_OPERATION_REQUIRED, "private ownership details")
        );

        mvc.perform(post("/web/itineraries/100/member-invitations")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"commandId\":\"" + uuid(6)
                                + "\",\"inviteeEmail\":\"invitee@example.com\",\"role\":\"READER\"}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.content.errorCode").value("OWNER_OPERATION_REQUIRED"))
                .andExpect(jsonPath("$.message").value("只有行程负责人可以执行此操作"));
    }

    private static ItineraryCollaborationApplicationService.InvitationView invitation(MemberState state) {
        return new ItineraryCollaborationApplicationService.InvitationView(
                1001L, 100L, 88L, MemberRole.EDITOR, state,
                Instant.parse("2026-09-12T12:00:00Z"),
                state == MemberState.ACTIVE ? Instant.parse("2026-09-12T12:01:00Z") : null
        );
    }

    private static UUID uuid(long value) {
        return new UUID(0L, value);
    }
}
