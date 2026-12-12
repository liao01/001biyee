package com.jiawa.lyw.travelogue.application;

import java.util.List;
import java.util.Set;

/** The community determines current visibility independently of a draft's permanent publication link. */
@FunctionalInterface
public interface TraveloguePostVisibility {
    Set<Long> visibleIds(List<Long> postIds);
}
