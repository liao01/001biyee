package com.jiawa.lyw.itineraryexecution.application;

import java.time.Instant;
import java.util.List;

/** Only place names the member recorded personally. No itinerary, notes, location or expense details. */
public interface VisitedPlaces {
    record Place(String name, Instant visitedAt) { }
    List<Place> recent(long memberId, Instant after, Instant through);
}
