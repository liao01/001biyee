package com.jiawa.lyw.itineraryexecution.application;

import com.jiawa.lyw.itineraryexpense.domain.ExpenseModels;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class ExecutionCommandTests {
    @Test
    void rejectsExpenseCommandWithUnrelatedUuidOrNonActualType() {
        UUID commandId = UUID.fromString("00000000-0000-0000-0000-000000000023");
        var estimated = new ExpenseModels.Command(commandId, ExpenseModels.ExpenseType.ESTIMATED,
                ExpenseModels.Category.FOOD, ExpenseModels.Visibility.PERSONAL, "meal",
                new BigDecimal("10.00"), "CNY", List.of());
        assertThrows(IllegalArgumentException.class, () -> new ExecutionCommand(commandId, 10L,
                "West Lake", "visited", Instant.parse("2026-10-01T01:00:00Z"), estimated));

        var actual = new ExpenseModels.Command(commandId, ExpenseModels.ExpenseType.ACTUAL,
                ExpenseModels.Category.FOOD, ExpenseModels.Visibility.PERSONAL, "meal",
                new BigDecimal("10.00"), "CNY", List.of());
        var command = new ExecutionCommand(commandId, 10L, " West Lake ", " visited ",
                Instant.parse("2026-10-01T01:00:00Z"), actual);
        assertEquals("West Lake", command.placeName());
        assertEquals("visited", command.experience());
    }
}
