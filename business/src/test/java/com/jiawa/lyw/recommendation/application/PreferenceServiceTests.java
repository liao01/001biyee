package com.jiawa.lyw.recommendation.application;

import com.jiawa.lyw.recommendation.domain.TravelPreferences;
import org.junit.jupiter.api.Test;
import java.math.BigDecimal;
import java.util.HashMap;
import java.util.Optional;
import java.util.Set;
import static org.junit.jupiter.api.Assertions.*;

class PreferenceServiceTests {
    @Test
    void eachMemberSeesOnlyTheirOwnExplicitPreferences() {
        var storage = new HashMap<Long, TravelPreferences>();
        var service = new PreferenceService(new PreferenceRepository() {
            public Optional<TravelPreferences> find(long memberId) { return Optional.ofNullable(storage.get(memberId)); }
            public void save(long memberId, TravelPreferences value) { storage.put(memberId, value); }
        });
        var selected = new TravelPreferences(Set.of("海滨"), new BigDecimal("2000.00"), "CNY",
                TravelPreferences.Pace.RELAXED, Set.of("美食"));
        service.save(1, selected);
        assertEquals(selected, service.get(1));
        assertTrue(service.get(2).destinationTypes().isEmpty());
        assertNull(service.get(2).budgetAmount());
    }
}
