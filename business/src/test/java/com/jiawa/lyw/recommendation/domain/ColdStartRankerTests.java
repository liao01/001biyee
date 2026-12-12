package com.jiawa.lyw.recommendation.domain;

import org.junit.jupiter.api.Test;
import java.util.List;
import java.util.Set;
import static org.junit.jupiter.api.Assertions.*;

class ColdStartRankerTests {
    @Test
    void paceAndPublicTextCanMatchWithoutInventingMissingSignals() {
        var preference = new ColdStartRanker.Preferences(Set.of("杭州"), Set.of(), TravelPreferences.Pace.RELAXED);
        var matching = new ColdStartRanker.Candidate("itinerary", "1", "周末", Set.of("浙江杭州"), Set.of(), null, null, "", TravelPreferences.Pace.RELAXED);
        var unknown = new ColdStartRanker.Candidate("travelogue", "2", "周末", Set.of(), Set.of(), null, null);
        var results = ColdStartRanker.rank(preference, List.of(unknown, matching), 2);
        assertEquals("1", results.get(0).candidate().id());
        assertTrue(results.get(0).reasons().contains("公开行程安排与偏好节奏相近"));
        assertFalse(results.get(1).reasons().stream().anyMatch(reason -> reason.contains("节奏")));
    }

    @Test
    void explicitPreferencesAndAvailablePublicSignalsDetermineStableOrder() {
        var preferences = new ColdStartRanker.Preferences(Set.of("海滨"), Set.of("美食"));
        var candidates = List.of(
                new ColdStartRanker.Candidate("travelogue", "3", "海滨美食", Set.of("海滨"), Set.of("美食"), 80, 60),
                new ColdStartRanker.Candidate("itinerary", "2", "山区行程", Set.of("山地"), Set.of("徒步"), 100, null),
                new ColdStartRanker.Candidate("destination", "1", "海滨目的地", Set.of("海滨"), Set.of("美食"), 80, 60));

        var results = ColdStartRanker.rank(preferences, candidates, 10);
        assertEquals(List.of("1", "3", "2"), results.stream().map(result -> result.candidate().id()).toList());
        assertTrue(results.get(0).reasons().contains("符合你的目的地偏好"));
        assertTrue(results.get(0).reasons().contains("符合你的兴趣"));
        assertFalse(results.get(2).reasons().stream().anyMatch(reason -> reason.contains("用户")));
    }
}
