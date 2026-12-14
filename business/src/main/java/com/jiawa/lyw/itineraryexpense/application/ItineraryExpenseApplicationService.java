package com.jiawa.lyw.itineraryexpense.application;

import com.jiawa.lyw.itineraryexpense.domain.ExpenseModels.Command;
import com.jiawa.lyw.itineraryexpense.domain.ExpenseModels.Entry;
import com.jiawa.lyw.itineraryexpense.domain.ExpenseModels.ExpenseType;
import com.jiawa.lyw.itineraryexpense.domain.ExpenseModels.Overview;

import java.util.List;
import java.util.Map;
import java.util.Set;

/** The only expense application boundary for other modules. */
public interface ItineraryExpenseApplicationService {
    View overview(long actorMemberId, long itineraryId);

    /** Resolve original IDs to current entries only when the current entry is visible to the actor. */
    Map<Long, Entry> visibleCurrent(long actorMemberId, long itineraryId, Set<Long> originalIds);

    /** Joins the caller's transaction when invoked as part of another business command. */
    WriteResult create(long actorMemberId, long itineraryId, Command command);

    WriteResult correct(long actorMemberId, long itineraryId, long expenseId, Command command);

    List<Entry> history(long actorMemberId, long itineraryId, long expenseId);

    record Participant(long memberId, String displayName) {
    }

    record View(Overview overview, String baseCurrency, List<ExpenseType> writableTypes,
                List<Participant> participants) {
    }

    record WriteResult(Entry entry, boolean replayed) {
    }
}
