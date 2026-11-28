package com.jiawa.lyw.itinerary.application;

import com.jiawa.lyw.itinerary.domain.ItineraryStatus;

import java.util.Currency;

/** Context and object-level permissions for the expense application boundary. */
public interface ItineraryFinancialAccessApplicationService {
    FinancialContext requireExpenseRead(long actorMemberId, long itineraryId);

    FinancialContext requireExpenseWrite(long actorMemberId, long itineraryId);

    record FinancialContext(ItineraryStatus status, Currency baseCurrency, boolean editable) {
    }
}
