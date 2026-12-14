package com.jiawa.lyw.recommendation.infrastructure;

import com.jiawa.lyw.discovery.domain.DiscoveryKind;
import com.jiawa.lyw.itinerary.application.ItineraryPublicationApplicationService;
import com.jiawa.lyw.itinerary.application.ItineraryPublicationApplicationService.PublicDestination;
import com.jiawa.lyw.itinerary.application.ItineraryPublicationApplicationService.PublicPlan;
import com.jiawa.lyw.itinerary.application.ItineraryPublicationApplicationService.PublicView;
import com.jiawa.lyw.recommendation.domain.ColdStartRanker.Candidate;
import com.jiawa.lyw.recommendation.application.RecommendablePosts;
import com.jiawa.lyw.recommendation.application.CommunityPostSignals;
import com.jiawa.lyw.travelogue.application.PublishedTravelogueIds;
import org.junit.jupiter.api.Test;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class PublicRecommendationSourceTests {
    @Test
    void anUnavailableInteractionStoreDoesNotHidePublicCandidatesOrOtherSignals() {
        var publications = mock(ItineraryPublicationApplicationService.class);
        var links = mock(PublishedTravelogueIds.class);
        var posts = mock(RecommendablePosts.class);
        var signals = mock(CommunityPostSignals.class);
        var now = Instant.parse("2026-12-12T00:00:00Z");
        when(signals.viewed(eq(28L), any(), eq(now))).thenReturn(List.of(new CommunityPostSignals.CategoryActivity("FOOD", now)));
        var unavailable = new org.springframework.dao.DataAccessResourceFailureException("测试数据");
        when(signals.interacted(anyLong(), any(), any(), any())).thenThrow(unavailable);
        when(signals.popularity(anyList())).thenThrow(unavailable);
        var member = new CurrentMemberHistory(signals, publications, (id, after, through) -> List.of());
        var history = member.signals(28, now);
        assertEquals(1, history.size());
        assertEquals("FOOD", history.get(0).term());
        when(links.after(0, 100)).thenReturn(List.of(27L));
        when(links.linked(List.of(27L))).thenReturn(List.of(27L));
        when(posts.find(List.of(27L))).thenReturn(List.of(new RecommendablePosts.RecommendablePost(27, "旅行", "正文", "FOOD")));
        var source = new PublicRecommendationSource(publications, links, posts, signals);
        var candidates = new java.util.ArrayList<Candidate>();
        source.forEach(candidates::add);
        assertEquals(1, candidates.size());
        assertNull(candidates.get(0).popularity());
        assertEquals(candidates, source.current(candidates));
    }

    @Test
    void currentRechecksUniquePublicationsInOneBatchAndDropsWithdrawnItems() {
        var publications = mock(ItineraryPublicationApplicationService.class);
        var links = mock(PublishedTravelogueIds.class);
        var posts = mock(RecommendablePosts.class);
        var signals = mock(CommunityPostSignals.class);
        var first = UUID.fromString("00000000-0000-0000-0000-000000000001");
        var withdrawn = UUID.fromString("00000000-0000-0000-0000-000000000002");
        var plan = new PublicPlan("测试数据-杭州", LocalDate.parse("2026-12-01"), LocalDate.parse("2026-12-02"),
                "Asia/Shanghai", "CNY", List.of(new PublicDestination("杭州", "CN", "Asia/Shanghai")), List.of());
        when(publications.findPublicViews(anyList())).thenReturn(List.of(new PublicView(first, Instant.EPOCH, plan)));
        when(links.linked(anyList())).thenReturn(List.of());
        when(posts.find(anyList())).thenReturn(List.of());
        when(signals.popularity(anyList())).thenReturn(java.util.Map.of());
        var source = new PublicRecommendationSource(publications, links, posts, signals);
        var candidates = List.of(
                new Candidate(DiscoveryKind.ITINERARY.code(), first.toString(), "旧标题", Set.of(), Set.of(), 0, null),
                new Candidate(DiscoveryKind.DESTINATION.code(), first + "-0", "旧地点", Set.of(), Set.of(), 0, null),
                new Candidate(DiscoveryKind.ITINERARY.code(), withdrawn.toString(), "已撤回", Set.of(), Set.of(), 0, null));
        var current = source.current(candidates);
        assertEquals(List.of("测试数据-杭州", "杭州"), current.stream().map(Candidate::title).toList());
        verify(publications).findPublicViews(List.of(first, withdrawn));
        verify(publications, never()).findPublicView(any());
    }
}
