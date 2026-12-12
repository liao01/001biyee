package com.jiawa.lyw.recommendation.application;

import com.jiawa.lyw.recommendation.domain.ColdStartRanker.Candidate;
import java.util.List;
import java.util.function.Consumer;

/** Supplies only currently public candidates and public or aggregated signals. */
public interface RecommendationSource {
    void forEach(Consumer<Candidate> sink);
    /** Re-read current public state before returning a candidate to a caller. */
    List<Candidate> current(List<Candidate> candidates);
}
