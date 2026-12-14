package com.jiawa.lyw.service;

import com.jiawa.lyw.itinerary.application.ItineraryIdGenerator;
import com.jiawa.lyw.mapper.PostMapper;
import com.jiawa.lyw.mapper.PostMapperCust;
import com.jiawa.lyw.moderation.application.ModerationReviewService;
import org.springframework.context.ApplicationEventPublisher;
import com.jiawa.lyw.travelogue.application.TravelogueApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Community-side binding for the travelogue publication port. */
@Configuration
public class TraveloguePublishingConfiguration {
    @Bean
    TravelogueApplication.Publisher traveloguePublisher(PostMapper posts, PostMapperCust customPosts,
            PostCategoryService categories, ItineraryIdGenerator ids, ApplicationEventPublisher events) {
        var publisher = new TraveloguePostPublisher(posts, categories, ids::nextId, customPosts, events);
        return new TravelogueApplication.Publisher() {
            public long publish(long actor, String category, String title, String content) {
                return publisher.publish(actor, category, title, content);
            }
            public void validateCategory(String category) { publisher.validateCategory(category); }
            public void restore(long actor, long postId, String category, String title, String content, boolean deleted) {
                publisher.restore(actor, postId, category, title, content, deleted);
            }
            public void moderate(long actor, long postId, String title, String content, ModerationReviewService.Action action) {
                publisher.moderate(actor, postId, title, content, action);
            }
        };
    }
}
