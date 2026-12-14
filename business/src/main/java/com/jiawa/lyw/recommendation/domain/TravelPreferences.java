package com.jiawa.lyw.recommendation.domain;

import java.math.BigDecimal;
import java.util.Currency;
import java.util.Set;
import java.util.stream.Collectors;

/** Explicit member choices, independent from any private itinerary or model output. */
public record TravelPreferences(Set<String> destinationTypes, BigDecimal budgetAmount, String budgetCurrency,
                                Pace pace, Set<String> interests) {
    public enum Pace {
        RELAXED("悠闲"), BALANCED("适中"), FAST("紧凑");
        private final String label;
        Pace(String label) { this.label = label; }
        public String label() { return label; }
    }

    public TravelPreferences {
        destinationTypes = normalize(destinationTypes);
        interests = normalize(interests);
        if ((budgetAmount == null) != (budgetCurrency == null)) throw new IllegalArgumentException("预算与币种必须同时填写");
        if (budgetAmount != null) {
            if (budgetAmount.signum() < 0 || budgetAmount.scale() > 2
                    || budgetAmount.compareTo(new BigDecimal("999999999999.99")) > 0)
                throw new IllegalArgumentException("预算金额无效");
            try { budgetCurrency = Currency.getInstance(budgetCurrency).getCurrencyCode(); }
            catch (RuntimeException error) { throw new IllegalArgumentException("预算币种无效"); }
        }
    }

    private static Set<String> normalize(Set<String> values) {
        if (values == null || values.size() > 20) throw new IllegalArgumentException("偏好数量无效");
        return values.stream().map(value -> {
            if (value == null || value.isBlank() || value.strip().length() > 40 || value.chars().anyMatch(Character::isISOControl))
                throw new IllegalArgumentException("偏好内容无效");
            return value.strip();
        }).collect(Collectors.toUnmodifiableSet());
    }
}
