package com.jiawa.lyw.discovery.domain;

import java.util.Arrays;
import java.util.List;

/** Single source for the discovery type contract consumed by the UI and index. */
public enum DiscoveryKind {
    DESTINATION("destination", "目的地", true, false),
    ITINERARY("itinerary", "公开行程", false, false),
    TRAVELOGUE("travelogue", "游记", false, true);

    public record Option(String code, String label, boolean hasSource, boolean opensPost) { }
    private final Option option;
    DiscoveryKind(String code, String label, boolean hasSource, boolean opensPost) {
        option = new Option(code, label, hasSource, opensPost);
    }
    public String code() { return option.code(); }
    public static List<Option> options() { return Arrays.stream(values()).map(kind -> kind.option).toList(); }
    public static DiscoveryKind fromCode(String code) {
        return Arrays.stream(values()).filter(kind -> kind.code().equals(code)).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("Invalid discovery type"));
    }
}
