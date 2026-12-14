package com.jiawa.lyw.recommendation.infrastructure;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jiawa.lyw.recommendation.application.PreferenceRepository;
import com.jiawa.lyw.recommendation.application.PreferenceService;
import com.jiawa.lyw.recommendation.application.RecommendationService;
import com.jiawa.lyw.recommendation.api.PreferenceController;
import com.jiawa.lyw.recommendation.api.RecommendationController;
import com.jiawa.lyw.identity.application.CurrentMemberProvider;
import com.jiawa.lyw.aspect.LogAspect;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.EnableAspectJAutoProxy;
import org.springframework.dao.annotation.PersistenceExceptionTranslationPostProcessor;
import org.springframework.jdbc.core.JdbcTemplate;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;

class RecommendationSpringContextTests {
    @Test
    void bothRecommendationControllersCanStartWithProjectLoggingAspect() {
        try (var context = new AnnotationConfigApplicationContext()) {
            context.register(LoggingProxyConfiguration.class, LogAspect.class, PreferenceController.class, RecommendationController.class);
            context.registerBean(PreferenceService.class, () -> mock(PreferenceService.class));
            context.registerBean(RecommendationService.class, () -> mock(RecommendationService.class));
            context.registerBean(CurrentMemberProvider.class, () -> mock(CurrentMemberProvider.class));
            assertDoesNotThrow(context::refresh);
            assertNotNull(context.getBean(PreferenceController.class));
            assertNotNull(context.getBean(RecommendationController.class));
        }
    }

    @Configuration
    @EnableAspectJAutoProxy(proxyTargetClass = true)
    static class LoggingProxyConfiguration { }

    @Test
    void repositoryCanStartWithSpringClassBasedExceptionTranslation() {
        try (var context = new AnnotationConfigApplicationContext()) {
            context.registerBean(JdbcTemplate.class, () -> mock(JdbcTemplate.class));
            context.registerBean(ObjectMapper.class, () -> new ObjectMapper());
            context.registerBean(PersistenceExceptionTranslationPostProcessor.class, () -> {
                var processor = new PersistenceExceptionTranslationPostProcessor();
                processor.setProxyTargetClass(true);
                return processor;
            });
            context.register(JdbcPreferenceRepository.class);
            assertDoesNotThrow(context::refresh);
            assertNotNull(context.getBean(PreferenceRepository.class));
        }
    }
}
