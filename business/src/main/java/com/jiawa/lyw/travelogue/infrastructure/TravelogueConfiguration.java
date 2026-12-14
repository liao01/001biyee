package com.jiawa.lyw.travelogue.infrastructure;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jiawa.lyw.operations.application.AiCallMetrics;
import org.springframework.beans.factory.ObjectProvider;
import com.jiawa.lyw.itinerary.application.ItineraryIdGenerator;
import com.jiawa.lyw.itinerary.application.ItineraryOwnershipApplicationService;
import com.jiawa.lyw.itineraryexecution.application.ItineraryExecutionApplicationService;
import com.jiawa.lyw.travelogue.application.TravelogueApplication;
import com.jiawa.lyw.travelogue.application.TravelogueGateway;
import com.jiawa.lyw.moderation.application.ModerationSubmissionService;
import org.apache.ibatis.annotations.Mapper;
import org.mybatis.spring.annotation.MapperScan;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.net.URI;
import java.time.Duration;

@Configuration
@MapperScan(basePackageClasses = TravelogueMapper.class, annotationClass = Mapper.class)
public class TravelogueConfiguration {
    @Bean
    com.jiawa.lyw.travelogue.application.PublishedTravelogueCommand publishedTravelogueCommand(TravelogueMapper mapper) {
        return id -> java.util.Optional.ofNullable(mapper.publicationCommand(id)).map(java.util.UUID::fromString);
    }
    @Bean
    com.jiawa.lyw.travelogue.application.PublishedTravelogueIds publishedTravelogueIds(TravelogueMapper mapper) {
        return new com.jiawa.lyw.travelogue.application.PublishedTravelogueIds() {
            public java.util.List<Long> after(long after, int limit) {
                if (after < 0 || limit < 1 || limit > 100) throw new IllegalArgumentException("Invalid travelogue page");
                return mapper.publishedPostIdsAfter(after, limit);
            }
            public java.util.List<Long> linked(java.util.List<Long> ids) {
                if (ids.size() > 100) throw new IllegalArgumentException("Too many post IDs");
                return ids.isEmpty() ? java.util.List.of() : mapper.linkedPostIds(ids);
            }
        };
    }

    @Bean
    TravelogueGateway travelogueGateway(
            @Value("${app.ai.travelogue.dify.base-url:}") String url,
            @Value("${app.ai.travelogue.dify.api-key:}") String key,
            @Value("${app.ai.travelogue.dify.user-hash-key:}") String userHashKey,
            @Value("${app.ai.travelogue.dify.connect-timeout:2s}") Duration connectTimeout,
            @Value("${app.ai.travelogue.dify.read-timeout:45s}") Duration readTimeout,
            @Value("${app.ai.travelogue.dify.max-response-bytes:262144}") int maxBytes,
            ObjectMapper json, ObjectProvider<AiCallMetrics> metrics,
            @Value("${app.ai.travelogue.dify.model-name:}") String model,
            @Value("${app.ai.travelogue.dify.template-version:}") String template
    ) {
        if (url.isBlank()) {
            return (actor, input) -> { throw new IllegalStateException("游记生成服务暂未配置"); };
        }
        return new DifyTravelogueGateway(URI.create(url), key, userHashKey, connectTimeout, readTimeout, maxBytes, json,
                metrics.getIfAvailable(), new AiCallMetrics.Descriptor(AiCallMetrics.Capability.TRAVELOGUE, model, template));
    }

    @Bean
    TravelogueApplication travelogueApplication(TravelogueMapper mapper, TravelogueGateway gateway,
            ItineraryOwnershipApplicationService ownership, ItineraryExecutionApplicationService execution,
            TravelogueApplication.Publisher publisher, ItineraryIdGenerator ids, ObjectMapper json,
            org.springframework.transaction.PlatformTransactionManager transactionManager, ModerationSubmissionService moderation) {
        TravelogueApplication.Source source = new TravelogueApplication.Source() {
            public com.jiawa.lyw.itineraryexecution.domain.ExecutionComparison.Result completed(long actor, long itinerary) {
                ownership.requireOwnership(actor, itinerary);
                return execution.comparison(actor, itinerary);
            }
            public long version(long actor, long itinerary) { return ownership.requireOwnership(actor, itinerary).version(); }
            public void authorize(long actor, long itinerary) { ownership.requireOwnership(actor, itinerary); }
        };
        var transactions = new org.springframework.transaction.support.TransactionTemplate(transactionManager);
        transactions.setPropagationBehavior(org.springframework.transaction.TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        return new TravelogueApplication(source, new MyBatisTravelogueRepository(mapper), gateway,
                publisher, ids::nextId, json, transactions, moderation);
    }
}
