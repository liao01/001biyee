package com.jiawa.lyw.recommendation.domain;

import com.jiawa.lyw.recommendation.domain.ColdStartRanker.Candidate;
import com.jiawa.lyw.recommendation.domain.ColdStartRanker.Preferences;
import com.jiawa.lyw.recommendation.domain.HybridRanker.Signal;
import com.jiawa.lyw.recommendation.domain.HybridRanker.Kind;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class HybridRankerTests {
    private static final Instant NOW = Instant.parse("2026-12-12T00:00:00Z");
    private final Preferences empty = new Preferences(Set.of(), Set.of());
    private final Candidate candidate = new Candidate("travelogue", "8", "杭州西湖", Set.of("杭州西湖"),
            Set.of("杭州西湖"), 50, null, "", null, "CITY_WALK");

    @Test
    void eachSignalDecaysAndExpiresWithoutExposingSourceValues() {
        check(Kind.VIEW, "CITY_WALK", 40, 14);
        check(Kind.LIKE, "CITY_WALK", 80, 60);
        check(Kind.FAVORITE, "CITY_WALK", 120, 90);
        check(Kind.COPY, "杭州", 160, 120);
        check(Kind.VISIT, "西湖", 200, 180);
    }

    private void check(Kind kind, String term, int weight, int days) {
        var original = ColdStartRanker.score(empty, candidate);
        var fresh = new Signal(kind, term, NOW);
        var recent = new Signal(kind, term, NOW.minus(days / 2, ChronoUnit.DAYS));
        var expired = new Signal(kind, term, NOW.minus(days, ChronoUnit.DAYS));
        var future = new Signal(kind, term, NOW.plusSeconds(1));
        var top = new HybridRanker(empty, List.of(fresh, recent, fresh), NOW).score(candidate);
        assertEquals(100 + weight, top.score());
        assertEquals(1, top.reasons().size());
        assertFalse(top.reasons().get(0).contains(term));
        assertEquals(100 + weight / 2, new HybridRanker(empty, List.of(recent), NOW).score(candidate).score());
        assertEquals(original, new HybridRanker(empty, List.of(expired, future), NOW).score(candidate));
    }
}
