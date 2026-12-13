package com.jiawa.lyw.recommendation.domain;

import com.jiawa.lyw.recommendation.domain.ColdStartRanker.Candidate;
import com.jiawa.lyw.recommendation.domain.ColdStartRanker.Preferences;
import com.jiawa.lyw.recommendation.domain.ColdStartRanker.Result;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** One request snapshot. Only the strongest active match of each kind can contribute. */
public final class HybridRanker {
    public enum Kind {
        VIEW(40, 14, "与你近期浏览的帖子同类"),
        LIKE(80, 60, "与你点赞的帖子同类"),
        FAVORITE(120, 90, "与你收藏的帖子同类"),
        COPY(160, 120, "与你复制的行程目的地相关"),
        VISIT(200, 180, "与你记录的到访地点相关");

        private final int weight;
        private final int days;
        private final String reason;

        Kind(int weight, int days, String reason) {
            this.weight = weight;
            this.days = days;
            this.reason = reason;
        }

        public Instant after(Instant now) { return now.minus(Duration.ofDays(days)); }
    }

    public record Signal(Kind kind, String term, Instant at) { }

    private final Preferences preferences;
    private final EnumMap<Kind, Map<String, Integer>> strengths = new EnumMap<>(Kind.class);

    public HybridRanker(Preferences preferences, List<Signal> history, Instant now) {
        this.preferences = preferences;
        for (var signal : history) {
            var kind = signal.kind();
            if (signal.term() == null || signal.term().isBlank() || signal.at() == null
                    || signal.at().isAfter(now) || !signal.at().isAfter(kind.after(now))) continue;
            long age = Duration.between(signal.at(), now).toDays();
            int points = kind.weight - (int) (kind.weight * age / kind.days);
            strengths.computeIfAbsent(kind, ignored -> new HashMap<>()).merge(signal.term().strip(), points, Math::max);
        }
    }

    public Result score(Candidate candidate) {
        var baseline = ColdStartRanker.score(preferences, candidate);
        if (strengths.isEmpty()) return baseline;
        var reasons = new ArrayList<>(baseline.reasons());
        int score = baseline.score();
        for (var entry : strengths.entrySet()) {
            var kind = entry.getKey();
            int bonus = switch (kind) {
                case VIEW, LIKE, FAVORITE -> entry.getValue().getOrDefault(candidate.categoryCode(), 0);
                case COPY, VISIT -> placeMatch(entry.getValue(), candidate);
            };
            if (bonus > 0) {
                reasons.remove(ColdStartRanker.PUBLIC_REASON);
                reasons.add(kind.reason);
                score += bonus;
            }
        }
        return new Result(candidate, score, List.copyOf(reasons));
    }

    private static int placeMatch(Map<String, Integer> places, Candidate candidate) {
        int best = 0;
        for (var place : places.entrySet()) {
            if (place.getValue() <= best) continue;
            String name = place.getKey();
            if (candidate.title().contains(name) || candidate.destinationTypes().stream().anyMatch(value -> value.contains(name))
                    || candidate.interests().stream().anyMatch(value -> value.contains(name))) {
                best = place.getValue();
            }
        }
        return best;
    }
}
