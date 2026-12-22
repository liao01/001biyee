package com.jiawa.lyw.discovery.infrastructure;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jiawa.lyw.discovery.application.DiscoveryRebuild;
import com.jiawa.lyw.discovery.application.DiscoveryIndex;
import com.jiawa.lyw.discovery.application.PublicPostMatches;
import com.jiawa.lyw.itinerary.application.PublicPlanMatches;
import com.jiawa.lyw.discovery.application.DiscoverySearch;
import com.jiawa.lyw.discovery.application.DiscoveryVisibility;
import com.jiawa.lyw.discovery.application.TravelogueVisibility;
import com.jiawa.lyw.itinerary.application.ItineraryPublicationApplicationService;
import com.jiawa.lyw.discovery.application.PublicPostTexts;
import com.jiawa.lyw.travelogue.application.PublishedTravelogueIds;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

import java.net.URI;

@Configuration
@EnableScheduling
@ConditionalOnProperty(name = "app.discovery.enabled", havingValue = "true")
public class DiscoveryConfiguration {
    @Bean
    @ConditionalOnProperty(name = "app.discovery.engine", havingValue = "mysql")
    DiscoveryIndex mysqlDiscoveryIndex(PublicPlanMatches plans, PublishedTravelogueIds links, PublicPostMatches posts) {
        return new MySqlDiscoveryIndex(plans, links, posts, java.time.Clock.systemUTC());
    }

    @Bean
    @ConditionalOnProperty(name = "app.discovery.engine", havingValue = "opensearch", matchIfMissing = true)
    OpenSearchIndex discoveryIndex(@Value("${app.discovery.url}") URI url,
                                   @Value("${app.discovery.index-alias:travel-discovery}") String alias,
                                   @Value("${app.discovery.username:}") String username,
                                   @Value("${app.discovery.password:}") String password,
                                   ObjectMapper json) {
        return new OpenSearchIndex(url, alias, json, username, password);
    }

    @Bean
    DiscoverySearch discoverySearch(DiscoveryIndex index, ItineraryPublicationApplicationService publications,
                                     PublishedTravelogueIds travelogues, PublicPostTexts posts, ObjectMapper json) {
        return new DiscoverySearch(index, new DiscoveryVisibility(publications), new TravelogueVisibility(travelogues, posts), json);
    }

    @Bean
    @ConditionalOnProperty(name = "app.discovery.engine", havingValue = "opensearch", matchIfMissing = true)
    DiscoveryRebuild discoveryRebuild(OpenSearchIndex index, ItineraryPublicationApplicationService publications,
                                      PublishedTravelogueIds travelogues, PublicPostTexts posts) {
        return DiscoveryRebuild.batching(publications, travelogues, posts, index::rebuildBatches, index::removeItinerary, index::removePost);
    }

    @Bean
    @ConditionalOnProperty(name = "app.discovery.engine", havingValue = "opensearch", matchIfMissing = true)
    DiscoverySync discoverySync(DiscoveryRebuild rebuild, com.jiawa.lyw.operations.application.OperationsTasks tasks,
                                @Value("${app.discovery.sync-delay-ms:300000}") long delayMillis) {
        if (delayMillis < 60000) throw new IllegalArgumentException("Discovery sync interval must be at least one minute");
        return new DiscoverySync(rebuild, tasks);
    }
}
