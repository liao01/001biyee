package com.jiawa.lyw.itineraryexpense.application;

import com.jiawa.lyw.itineraryexpense.domain.ExpenseModels.Entry;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ExpenseRepository {
    List<Entry> visibleActive(long itineraryId, long actorMemberId);

    List<Entry> payerHistory(long itineraryId, long actorMemberId);

    Optional<Entry> byId(long itineraryId, long expenseId);

    Optional<StoredCommand> byCommand(UUID commandId);

    void reserve(UUID commandId, long itineraryId, long actorMemberId, String operation, String hash, Instant now);

    void insert(Entry entry);

    boolean isCorrected(long expenseId);

    void complete(UUID commandId, long expenseId);

    record StoredCommand(long itineraryId, long actorMemberId, String operation, String requestHash,
                         Long resultExpenseId) {
    }
}
