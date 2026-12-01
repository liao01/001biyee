package com.jiawa.lyw.discovery.domain;

import com.fasterxml.jackson.databind.json.JsonMapper;
import com.jiawa.lyw.itinerary.application.ItineraryPublicationApplicationService.*;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class PublicSearchDocumentTests {
    @Test
    void itineraryIndexContainsOnlyExplicitlySelectedPublicSearchFields() throws Exception {
        var publicId = UUID.fromString("3ad286fd-4509-40fa-97f9-efc595aa21a1");
        var plan = new PublicPlan("公开旅程", LocalDate.parse("2026-01-01"), LocalDate.parse("2026-01-02"),
                "Asia/Shanghai", "CNY", List.of(new PublicDestination("杭州", "CN", "Asia/Shanghai")), List.of());
        var document = PublicSearchDocument.itinerary(new PublicView(publicId, Instant.parse("2026-01-01T00:00:00Z"), plan));
        var json = JsonMapper.builder().findAndAddModules().build().valueToTree(document);
        assertEquals("公开旅程", json.get("title").asText());
        assertEquals("杭州", json.get("destinations").get(0).asText());
        assertFalse(json.has("baseCurrency"));
        assertFalse(json.has("days"));
        assertFalse(json.has("timeZone"));
        assertFalse(json.has("owner"));
    }
}
