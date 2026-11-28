package com.jiawa.lyw.itineraryexecution.domain;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.jiawa.lyw.itinerary.domain.ItineraryStatus;

class ExecutionComparisonTests {
    @Test
    void preservesPlanAndShowsIndependentActualVisitTimeAndCost() {
        var planned = new ExecutionComparison.PlannedStop(5, LocalDate.parse("2026-10-01"),
                "West Lake", "Hangzhou", LocalTime.of(9, 0), LocalTime.of(10, 0), new BigDecimal("20.00"));
        var actual = new ExecutionComparison.ActualVisit(10, 5L, "West Lake East", "Crowded",
                Instant.parse("2026-10-01T02:00:00Z"), "CNY", new BigDecimal("24.00"));

        var result = ExecutionComparison.compare(List.of(planned), List.of(actual), ZoneId.of("Asia/Shanghai"),
                java.util.Map.of("CNY", new BigDecimal("24.00")));

        assertEquals("Hangzhou", result.planned().get(0).placeName());
        assertEquals("West Lake East", result.actual().get(0).placeName());
        assertEquals(LocalTime.of(10, 0), result.actual().get(0).localTime());
        assertEquals(new BigDecimal("20.00"), result.plannedCost());
        assertEquals(new BigDecimal("24.00"), result.actualCosts().get("CNY"));
    }

    @Test
    void onlyAnInProgressTripCanCreateAnExecutionRecord() {
        ExecutionRecord.requireInProgress(ItineraryStatus.IN_PROGRESS);
        for (var status : List.of(ItineraryStatus.DRAFT, ItineraryStatus.PLANNED, ItineraryStatus.COMPLETED,
                ItineraryStatus.CANCELLED, ItineraryStatus.ARCHIVED)) {
            assertThrows(IllegalArgumentException.class, () -> ExecutionRecord.requireInProgress(status));
        }
    }
}
