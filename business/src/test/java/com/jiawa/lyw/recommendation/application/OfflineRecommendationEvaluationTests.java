package com.jiawa.lyw.recommendation.application;

import com.jiawa.lyw.recommendation.domain.ColdStartRanker;
import com.jiawa.lyw.recommendation.domain.ColdStartRanker.Candidate;
import com.jiawa.lyw.recommendation.domain.HybridRanker.Kind;
import com.jiawa.lyw.recommendation.domain.HybridRanker.Signal;
import com.jiawa.lyw.recommendation.domain.TravelPreferences;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Synthetic held-out next choices. The target is used only to measure the returned order. */
class OfflineRecommendationEvaluationTests {
    private static final Instant NOW = Instant.parse("2026-12-12T00:00:00Z");
    private static final Clock CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);
    private static final List<Candidate> CATALOG = List.of(
            new Candidate("travelogue", "1", "成都小吃", Set.of("成都"), Set.of("小吃"), 100, 10, "", null, "FOOD"),
            new Candidate("travelogue", "2", "杭州西湖", Set.of("杭州"), Set.of("西湖"), 100, null, "", null, "CITY_WALK"),
            new Candidate("itinerary", "3", "大理古城", Set.of("大理"), Set.of("古城"), 80, null));
    private record Case(Set<String> destinations, List<Signal> past, String nextChoice) { }
    private static final List<Case> CASES = List.of(
            new Case(Set.of(), List.of(), "1"),
            new Case(Set.of("大理"), List.of(), "3"),
            new Case(Set.of(), List.of(new Signal(Kind.VIEW, "CITY_WALK", NOW.minusSeconds(600))), "2"),
            new Case(Set.of(), List.of(new Signal(Kind.LIKE, "CITY_WALK", NOW.minusSeconds(1200))), "2"),
            new Case(Set.of(), List.of(new Signal(Kind.FAVORITE, "CITY_WALK", NOW.minusSeconds(3600))), "2"),
            new Case(Set.of(), List.of(new Signal(Kind.COPY, "大理", NOW.minusSeconds(7200))), "3"),
            new Case(Set.of(), List.of(new Signal(Kind.VISIT, "古城", NOW.minusSeconds(86400))), "3"),
            new Case(Set.of("成都"), List.of(new Signal(Kind.COPY, "大理", NOW.minusSeconds(120))), "1"),
            new Case(Set.of(), List.of(new Signal(Kind.VIEW, "CITY_WALK", Instant.EPOCH)), "1"),
            // Negative control: recent interest need not predict the next choice.
            new Case(Set.of(), List.of(new Signal(Kind.FAVORITE, "CITY_WALK", NOW.minusSeconds(300))), "1"));

    @Test
    void compareFixedNextChoicesAgainstTheColdStartBaseline() {
        var cold = evaluate(false);
        var hybrid = evaluate(true);
        System.out.printf(java.util.Locale.ROOT,
                "Cases=%d | cold Hit@1=%.3f MRR=%.3f | hybrid Hit@1=%.3f MRR=%.3f%n",
                CASES.size(), cold.hitAtOne(), cold.mrr(), hybrid.hitAtOne(), hybrid.mrr());
        assertEquals(0.5, cold.hitAtOne());
        assertEquals(0.9, hybrid.hitAtOne());
        assertEquals((5.0 + 3.0 / 2 + 2.0 / 3) / 10, cold.mrr(), 1e-9);
        assertEquals(0.95, hybrid.mrr(), 1e-9);
    }

    private record Metrics(double hitAtOne, double mrr) { }

    private static Metrics evaluate(boolean hybrid) {
        var preferences = new PreferenceService(new PreferenceRepository() {
            public Optional<TravelPreferences> find(long id) {
                return Optional.of(new TravelPreferences(sample(id).destinations(), null, null, null, Set.of()));
            }
            public void save(long id, TravelPreferences value) { throw new AssertionError("Read-only evaluation"); }
        });
        var source = new RecommendationSource() {
            public void forEach(Consumer<Candidate> sink) { CATALOG.forEach(sink); }
            public List<Candidate> current(List<Candidate> batch) { return batch; }
        };
        var service = new RecommendationService(preferences, source,
                (id, time) -> hybrid ? sample(id).past() : List.of(), CLOCK);
        int hits = 0;
        double reciprocal = 0;
        for (int id = 1; id <= CASES.size(); id++) {
            var order = service.recommend(id, CATALOG.size()).stream()
                    .map(ColdStartRanker.Result::candidate).map(Candidate::id).toList();
            int rank = order.indexOf(sample(id).nextChoice()) + 1;
            if (rank == 1) hits++;
            if (rank > 0) reciprocal += 1.0 / rank;
        }
        return new Metrics((double) hits / CASES.size(), reciprocal / CASES.size());
    }

    private static Case sample(long id) { return CASES.get(Math.toIntExact(id) - 1); }
}
