package com.jiawa.lyw.recommendation.domain;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/** Pure deterministic ranking over explicit preferences and current public facts. */
public final class ColdStartRanker {
    static final String PUBLIC_REASON = "根据公开内容信息推荐";
    private ColdStartRanker() { }

    public record Preferences(Set<String> destinationTypes, Set<String> interests, TravelPreferences.Pace pace) {
        public Preferences {
            destinationTypes = Set.copyOf(destinationTypes);
            interests = Set.copyOf(interests);
        }
        public Preferences(Set<String> destinationTypes, Set<String> interests) { this(destinationTypes, interests, null); }
    }

    /** Null signal values mean unavailable, not zero observed activity or quality. */
    public record Candidate(String type, String id, String title, Set<String> destinationTypes,
                            Set<String> interests, Integer quality, Integer popularity,
                            String sourceTitle, TravelPreferences.Pace pace, String categoryCode) {
        public Candidate {
            Objects.requireNonNull(type); Objects.requireNonNull(id); Objects.requireNonNull(title);
            destinationTypes = Set.copyOf(destinationTypes);
            interests = Set.copyOf(interests);
            sourceTitle = sourceTitle == null ? "" : sourceTitle;
            if (quality != null && (quality < 0 || quality > 100)
                    || popularity != null && (popularity < 0 || popularity > 100)) {
                throw new IllegalArgumentException("Public signal out of range");
            }
        }
        public Candidate(String type, String id, String title, Set<String> destinationTypes,
                         Set<String> interests, Integer quality, Integer popularity, String sourceTitle, TravelPreferences.Pace pace) {
            this(type, id, title, destinationTypes, interests, quality, popularity, sourceTitle, pace, null);
        }
        public Candidate(String type, String id, String title, Set<String> destinationTypes,
                         Set<String> interests, Integer quality, Integer popularity) {
            this(type, id, title, destinationTypes, interests, quality, popularity, "", null);
        }
    }

    public record Result(Candidate candidate, int score, List<String> reasons) { }
    public static final Comparator<Result> ORDER = Comparator.comparingInt(Result::score).reversed()
            .thenComparing(result -> result.candidate().type())
            .thenComparing(result -> result.candidate().id());

    public static List<Result> rank(Preferences preferences, List<Candidate> candidates, int limit) {
        if (limit < 1 || limit > 100) throw new IllegalArgumentException("Invalid recommendation limit");
        return candidates.stream().map(candidate -> score(preferences, candidate))
                .sorted(ORDER)
                .limit(limit).toList();
    }

    public static Result score(Preferences preferences, Candidate candidate) {
        var reasons = new ArrayList<String>();
        int score = 0;
        if (matches(preferences.destinationTypes(), candidate.destinationTypes())) {
            score += 400;
            reasons.add("符合你的目的地偏好");
        }
        if (matches(preferences.interests(), candidate.interests())) {
            score += 400;
            reasons.add("符合你的兴趣");
        }
        if (preferences.pace() != null && preferences.pace() == candidate.pace()) {
            score += 200;
            reasons.add("公开行程安排与偏好节奏相近");
        }
        if (candidate.quality() != null) score += candidate.quality() * 2;
        if (candidate.popularity() != null) score += candidate.popularity();
        if (reasons.isEmpty()) reasons.add(PUBLIC_REASON);
        return new Result(candidate, score, List.copyOf(reasons));
    }

    private static boolean matches(Set<String> preferred, Set<String> publicValues) {
        return preferred.stream().anyMatch(choice -> publicValues.stream().anyMatch(value -> value.contains(choice)));
    }
}
