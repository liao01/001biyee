package com.jiawa.lyw.itinerary.application;

import java.util.List;

/** Only IDs and zero-based destination positions from currently public plans. */
public interface PublicPlanMatches {
    record Match(String publicId, int position) {}

    List<Match> after(String keyword, boolean destinations, String publicId, int position, int limit);
}
