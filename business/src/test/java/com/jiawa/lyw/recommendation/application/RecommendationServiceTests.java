package com.jiawa.lyw.recommendation.application;

import com.jiawa.lyw.recommendation.domain.ColdStartRanker;
import com.jiawa.lyw.recommendation.domain.TravelPreferences;
import com.jiawa.lyw.recommendation.domain.HybridRanker;
import java.time.Clock;
import org.junit.jupiter.api.Test;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import static org.junit.jupiter.api.Assertions.*;

class RecommendationServiceTests {
    @Test
    void callerHistoryInfluencesBothSelectionAndRecheckOfVisibleCandidates() {
        var repo = org.mockito.Mockito.mock(PreferenceRepository.class);
        var candidates = source(sink -> List.of(
                new ColdStartRanker.Candidate("itinerary", "a", "北京", Set.of(), Set.of(), 100, null),
                new ColdStartRanker.Candidate("itinerary", "b", "杭州", Set.of(), Set.of(), 90, null))
                .forEach(sink));
        var recommendations = new RecommendationService(new PreferenceService(repo), candidates,
                (member, now) -> member == 28 ? List.of(new HybridRanker.Signal(HybridRanker.Kind.COPY, "杭州", now)) : List.of(),
                Clock.systemUTC());
        assertEquals("a", recommendations.recommend(29, 1).get(0).candidate().id());
        var own = recommendations.recommend(28, 1).get(0);
        assertEquals("b", own.candidate().id());
        assertEquals(List.of("与你复制的行程目的地相关"), own.reasons());
    }

    @Test
    void considersAllCandidatesAndKeepsStableOrderAtTheTopLimit() {
        var preference = new TravelPreferences(Set.of("杭州"), null, null, null, Set.of());
        var service = new PreferenceService(new PreferenceRepository() {
            public Optional<TravelPreferences> find(long memberId) { return Optional.of(preference); }
            public void save(long memberId, TravelPreferences value) { throw new AssertionError("read only"); }
        });
        RecommendationSource source = source(sink -> {
            for (int i = 0; i < 250; i++) {
                String id = String.format("%03d", i);
                sink.accept(new ColdStartRanker.Candidate("itinerary", id, id,
                        i >= 248 ? Set.of("杭州") : Set.of("北京"), Set.of(), 50, null));
            }
        });
        var results = new RecommendationService(service, source, (id, now) -> List.of(), Clock.systemUTC()).recommend(27, 2);
        assertEquals(List.of("248", "249"), results.stream().map(result -> result.candidate().id()).toList());
    }

    @Test
    void removedCandidatesAreNotReturnedAfterTheFinalVisibilityCheck() {
        var preference = new TravelPreferences(Set.of(), null, null, null, Set.of());
        var service = new PreferenceService(new PreferenceRepository() {
            public Optional<TravelPreferences> find(long memberId) { return Optional.of(preference); }
            public void save(long memberId, TravelPreferences value) { throw new AssertionError("read only"); }
        });
        var stale = new ColdStartRanker.Candidate("itinerary", "a", "已撤回", Set.of(), Set.of(), 100, null);
        RecommendationSource source = new RecommendationSource() {
            public void forEach(java.util.function.Consumer<ColdStartRanker.Candidate> sink) { sink.accept(stale); }
            public List<ColdStartRanker.Candidate> current(List<ColdStartRanker.Candidate> candidates) { return List.of(); }
        };
        assertTrue(new RecommendationService(service, source, (id, now) -> List.of(), Clock.systemUTC()).recommend(27, 10).isEmpty());
    }

    @Test
    void firstVisitUsesOwnPreferencesAndPublicSignalsWithoutOtherUsersDetails() {
        var preference = new TravelPreferences(Set.of("海滨"), null, null, null, Set.of("美食"));
        var service = new PreferenceService(new PreferenceRepository() {
            public Optional<TravelPreferences> find(long memberId) { return Optional.of(preference); }
            public void save(long memberId, TravelPreferences value) { throw new AssertionError("read only"); }
        });
        RecommendationSource source = source(sink -> List.of(
                new ColdStartRanker.Candidate("itinerary", "a", "山地", Set.of("山地"), Set.of(), 100, null),
                new ColdStartRanker.Candidate("travelogue", "b", "海滨美食", Set.of("海滨"), Set.of("美食"), 40, 20))
                .forEach(sink));
        var results = new RecommendationService(service, source, (id, now) -> List.of(), Clock.systemUTC()).recommend(27, 10);
        assertEquals(List.of("b", "a"), results.stream().map(result -> result.candidate().id()).toList());
        assertTrue(results.get(0).reasons().contains("符合你的兴趣"));
        assertTrue(results.stream().flatMap(result -> result.reasons().stream())
                .noneMatch(reason -> reason.contains("其他用户") || reason.contains("浏览")));
    }

    private static RecommendationSource source(java.util.function.Consumer<java.util.function.Consumer<ColdStartRanker.Candidate>> rows) {
        return new RecommendationSource() {
            public void forEach(java.util.function.Consumer<ColdStartRanker.Candidate> sink) { rows.accept(sink); }
            public List<ColdStartRanker.Candidate> current(List<ColdStartRanker.Candidate> candidates) { return candidates; }
        };
    }
}
