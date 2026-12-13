package com.jiawa.lyw.recommendation.application;

import com.jiawa.lyw.recommendation.domain.HybridRanker.Signal;
import java.time.Instant;
import java.util.List;

/** Request-scoped inputs for the authenticated member only, never part of a response. */
public interface MemberHistory {
    List<Signal> signals(long memberId, Instant now);
}
