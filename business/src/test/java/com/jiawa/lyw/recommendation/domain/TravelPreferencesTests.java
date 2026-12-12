package com.jiawa.lyw.recommendation.domain;

import java.math.BigDecimal;
import java.util.Set;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class TravelPreferencesTests {
    @Test
    void allowsEmptyPreferencesAndRejectsInvalidBudget() {
        assertDoesNotThrow(() -> new TravelPreferences(Set.of(), null, null, null, Set.of()));
        assertThrows(IllegalArgumentException.class, () -> new TravelPreferences(Set.of(),
                new BigDecimal("-1.00"), "CNY", null, Set.of()));
        assertThrows(IllegalArgumentException.class, () -> new TravelPreferences(Set.of(),
                new BigDecimal("1.001"), "CNY", null, Set.of()));
        assertThrows(IllegalArgumentException.class, () -> new TravelPreferences(Set.of(),
                new BigDecimal("1.00"), null, null, Set.of()));
        assertThrows(IllegalArgumentException.class, () -> new TravelPreferences(Set.of(),
                new BigDecimal("1E+20"), "CNY", null, Set.of()));
    }
}
