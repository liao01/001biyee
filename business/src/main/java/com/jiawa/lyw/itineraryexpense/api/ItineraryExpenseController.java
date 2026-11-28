package com.jiawa.lyw.itineraryexpense.api;

import com.jiawa.lyw.identity.application.CurrentMemberProvider;
import com.jiawa.lyw.itineraryexpense.application.ItineraryExpenseApplicationService;
import com.jiawa.lyw.resp.CommonResp;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/web/itineraries/{itineraryId}/expenses")
public class ItineraryExpenseController {
    private final ItineraryExpenseApplicationService expenses;
    private final CurrentMemberProvider currentMember;

    public ItineraryExpenseController(ItineraryExpenseApplicationService expenses, CurrentMemberProvider currentMember) {
        this.expenses = expenses;
        this.currentMember = currentMember;
    }

    @GetMapping
    public ResponseEntity<CommonResp<ItineraryExpenseHttpModels.OverviewResponse>> overview(
            @PathVariable long itineraryId) {
        return ok(ItineraryExpenseHttpModels.OverviewResponse.from(expenses.overview(currentMember.memberId(), itineraryId)));
    }

    @PostMapping
    public ResponseEntity<CommonResp<ItineraryExpenseHttpModels.WriteResponse>> create(
            @PathVariable long itineraryId, @RequestBody ItineraryExpenseHttpModels.WriteRequest request) {
        return ok(ItineraryExpenseHttpModels.WriteResponse.from(
                expenses.create(currentMember.memberId(), itineraryId, request.command())));
    }

    @PostMapping("/{expenseId}/corrections")
    public ResponseEntity<CommonResp<ItineraryExpenseHttpModels.WriteResponse>> correct(
            @PathVariable long itineraryId, @PathVariable long expenseId,
            @RequestBody ItineraryExpenseHttpModels.WriteRequest request) {
        return ok(ItineraryExpenseHttpModels.WriteResponse.from(
                expenses.correct(currentMember.memberId(), itineraryId, expenseId, request.command())));
    }

    @GetMapping("/{expenseId}/history")
    public ResponseEntity<CommonResp<List<ItineraryExpenseHttpModels.EntryResponse>>> history(
            @PathVariable long itineraryId, @PathVariable long expenseId) {
        return ok(expenses.history(currentMember.memberId(), itineraryId, expenseId).stream()
                .map(ItineraryExpenseHttpModels.EntryResponse::from).toList());
    }

    private static <T> ResponseEntity<CommonResp<T>> ok(T value) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(new CommonResp<>(value));
    }
}
