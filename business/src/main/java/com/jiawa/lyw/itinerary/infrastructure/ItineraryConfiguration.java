package com.jiawa.lyw.itinerary.infrastructure;

import cn.hutool.core.util.IdUtil;
import com.jiawa.lyw.itinerary.application.CollaborativeItineraryAccessPolicy;
import com.jiawa.lyw.itinerary.application.DefaultItineraryApplicationService;
import com.jiawa.lyw.itinerary.application.ItineraryAccessPolicy;
import com.jiawa.lyw.itinerary.application.ItineraryCommandHasher;
import com.jiawa.lyw.itinerary.application.ItineraryIdGenerator;
import com.jiawa.lyw.itinerary.application.ItineraryMemberAccessResolver;
import com.jiawa.lyw.itinerary.application.ItineraryRepository;
import com.jiawa.lyw.itinerary.application.OwnerOnlyItineraryAccessPolicy;
import org.apache.ibatis.annotations.Mapper;
import org.mybatis.spring.annotation.MapperScan;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.ApplicationEventPublisher;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.jiawa.lyw.moderation.application.ModerationSubmissionService;
import com.jiawa.lyw.moderation.application.ModerationPublicationHistory;

import java.time.Clock;

@Configuration
@MapperScan(basePackageClasses = ItineraryMapper.class, annotationClass = Mapper.class)
public class ItineraryConfiguration {
    @Bean
    com.jiawa.lyw.itinerary.application.PublicPlanMatches publicPlanMatches(ItineraryMapper mapper) {
        return mapper::searchPublicPlans;
    }

    @Bean
    ItineraryRepository itineraryRepository(ItineraryMapper mapper) {
        return new MyBatisItineraryRepository(mapper);
    }

    @Bean
    ItineraryAccessPolicy itineraryAccessPolicy(ObjectProvider<ItineraryMemberAccessResolver> resolver) {
        ItineraryMemberAccessResolver memberAccessResolver = resolver.getIfAvailable();
        return memberAccessResolver == null
                ? new OwnerOnlyItineraryAccessPolicy()
                : new CollaborativeItineraryAccessPolicy(memberAccessResolver);
    }

    @Bean
    ItineraryIdGenerator itineraryIdGenerator() {
        return IdUtil::getSnowflakeNextId;
    }

    @Bean
    ItineraryCommandHasher itineraryCommandHasher() {
        return new ItineraryCommandHasher();
    }

    @Bean
    DefaultItineraryApplicationService itineraryApplicationService(
            ItineraryRepository repository,
            ItineraryAccessPolicy accessPolicy,
            ItineraryIdGenerator ids,
            ItineraryCommandHasher hasher,
            Clock clock,
            ApplicationEventPublisher events,
            ObjectProvider<ModerationSubmissionService> moderation,
            ObjectProvider<ObjectMapper> objectMapper,
            ObjectProvider<ModerationPublicationHistory> moderationHistory
    ) {
        return new DefaultItineraryApplicationService(repository, accessPolicy, ids, hasher, clock, events, moderation.getIfAvailable(), objectMapper.getIfAvailable(), moderationHistory.getIfAvailable());
    }
}
