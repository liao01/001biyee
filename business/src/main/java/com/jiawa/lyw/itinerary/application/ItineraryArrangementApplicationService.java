package com.jiawa.lyw.itinerary.application;

import java.time.LocalDate;

/** 为行程扩展模块提供的最小安排追加与日程上下文边界。 */
public interface ItineraryArrangementApplicationService {
    record ReferenceDay(long itineraryId, long dayId, LocalDate date, String baseCurrency) {
    }

    ReferenceDay requireReferenceDay(long actorMemberId, long itineraryId, long dayId);

    void requireReferenceItinerary(long actorMemberId, long itineraryId);

    ItineraryCommands.CommandResult appendReferenceItem(
            long actorMemberId,
            long itineraryId,
            ItineraryCommands.CommandEnvelope<ItineraryCommands.AddItem> command
    );
}
