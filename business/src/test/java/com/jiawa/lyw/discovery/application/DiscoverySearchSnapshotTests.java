package com.jiawa.lyw.discovery.application;

import com.fasterxml.jackson.databind.json.JsonMapper;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class DiscoverySearchSnapshotTests {
    @Test
    void cursorIsAnAuthenticatedCapabilityAndExplicitCloseReleasesOnlyValidSnapshot() {
        var index = new DiscoveryIndex() {
            boolean closed;
            public String openSnapshot() { return "private-snapshot-id"; }
            public void closeSnapshot(String snapshot) { assertEquals("private-snapshot-id", snapshot); closed = true; }
            public CandidatePage search(String snapshot, String keyword, String type, List<String> after, int size) {
                return new CandidatePage(List.of(), List.of("itinerary", "42"));
            }
        };
        var visibility = mock(DiscoveryVisibility.class);
        when(visibility.currentItineraries(anyList())).thenReturn(List.of());
        var service = new DiscoverySearch(index, visibility, null, JsonMapper.builder().build());
        String cursor = service.search("itinerary", "", null, 20).nextCursor();
        assertFalse(new String(java.util.Base64.getUrlDecoder().decode(cursor), java.nio.charset.StandardCharsets.ISO_8859_1).contains("private-snapshot-id"));
        byte[] corrupted = java.util.Base64.getUrlDecoder().decode(cursor);
        corrupted[corrupted.length - 1] ^= 1;
        assertThrows(IllegalArgumentException.class, () -> service.closeCursor(java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(corrupted)));
        assertFalse(index.closed);
        service.closeCursor(cursor);
        assertTrue(index.closed);
    }

    @Test
    void noFurtherCandidateClosesSnapshotEvenWhenPageIsFull() {
        var index = new DiscoveryIndex() {
            boolean closed;
            public String openSnapshot() { return "snapshot"; }
            public void closeSnapshot(String snapshot) { closed = true; }
            public CandidatePage search(String snapshot, String keyword, String type, List<String> after, int size) {
                return new CandidatePage(List.of(new com.jiawa.lyw.discovery.domain.PublicSearchDocument("itinerary", "1", "x", List.of())), null);
            }
        };
        var visibility = mock(DiscoveryVisibility.class);
        when(visibility.currentItineraries(anyList())).thenReturn(List.of());
        var result = new DiscoverySearch(index, visibility, null, JsonMapper.builder().build()).search("itinerary", "", null, 1);
        assertNull(result.nextCursor());
        assertTrue(index.closed);
    }
    @Test
    void searchFailureClosesOpenedSnapshot() {
        var index = new DiscoveryIndex() {
            boolean closed;
            public String openSnapshot() { return "snapshot"; }
            public void closeSnapshot(String snapshot) { closed = true; }
            public CandidatePage search(String snapshot, String keyword, String type, List<String> after, int size) {
                throw new IllegalStateException("unavailable");
            }
        };
        var service = new DiscoverySearch(index, null, null, JsonMapper.builder().build());
        assertThrows(IllegalStateException.class, () -> service.search("itinerary", "", null, 20));
        assertTrue(index.closed);
    }
}
