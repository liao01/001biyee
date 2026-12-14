package com.jiawa.lyw.moderation.application;

import java.time.Instant;
import java.util.List;

@FunctionalInterface
public interface ModerationStatistics {
    record Count(String kind, String risk, String state, long cases) {}
    List<Count> since(Instant start);
}
