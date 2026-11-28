package com.jiawa.lyw.itineraryexecution.domain;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Independent ordered plan and observed visit projections for comparison. */
public final class ExecutionComparison {
    private ExecutionComparison() {
    }

    public record PlannedStop(long itemId, LocalDate date, String title, String placeName,
                              LocalTime startTime, LocalTime endTime, BigDecimal estimatedCost) {
    }

    public record ActualVisit(long id, Long plannedItemId, String placeName, String experience,
                              Instant visitedAt, String currency, BigDecimal actualCost) {
    }

    public record LocalVisit(long id, Long plannedItemId, String placeName, String experience,
                             Instant visitedAt, LocalDate localDate, LocalTime localTime,
                             String currency, BigDecimal actualCost) {
    }

    public record Result(List<PlannedStop> planned, List<LocalVisit> actual, BigDecimal plannedCost,
                         Map<String, BigDecimal> actualCosts) {
        public Result {
            planned = List.copyOf(planned);
            actual = List.copyOf(actual);
            actualCosts = Map.copyOf(actualCosts);
        }
    }

    public static Result compare(List<PlannedStop> planned, List<ActualVisit> visits, ZoneId timeZone) {
        BigDecimal plannedCost = planned.stream().map(PlannedStop::estimatedCost)
                .filter(cost -> cost != null).reduce(new BigDecimal("0.00"), BigDecimal::add);
        Map<String, BigDecimal> actualCosts = new LinkedHashMap<>();
        List<LocalVisit> actual = visits.stream().map(visit -> {
            var local = visit.visitedAt().atZone(timeZone);
            if (visit.actualCost() != null) {
                actualCosts.merge(visit.currency(), visit.actualCost(), BigDecimal::add);
            }
            return new LocalVisit(visit.id(), visit.plannedItemId(), visit.placeName(), visit.experience(),
                    visit.visitedAt(), local.toLocalDate(), local.toLocalTime(), visit.currency(), visit.actualCost());
        }).toList();
        return new Result(planned, actual, plannedCost, actualCosts);
    }
}
