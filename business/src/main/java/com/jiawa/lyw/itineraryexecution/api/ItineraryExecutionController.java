package com.jiawa.lyw.itineraryexecution.api;

import com.jiawa.lyw.identity.application.CurrentMemberProvider;
import com.jiawa.lyw.itineraryexecution.application.ExecutionCommand;
import com.jiawa.lyw.itineraryexecution.application.ItineraryExecutionApplicationService;
import com.jiawa.lyw.itineraryexecution.domain.ExecutionComparison;
import com.jiawa.lyw.resp.CommonResp;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/web/itineraries/{itineraryId}")
public class ItineraryExecutionController {
    private final ItineraryExecutionApplicationService executions;
    private final CurrentMemberProvider currentMember;

    public ItineraryExecutionController(ItineraryExecutionApplicationService executions,
                                        CurrentMemberProvider currentMember) {
        this.executions = executions;
        this.currentMember = currentMember;
    }

    @PostMapping("/execution-records")
    public ResponseEntity<CommonResp<WriteResponse>> create(@PathVariable long itineraryId,
                                                           @RequestBody ExecutionCommand command) {
        var result = executions.create(currentMember.memberId(), itineraryId, command);
        return ok(new WriteResponse(Long.toString(result.id()), result.replayed()));
    }

    @GetMapping("/execution-comparison")
    public ResponseEntity<CommonResp<ComparisonResponse>> comparison(@PathVariable long itineraryId) {
        var result = executions.comparison(currentMember.memberId(), itineraryId);
        return ok(new ComparisonResponse(result.planned().stream().map(PlannedResponse::from).toList(),
                result.actual().stream().map(VisitResponse::from).toList(), result.plannedCost(), result.actualCosts()));
    }

    @GetMapping("/execution-overview")
    public ResponseEntity<CommonResp<OverviewResponse>> overview(@PathVariable long itineraryId) {
        var result = executions.overview(currentMember.memberId(), itineraryId);
        return ok(new OverviewResponse(result.today(), result.timeZone(), result.inProgress(),
                result.planned().stream().map(PlannedResponse::from).toList(),
                result.visits().stream().map(VisitResponse::from).toList()));
    }

    private static <T> ResponseEntity<CommonResp<T>> ok(T result) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(new CommonResp<>(result));
    }

    public record WriteResponse(String id, boolean replayed) {
    }

    public record PlannedResponse(String itemId, LocalDate date, String title, String placeName,
                                  LocalTime startTime, LocalTime endTime, BigDecimal estimatedCost) {
        static PlannedResponse from(ExecutionComparison.PlannedStop stop) {
            return new PlannedResponse(Long.toString(stop.itemId()), stop.date(), stop.title(), stop.placeName(),
                    stop.startTime(), stop.endTime(), stop.estimatedCost());
        }
    }

    public record VisitResponse(String id, String plannedItemId, String placeName, String experience,
                                Instant visitedAt, LocalDate localDate, LocalTime localTime,
                                String currency, BigDecimal actualCost) {
        static VisitResponse from(ExecutionComparison.LocalVisit visit) {
            return new VisitResponse(Long.toString(visit.id()),
                    visit.plannedItemId() == null ? null : Long.toString(visit.plannedItemId()),
                    visit.placeName(), visit.experience(), visit.visitedAt(), visit.localDate(), visit.localTime(),
                    visit.currency(), visit.actualCost());
        }
    }

    public record ComparisonResponse(List<PlannedResponse> planned, List<VisitResponse> actual,
                                     BigDecimal plannedCost, Map<String, BigDecimal> actualCosts) {
    }

    public record OverviewResponse(LocalDate today, String timeZone, boolean inProgress,
                                   List<PlannedResponse> planned, List<VisitResponse> visits) {
    }
}
