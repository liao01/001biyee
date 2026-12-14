package com.jiawa.lyw.recommendation.application;

import com.jiawa.lyw.recommendation.domain.ColdStartRanker;
import com.jiawa.lyw.recommendation.domain.ColdStartRanker.Result;
import com.jiawa.lyw.recommendation.domain.HybridRanker;
import java.time.Clock;
import java.util.List;
import java.util.PriorityQueue;
import org.springframework.stereotype.Service;

@Service
public final class RecommendationService {
    private final PreferenceService preferences;
    private final RecommendationSource source;
    private final MemberHistory history;
    private final Clock clock;

    public RecommendationService(PreferenceService preferences, RecommendationSource source,
                                 MemberHistory history, Clock clock) {
        this.preferences = preferences; this.source = source;
        this.history = history; this.clock = clock;
    }

    public List<Result> recommend(long memberId, int limit) {
        var selected = preferences.get(memberId);
        var rankingPreferences = new ColdStartRanker.Preferences(selected.destinationTypes(), selected.interests(), selected.pace());
        if (limit < 1 || limit > 100) throw new IllegalArgumentException("推荐数量无效");
        var now = clock.instant();
        var ranker = new HybridRanker(rankingPreferences, history.signals(memberId, now), now);
        var top = new PriorityQueue<Result>(limit, ColdStartRanker.ORDER.reversed());
        source.forEach(candidate -> {
            Result scored = ranker.score(candidate);
            if (top.size() < limit) top.add(scored);
            else if (ColdStartRanker.ORDER.compare(scored, top.peek()) < 0) { top.remove(); top.add(scored); }
        });
        var selectedCandidates = top.stream().map(Result::candidate).toList();
        return source.current(selectedCandidates).stream().map(ranker::score)
                .sorted(ColdStartRanker.ORDER).limit(limit).toList();
    }
}
