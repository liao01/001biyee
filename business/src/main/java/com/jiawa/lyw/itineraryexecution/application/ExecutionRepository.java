package com.jiawa.lyw.itineraryexecution.application;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ExecutionRepository {
    Optional<Visit> byCommand(UUID commandId);

    List<Visit> byItinerary(long itineraryId);

    void insert(Visit visit);

    record Visit(long id, long itineraryId, long actorMemberId, UUID commandId, String requestHash,
                 Long plannedItemId, String placeName, String experience, Instant visitedAt, Long expenseId) {
    }
}
