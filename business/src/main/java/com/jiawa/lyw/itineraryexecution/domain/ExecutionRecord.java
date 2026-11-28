package com.jiawa.lyw.itineraryexecution.domain;

import com.jiawa.lyw.itinerary.domain.ItineraryStatus;

public final class ExecutionRecord {
    private ExecutionRecord() {
    }

    public static void requireInProgress(ItineraryStatus status) {
        if (status != ItineraryStatus.IN_PROGRESS) {
            throw new IllegalArgumentException("只有进行中的行程可以记录实际到访");
        }
    }
}
