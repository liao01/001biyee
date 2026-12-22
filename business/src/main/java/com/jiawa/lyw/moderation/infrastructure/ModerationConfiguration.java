package com.jiawa.lyw.moderation.infrastructure;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jiawa.lyw.moderation.application.ContentRiskService;
import com.jiawa.lyw.moderation.application.ModerationReviewService;
import com.jiawa.lyw.moderation.application.ModerationSubmissionService;
import com.jiawa.lyw.moderation.application.ModerationTarget;
import com.jiawa.lyw.moderation.application.ReportSource;
import com.jiawa.lyw.moderation.application.ModerationVisibility;
import com.jiawa.lyw.moderation.application.ModerationStatistics;
import com.jiawa.lyw.moderation.application.ModerationPublicationHistory;
import com.jiawa.lyw.identity.application.MemberPublicationAuthorization;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;

import java.net.URI;
import java.time.Clock;

@Configuration
public class ModerationConfiguration {
    @Bean
    ModerationStatistics moderationStatistics(JdbcTemplate jdbc) {
        return since -> jdbc.query("""
                SELECT kind,risk,state,COUNT(*) AS cases FROM content_moderation_case
                WHERE created_at>=? GROUP BY kind,risk,state ORDER BY kind,risk,state
                """, (row, n) -> new ModerationStatistics.Count(
                ContentRiskService.Kind.valueOf(row.getString("kind")).label(),
                ContentRiskService.Risk.valueOf(row.getString("risk")).label(),
                ModerationReviewService.State.valueOf(row.getString("state")).label(), row.getLong("cases")),
                java.sql.Timestamp.from(since));
    }
    @Bean
    ModerationPublicationHistory moderationPublicationHistory(ModerationStore store) {
        return new ModerationPublicationHistory() {
            public boolean wasApproved(java.util.UUID id) { return store.wasApproved(id); }
            public boolean wasPublished(java.util.UUID id) { return store.wasPublished(id); }
            public long itineraryTransitionsAfterFirstPublication(java.util.UUID id) { return store.itineraryTransitionsAfterFirstPublication(id); }
        };
    }
    @Bean
    ModerationVisibility moderationVisibility(ModerationStore store) { return store::hiddenComments; }
    @Bean
    org.springframework.boot.web.servlet.FilterRegistrationBean<PostSubmissionSizeFilter> postSubmissionSizeFilter() {
        var registration = new org.springframework.boot.web.servlet.FilterRegistrationBean<>(new PostSubmissionSizeFilter());
        registration.addUrlPatterns("/web/post/post-save");
        return registration;
    }

    @Bean
    ModerationStore moderationStore(JdbcTemplate jdbc, ObjectMapper json) {
        return new ModerationStore(jdbc, json);
    }

    @Bean
    @ConditionalOnProperty(name = "app.moderation.zhipu-enabled", havingValue = "true")
    ContentRiskService.Provider zhipuRiskProvider(
            @Value("${app.moderation.provider-url:}") String url,
            @Value("${DEEPSEEK_BASE_URL:}") String base,
            @Value("${DEEPSEEK_MODEL_NAME:}") String model,
            @Value("${DEEPSEEK_API_KEY:}") String token, ObjectMapper json) {
        if (!url.isBlank()) throw new IllegalStateException("Only one moderation provider may be enabled");
        return HttpContentRiskProvider.zhipu(base, model, token, json);
    }

    @Bean
    @ConditionalOnProperty(name = "app.moderation.zhipu-enabled", havingValue = "false", matchIfMissing = true)
    ContentRiskService.Provider contentRiskProvider(@Value("${app.moderation.provider-url:}") String url,
            @Value("${app.moderation.provider-token:}") String token, ObjectMapper json) {
        if (url.isBlank()) return candidate -> { throw new IllegalStateException("内容安全服务未配置"); };
        return new HttpContentRiskProvider(URI.create(url), token, json);
    }

    @Bean
    ModerationReviewService.Disposition moderationDisposition(ObjectProvider<ModerationTarget> targets,
            ObjectProvider<MemberPublicationAuthorization> authorization, ObjectProvider<ReportSource> reportSources) {
        return (candidate, action, permit) -> {
            if (action == ModerationReviewService.Action.APPROVE) {
                var memberAuthorization = authorization.getIfAvailable();
                if (memberAuthorization == null) throw new IllegalStateException("发布者权限服务不可用");
                memberAuthorization.requireActiveForPublication(candidate.candidate().authorId());
            }
            if (ReportSource.legacy(candidate)) {
                var surface = ReportSource.surface(candidate.candidate().kind());
                reportSources.orderedStream().filter(s->s.supports(surface)).findFirst().orElseThrow(IllegalStateException::new)
                        .applyLegacy(candidate,action,permit);
                return;
            }
            var matching = targets.orderedStream().filter(target -> target.kind() == candidate.candidate().kind()).toList();
            if (matching.size() != 1) throw new IllegalStateException("审核目标不可用");
            matching.get(0).apply(candidate, action, permit);
        };
    }

    @Bean
    ModerationSubmissionService moderationSubmissionService(ModerationStore store, ContentRiskService.Provider provider,
            ModerationReviewService.Disposition disposition) {
        return new ModerationSubmissionService(store, provider, disposition, Clock.systemUTC());
    }

    @Bean
    ModerationReviewService moderationReviewService(ModerationStore store, ModerationReviewService.Disposition disposition,
                                                     ObjectProvider<Clock> clock) {
        return new ModerationReviewService(store, disposition, clock.getIfAvailable(Clock::systemUTC));
    }
}
