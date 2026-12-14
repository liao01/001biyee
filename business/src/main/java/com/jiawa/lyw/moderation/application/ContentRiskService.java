package com.jiawa.lyw.moderation.application;

import java.util.Objects;
import java.util.UUID;
import java.util.function.Consumer;

/** Classifies publication candidates without changing the originating business state. */
public final class ContentRiskService {
    public enum Kind {
        ITINERARY("公开行程"), TRAVELOGUE("游记"), POST("帖子"), COMMENT("评论");
        private final String label;
        Kind(String label) { this.label = label; }
        public String label() { return label; }
    }
    public enum Risk {
        LOW("低风险"), HIGH("高风险"), UNKNOWN("风险未知");
        private final String label;
        Risk(String label) { this.label = label; }
        public String label() { return label; }
    }

    public record Candidate(UUID id, long authorId, Kind kind, String title, String content) {
        public Candidate {
            Objects.requireNonNull(id);
            Objects.requireNonNull(kind);
            if (authorId <= 0 || title == null || title.length() > 255 || content == null || content.isBlank()
                    || content.length() > 20000) throw new IllegalArgumentException("审核内容无效");
        }
    }

    public record ProviderResult(Risk risk, String reason, String evidence) { }

    public record Assessment(Candidate candidate, Risk risk, String reason, String evidence) {
        public boolean publishable() { return risk == Risk.LOW; }
    }

    @FunctionalInterface
    public interface Provider { ProviderResult assess(Candidate candidate); }

    private final Provider provider;
    private final Consumer<Assessment> queue;

    public ContentRiskService(Provider provider, Consumer<Assessment> queue) {
        this.provider = Objects.requireNonNull(provider);
        this.queue = Objects.requireNonNull(queue);
    }

    public Assessment assess(Candidate candidate) {
        Objects.requireNonNull(candidate);
        ProviderResult result;
        try {
            result = provider.assess(candidate);
            if (result == null || result.risk() == null) throw new IllegalStateException("Invalid risk result");
            if (result.risk() == Risk.HIGH && (result.reason() == null || result.reason().isBlank()
                    || result.evidence() == null || result.evidence().isBlank()))
                throw new IllegalStateException("Incomplete risk result");
            if ((result.reason() != null && result.reason().length() > 500)
                    || (result.evidence() != null && result.evidence().length() > 2000))
                throw new IllegalStateException("Invalid risk result");
        } catch (RuntimeException unavailable) {
            result = new ProviderResult(Risk.UNKNOWN, "内容安全服务暂不可用", "");
        }
        String reason = result.reason() == null ? "" : result.reason();
        if (result.risk() == Risk.UNKNOWN && reason.isBlank()) reason = "内容风险未知，需人工复核";
        var assessment = new Assessment(candidate, result.risk(), reason, result.evidence() == null ? "" : result.evidence());
        if (!assessment.publishable()) queue.accept(assessment);
        return assessment;
    }
}
