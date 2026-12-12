package com.jiawa.lyw.recommendation.application;

import com.jiawa.lyw.recommendation.domain.ColdStartRanker;
import com.jiawa.lyw.recommendation.domain.ColdStartRanker.Result;
import java.util.List;
import java.util.PriorityQueue;
import org.springframework.stereotype.Service;

@Service
public final class RecommendationService {
    private final PreferenceService preferences;
    private final RecommendationSource source;
    public RecommendationService(PreferenceService preferences, RecommendationSource source) {
        this.preferences = preferences; this.source = source;
    }

    public List<Result> recommend(long memberId, int limit) {
        var selected = preferences.get(memberId);
        var rankingPreferences = new ColdStartRanker.Preferences(selected.destinationTypes(), selected.interests(), selected.pace());
        if (limit < 1 || limit > 100) throw new IllegalArgumentException("推荐数量无效");
        var top = new PriorityQueue<Result>(limit, ColdStartRanker.ORDER.reversed());
        source.forEach(candidate -> {
            Result scored = ColdStartRanker.score(rankingPreferences, candidate);
            if (top.size() < limit) top.add(scored);
            else if (ColdStartRanker.ORDER.compare(scored, top.peek()) < 0) { top.remove(); top.add(scored); }
        });
        var selectedCandidates = top.stream().map(Result::candidate).toList();
        return ColdStartRanker.rank(rankingPreferences, source.current(selectedCandidates), limit);
    }
}
