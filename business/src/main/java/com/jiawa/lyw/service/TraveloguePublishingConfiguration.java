package com.jiawa.lyw.service;

import com.jiawa.lyw.itinerary.application.ItineraryIdGenerator;
import com.jiawa.lyw.mapper.PostMapper;
import com.jiawa.lyw.travelogue.application.TravelogueApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Community-side binding for the travelogue publication port. */
@Configuration
public class TraveloguePublishingConfiguration {
    @Bean
    TravelogueApplication.Publisher traveloguePublisher(PostMapper posts, PostCategoryService categories, ItineraryIdGenerator ids) {
        var publisher = new TraveloguePostPublisher(posts, categories, ids::nextId);
        return publisher::publish;
    }
}
