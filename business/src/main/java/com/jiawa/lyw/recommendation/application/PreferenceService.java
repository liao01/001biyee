package com.jiawa.lyw.recommendation.application;

import com.jiawa.lyw.recommendation.domain.TravelPreferences;
import java.util.Set;
import org.springframework.stereotype.Service;

@Service
public final class PreferenceService {
    private final PreferenceRepository repository;
    public PreferenceService(PreferenceRepository repository) { this.repository = repository; }

    public TravelPreferences get(long memberId) {
        requireMember(memberId);
        return repository.find(memberId).orElseGet(() -> new TravelPreferences(Set.of(), null, null, null, Set.of()));
    }

    public void save(long memberId, TravelPreferences preferences) {
        requireMember(memberId);
        if (preferences == null) throw new IllegalArgumentException("偏好不能为空");
        repository.save(memberId, preferences);
    }

    private static void requireMember(long memberId) {
        if (memberId <= 0) throw new IllegalArgumentException("会员无效");
    }
}
