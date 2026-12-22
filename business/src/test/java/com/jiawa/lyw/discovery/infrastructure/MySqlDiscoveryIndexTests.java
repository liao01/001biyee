package com.jiawa.lyw.discovery.infrastructure;

import com.jiawa.lyw.discovery.application.DiscoveryIndex;
import com.jiawa.lyw.discovery.application.PublicPostMatches;
import com.jiawa.lyw.discovery.domain.DiscoveryKind;
import com.jiawa.lyw.itinerary.application.PublicPlanMatches;
import com.jiawa.lyw.travelogue.application.PublishedTravelogueIds;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.stream.LongStream;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class MySqlDiscoveryIndexTests {
    private final PublicPlanMatches plans = mock(PublicPlanMatches.class);
    private final PublishedTravelogueIds links = mock(PublishedTravelogueIds.class);
    private final PublicPostMatches posts = mock(PublicPostMatches.class);
    private final MySqlDiscoveryIndex index = new MySqlDiscoveryIndex(plans, links, posts,
            Clock.fixed(Instant.EPOCH, ZoneOffset.UTC));

    @Test
    void continuesWithinOneItineraryAndPreservesLiteralSearchText() {
        String type = DiscoveryKind.DESTINATION.code();
        var first = new PublicPlanMatches.Match("plan", 0);
        var second = new PublicPlanMatches.Match("plan", 1);
        when(plans.after("杭%_", true, "", -1, 2)).thenReturn(List.of(first, second));
        when(plans.after("杭%_", true, "plan", 0, 2)).thenReturn(List.of(second));
        var page = index.search(index.openSnapshot(), " 杭%_ ", type, null, 1);
        assertEquals("plan-0", page.hits().get(0).id());
        var next = index.search(index.openSnapshot(), "杭%_", type, page.nextSort(), 1);
        assertEquals("plan-1", next.hits().get(0).id());
        assertNull(next.nextSort());
        verifyNoInteractions(links, posts);
    }

    @Test
    void skipsUnmatchedTraveloguesAndResumesFromLastReturnedId() {
        String type = DiscoveryKind.TRAVELOGUE.code();
        var batch = LongStream.rangeClosed(1, 100).boxed().toList();
        when(links.after(0, 100)).thenReturn(batch);
        when(links.after(100, 100)).thenReturn(List.of(101L, 102L));
        when(links.after(101, 100)).thenReturn(List.of(102L));
        when(posts.matching(List.of(101L, 102L), "游记")).thenReturn(List.of(101L, 102L));
        when(posts.matching(List.of(102L), "游记")).thenReturn(List.of(102L));
        var page = index.search(index.openSnapshot(), "游记", type, null, 1);
        assertEquals("101", page.hits().get(0).id());
        var next = index.search(index.openSnapshot(), "游记", type, page.nextSort(), 1);
        assertEquals("102", next.hits().get(0).id());
        assertNull(next.nextSort());
        verifyNoInteractions(plans);
    }

    @Test
    void expiresBeforeReadingMysql() {
        assertThrows(DiscoveryIndex.SnapshotExpired.class,
                () -> index.search("0", "", DiscoveryKind.ITINERARY.code(), null, 20));
        verifyNoInteractions(plans, posts, links);
    }
}
