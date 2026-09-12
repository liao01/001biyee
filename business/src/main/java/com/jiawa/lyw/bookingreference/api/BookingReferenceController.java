package com.jiawa.lyw.bookingreference.api;

import com.jiawa.lyw.bookingreference.application.BookingReferenceApplicationService;
import com.jiawa.lyw.bookingreference.domain.BookingReferenceModels;
import com.jiawa.lyw.identity.application.CurrentMemberProvider;
import com.jiawa.lyw.resp.CommonResp;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.List;

@RestController
@RequestMapping("/web/itineraries/{itineraryId}/booking-references")
public class BookingReferenceController {
    private final BookingReferenceApplicationService references;
    private final CurrentMemberProvider currentMember;

    public BookingReferenceController(
            BookingReferenceApplicationService references,
            CurrentMemberProvider currentMember
    ) {
        this.references = references;
        this.currentMember = currentMember;
    }

    @GetMapping("/search")
    public ResponseEntity<CommonResp<BookingReferenceHttpModels.SearchResponse>> search(
            @PathVariable long itineraryId,
            @RequestParam BookingReferenceModels.ReferenceType type,
            @RequestParam long dayId,
            @RequestParam(required = false) String origin,
            @RequestParam String destination,
            @RequestParam LocalDate startDate,
            @RequestParam(required = false) LocalDate endDate,
            @RequestParam(defaultValue = "10") int limit
    ) {
        return ok(BookingReferenceHttpModels.SearchResponse.from(references.search(
                currentMember.memberId(), itineraryId,
                new BookingReferenceModels.SearchQuery(type, dayId, origin, destination, startDate, endDate, limit)
        )));
    }

    @GetMapping
    public ResponseEntity<CommonResp<List<BookingReferenceHttpModels.ConfirmedReferenceResponse>>> list(
            @PathVariable long itineraryId
    ) {
        return ok(references.list(currentMember.memberId(), itineraryId).stream()
                .map(BookingReferenceHttpModels.ConfirmedReferenceResponse::from).toList());
    }

    @PostMapping("/confirm")
    public ResponseEntity<CommonResp<BookingReferenceHttpModels.ConfirmationResponse>> confirmExternal(
            @PathVariable long itineraryId,
            @RequestBody BookingReferenceHttpModels.ConfirmExternalRequest request
    ) {
        return ok(BookingReferenceHttpModels.ConfirmationResponse.from(references.confirmExternal(
                currentMember.memberId(), itineraryId, request.command()
        )));
    }

    @PostMapping("/manual")
    public ResponseEntity<CommonResp<BookingReferenceHttpModels.ConfirmationResponse>> confirmManual(
            @PathVariable long itineraryId,
            @RequestBody BookingReferenceHttpModels.ConfirmManualRequest request
    ) {
        return ok(BookingReferenceHttpModels.ConfirmationResponse.from(references.confirmManual(
                currentMember.memberId(), itineraryId, request.command()
        )));
    }

    private static <T> ResponseEntity<CommonResp<T>> ok(T content) {
        return ResponseEntity.ok().header(HttpHeaders.CACHE_CONTROL, "no-store").body(new CommonResp<>(content));
    }
}
