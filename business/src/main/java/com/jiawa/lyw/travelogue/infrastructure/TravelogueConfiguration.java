package com.jiawa.lyw.travelogue.infrastructure;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jiawa.lyw.itinerary.application.ItineraryIdGenerator;
import com.jiawa.lyw.itinerary.application.ItineraryOwnershipApplicationService;
import com.jiawa.lyw.itineraryexecution.application.ItineraryExecutionApplicationService;
import com.jiawa.lyw.mapper.PostMapper;
import com.jiawa.lyw.service.PostCategoryService;
import com.jiawa.lyw.service.TraveloguePostPublisher;
import com.jiawa.lyw.travelogue.application.TravelogueApplication;
import com.jiawa.lyw.travelogue.application.TravelogueGateway;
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
    TravelogueGateway travelogueGateway(
            @Value("${app.ai.travelogue.dify.base-url:}") String url,
            @Value("${app.ai.travelogue.dify.api-key:}") String key,
            @Value("${app.ai.travelogue.dify.user-hash-key:}") String userHashKey,
            @Value("${app.ai.travelogue.dify.connect-timeout:2s}") Duration connectTimeout,
            @Value("${app.ai.travelogue.dify.read-timeout:45s}") Duration readTimeout,
            @Value("${app.ai.travelogue.dify.max-response-bytes:262144}") int maxBytes,
            ObjectMapper json
    ) {
        if (url.isBlank()) {
            return (actor, input) -> { throw new IllegalStateException("游记生成服务暂未配置"); };
        }
        return new DifyTravelogueGateway(URI.create(url), key, userHashKey, connectTimeout, readTimeout, maxBytes, json);
    }

    @Bean
    TraveloguePostPublisher traveloguePostPublisher(PostMapper posts, PostCategoryService categories,
                                                     ItineraryIdGenerator ids) {
        return new TraveloguePostPublisher(posts, categories, ids::nextId);
    }

    @Bean
    TravelogueApplication travelogueApplication(TravelogueMapper mapper, TravelogueGateway gateway,
            ItineraryOwnershipApplicationService ownership, ItineraryExecutionApplicationService execution,
            TraveloguePostPublisher publisher, ItineraryIdGenerator ids, ObjectMapper json) {
        TravelogueApplication.Source source = (actor, itinerary) -> {
            ownership.requireOwnership(actor, itinerary);
            return execution.comparison(actor, itinerary);
        };
        return new TravelogueApplication(source, new MyBatisTravelogueRepository(mapper), gateway,
                publisher::publish, ids::nextId, json);
    }
}
