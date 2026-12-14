package com.jiawa.lyw.recommendation.application;

import com.jiawa.lyw.recommendation.domain.TravelPreferences;
import java.util.Optional;

public interface PreferenceRepository {
    Optional<TravelPreferences> find(long memberId);
    void save(long memberId, TravelPreferences preferences);
}
