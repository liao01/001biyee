package com.jiawa.lyw.itineraryexecution.application;

import com.jiawa.lyw.itineraryexecution.domain.ExecutionComparison;
import java.time.LocalDate;
import java.util.List;

public interface ItineraryExecutionApplicationService {
    WriteResult create(long actorMemberId, long itineraryId, ExecutionCommand command);

    ExecutionComparison.Result comparison(long actorMemberId, long itineraryId);

    Overview overview(long actorMemberId, long itineraryId);

    record Overview(LocalDate today, String timeZone, boolean inProgress,
                    List<ExecutionComparison.PlannedStop> planned,
                    List<ExecutionComparison.LocalVisit> visits) {
    }

    record WriteResult(long id, boolean replayed) {
    }
}
