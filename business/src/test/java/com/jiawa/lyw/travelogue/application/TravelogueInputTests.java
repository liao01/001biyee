package com.jiawa.lyw.travelogue.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jiawa.lyw.itineraryexecution.domain.ExecutionComparison;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

class TravelogueInputTests {
    @Test
    void exportUsesDatesAndVisitCountsWithoutPrivateTextCoordinatesOrMoney() throws Exception {
        var planned = new ExecutionComparison.PlannedStop(1L, LocalDate.parse("2026-10-01"),
                "私人计划", "30.123456,120.123456", LocalTime.of(9, 0), null, new BigDecimal("88.00"));
        var actual = new ExecutionComparison.LocalVisit(2L, 1L, "30.123456,120.123456",
                "个人姓名和私有体验", Instant.parse("2026-10-01T02:00:00Z"),
                LocalDate.parse("2026-10-01"), LocalTime.of(10, 0), "CNY", new BigDecimal("99.00"));
        var comparison = new ExecutionComparison.Result(List.of(planned), List.of(actual),
                new BigDecimal("88.00"), Map.of("CNY", new BigDecimal("99.00")));

        TravelogueInput result = TravelogueInput.from(comparison);
        String exported = new ObjectMapper().findAndRegisterModules().writeValueAsString(result);

        assertEquals(1, result.days().size());
        assertEquals(1, result.days().get(0).actualVisits());
        for (String secret : List.of("私人计划", "个人姓名", "30.123456", "120.123456", "88.00", "99.00", "CNY")) {
            assertFalse(exported.contains(secret), "Export included private input");
        }
    }

    @Test
    void reviewedDescriptionMustReferToAnActualVisitAndRejectPreciseCoordinates() {
        var visit = new ExecutionComparison.LocalVisit(2L, null, "私人地点",
                "私人文本", Instant.parse("2026-10-01T02:00:00Z"),
                LocalDate.parse("2026-10-01"), LocalTime.of(10, 0), null, null);
        var comparison = new ExecutionComparison.Result(List.of(), List.of(visit),
                BigDecimal.ZERO, Map.of());

        var input = TravelogueInput.reviewed(comparison, List.of(
                new TravelogueInput.SelectedVisit(2, "在湖边欣赏夕阳")
        ));
        assertEquals("在湖边欣赏夕阳", input.days().get(0).reviewedExperiences().get(0));
        assertThrows(IllegalArgumentException.class, () -> TravelogueInput.reviewed(comparison,
                List.of(new TravelogueInput.SelectedVisit(9, "不存在的到访"))));
        assertThrows(IllegalArgumentException.class, () -> TravelogueInput.reviewed(comparison,
                List.of(new TravelogueInput.SelectedVisit(2, "30.123456,120.123456"))));
    }
}
