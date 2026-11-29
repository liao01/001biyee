package com.jiawa.lyw.itineraryexecution.application;

import com.jiawa.lyw.itineraryexpense.domain.ExpenseModels;

import java.time.Instant;
import java.util.UUID;

public record ExecutionCommand(UUID commandId, Long plannedItemId, String placeName, String experience,
                               Instant visitedAt, ExpenseModels.Command expense) {
    public ExecutionCommand {
        if (commandId == null || visitedAt == null || (plannedItemId != null && plannedItemId <= 0)
                || placeName == null || placeName.isBlank()) {
            throw new IllegalArgumentException("执行记录信息无效");
        }
        placeName = placeName.strip();
        experience = experience == null ? "" : experience.strip();
        if (placeName.codePointCount(0, placeName.length()) > 200
                || experience.codePointCount(0, experience.length()) > 2000
                || (expense != null && (expense.type() != ExpenseModels.ExpenseType.ACTUAL
                || !commandId.equals(expense.commandId())))) {
            throw new IllegalArgumentException("执行记录信息无效");
        }
    }
}
