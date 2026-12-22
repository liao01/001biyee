package com.jiawa.lyw.itinerarycollaboration.api;

import com.jiawa.lyw.identity.application.CurrentMemberProvider;
import com.jiawa.lyw.itinerarycollaboration.application.ItineraryCollaborationApplicationService;
import com.jiawa.lyw.resp.CommonResp;
import jakarta.validation.Valid;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/web")
public class ItineraryCollaborationController {
    private final ItineraryCollaborationApplicationService collaboration;
    private final CurrentMemberProvider currentMember;

    public ItineraryCollaborationController(
            ItineraryCollaborationApplicationService collaboration,
            CurrentMemberProvider currentMember
    ) {
        this.collaboration = collaboration;
        this.currentMember = currentMember;
    }

    @GetMapping("/itineraries/{itineraryId}/members")
    public ResponseEntity<CommonResp<List<ItineraryCollaborationHttpModels.MemberResponse>>> members(
            @PathVariable long itineraryId
    ) {
        return ok(collaboration.listMembers(currentMember.memberId(), itineraryId).stream()
                .map(ItineraryCollaborationHttpModels.MemberResponse::from).toList());
    }

    @PostMapping("/itineraries/{itineraryId}/member-invitations")
    public ResponseEntity<CommonResp<ItineraryCollaborationHttpModels.InvitationResponse>> invite(
            @PathVariable long itineraryId,
            @Valid @RequestBody ItineraryCollaborationHttpModels.InviteRequest request
    ) {
        return ok(ItineraryCollaborationHttpModels.InvitationResponse.from(collaboration.invite(
                currentMember.memberId(), itineraryId, request.command()
        )));
    }

    @PostMapping("/itinerary-member-invitations/{invitationId}/accept")
    public ResponseEntity<CommonResp<ItineraryCollaborationHttpModels.InvitationResponse>> accept(
            @PathVariable long invitationId,
            @Valid @RequestBody ItineraryCollaborationHttpModels.MutationRequest request
    ) {
        return ok(ItineraryCollaborationHttpModels.InvitationResponse.from(collaboration.accept(
                currentMember.memberId(), invitationId, request.command()
        )));
    }

    @PostMapping("/itinerary-member-invitations/{invitationId}/decline")
    public ResponseEntity<CommonResp<ItineraryCollaborationHttpModels.InvitationResponse>> decline(
            @PathVariable long invitationId,
            @Valid @RequestBody ItineraryCollaborationHttpModels.MutationRequest request
    ) {
        return ok(ItineraryCollaborationHttpModels.InvitationResponse.from(collaboration.decline(
                currentMember.memberId(), invitationId, request.command()
        )));
    }

    @GetMapping("/itinerary-member-invitations/pending")
    public ResponseEntity<CommonResp<List<ItineraryCollaborationHttpModels.InvitationResponse>>> pendingInvitations() {
        return ok(collaboration.listPendingInvitations(currentMember.memberId()).stream()
                .map(ItineraryCollaborationHttpModels.InvitationResponse::from).toList());
    }

    @RequestMapping(method = {RequestMethod.PATCH, RequestMethod.POST}, path = "/itineraries/{itineraryId}/members/{memberId}")
    public ResponseEntity<CommonResp<ItineraryCollaborationHttpModels.InvitationResponse>> changeRole(
            @PathVariable long itineraryId,
            @PathVariable long memberId,
            @Valid @RequestBody ItineraryCollaborationHttpModels.ChangeRoleRequest request
    ) {
        return ok(ItineraryCollaborationHttpModels.InvitationResponse.from(collaboration.changeRole(
                currentMember.memberId(), itineraryId, memberId, request.command()
        )));
    }

    @DeleteMapping("/itineraries/{itineraryId}/members/{memberId}")
    public ResponseEntity<CommonResp<ItineraryCollaborationHttpModels.InvitationResponse>> remove(
            @PathVariable long itineraryId,
            @PathVariable long memberId,
            @Valid @RequestBody ItineraryCollaborationHttpModels.MutationRequest request
    ) {
        return ok(ItineraryCollaborationHttpModels.InvitationResponse.from(collaboration.remove(
                currentMember.memberId(), itineraryId, memberId, request.command()
        )));
    }

    @PostMapping("/itineraries/{itineraryId}/ownership-transfers")
    public ResponseEntity<CommonResp<ItineraryCollaborationHttpModels.TransferResponse>> transfer(
            @PathVariable long itineraryId,
            @Valid @RequestBody ItineraryCollaborationHttpModels.TransferRequest request
    ) {
        return ok(ItineraryCollaborationHttpModels.TransferResponse.from(collaboration.transferOwnership(
                currentMember.memberId(), itineraryId, request.command()
        )));
    }

    @GetMapping("/itinerary-collaboration-notifications")
    public ResponseEntity<CommonResp<ItineraryCollaborationHttpModels.NotificationPageResponse>> notifications(
            @RequestParam(required = false) String cursor,
            @RequestParam(defaultValue = "20") int limit
    ) {
        return ok(ItineraryCollaborationHttpModels.NotificationPageResponse.from(
                collaboration.listNotifications(currentMember.memberId(), cursor, limit)
        ));
    }

    @RequestMapping(method = {RequestMethod.PATCH, RequestMethod.POST}, path = "/itinerary-collaboration-notifications/{notificationId}/read")
    public ResponseEntity<CommonResp<Void>> markNotificationRead(@PathVariable long notificationId) {
        collaboration.markNotificationRead(currentMember.memberId(), notificationId);
        return ok(null);
    }

    private static <T> ResponseEntity<CommonResp<T>> ok(T content) {
        return ResponseEntity.ok().header(HttpHeaders.CACHE_CONTROL, "no-store").body(new CommonResp<>(content));
    }
}
