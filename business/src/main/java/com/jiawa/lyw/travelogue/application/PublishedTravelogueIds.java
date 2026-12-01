package com.jiawa.lyw.travelogue.application;

import java.util.List;

/** Published travelogue-to-post links; the community module owns current post visibility. */
public interface PublishedTravelogueIds {
    List<Long> after(long postId, int limit);
    List<Long> linked(List<Long> postIds);
}
