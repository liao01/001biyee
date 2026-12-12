package com.jiawa.lyw.itinerary.api;

import com.jiawa.lyw.identity.application.CurrentMemberProvider;
import com.jiawa.lyw.itinerary.application.ItineraryCommands;
import com.jiawa.lyw.itinerary.application.ItineraryPublicationApplicationService;
import com.jiawa.lyw.itinerary.application.ItineraryPublicationApplicationService.PublicView;
import com.jiawa.lyw.itinerary.application.ItineraryPublicationApplicationService.PublicationStatus;
import com.jiawa.lyw.resp.CommonResp;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
public class ItineraryPublicationController {
    private final ItineraryPublicationApplicationService publications;
    private final CurrentMemberProvider currentMember;

    public ItineraryPublicationController(ItineraryPublicationApplicationService publications,
                                         CurrentMemberProvider currentMember) {
        this.publications = publications;
        this.currentMember = currentMember;
    }

    @GetMapping("/web/itineraries/{itineraryId}/publication")
    public ResponseEntity<CommonResp<PublicationStatus>> publicationStatus(@PathVariable long itineraryId) {
        return ok(publications.publicationStatus(currentMember.memberId(), itineraryId));
    }

    @PutMapping("/web/itineraries/{itineraryId}/publication")
    public ResponseEntity<CommonResp<ItineraryPublicationApplicationService.PublicationOutcome>> changePublication(
            @PathVariable long itineraryId,
            @RequestBody ItineraryHttpModels.CommandRequest<ItineraryCommands.ChangePublication> request
    ) {
        var result = publications.changePublication(currentMember.memberId(), itineraryId, request.envelope(request.payload()));
        return ResponseEntity.status(result.pendingReview() ? 202 : 200).header(HttpHeaders.CACHE_CONTROL, "no-store")
                .body(new CommonResp<>(result));
    }

    @GetMapping("/web/public-itineraries/{publicId}")
    public ResponseEntity<CommonResp<PublicView>> publicView(@PathVariable UUID publicId) {
        return ok(publications.publicView(publicId));
    }

    @PostMapping("/web/public-itineraries/{publicId}/copies")
    public ResponseEntity<CommonResp<ItineraryHttpModels.CommandResponse>> copy(
            @PathVariable UUID publicId, @RequestBody CopyRequest request
    ) {
        return ok(ItineraryHttpModels.CommandResponse.from(
                publications.copyPublication(currentMember.memberId(), publicId, request.commandId())));
    }

    public record CopyRequest(UUID commandId) {
    }

    private static <T> ResponseEntity<CommonResp<T>> ok(T content) {
        return ResponseEntity.ok().header(HttpHeaders.CACHE_CONTROL, "no-store").body(new CommonResp<>(content));
    }
}
