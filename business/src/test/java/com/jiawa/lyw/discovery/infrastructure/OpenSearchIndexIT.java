package com.jiawa.lyw.discovery.infrastructure;

import com.fasterxml.jackson.databind.json.JsonMapper;
import com.jiawa.lyw.discovery.domain.PublicSearchDocument;
import org.junit.jupiter.api.Test;

import java.net.URI;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

class OpenSearchIndexIT {
    @Test
    void rebuildAndSnapshotPaginationUseOnlyTheIsolatedIndex() throws Exception {
        String endpoint = System.getenv("LYW_OPENSEARCH_TEST_URL");
        assumeTrue(endpoint != null && endpoint.matches("http://(127\\.0\\.0\\.1|localhost):[0-9]+"));
        String alias = "lyw-issue26-test-" + UUID.randomUUID().toString().replace("-", "");
        var index = new OpenSearchIndex(URI.create(endpoint), alias, JsonMapper.builder().findAndAddModules().build());
        var snapshots = new java.util.ArrayList<String>();
        try {
            index.rebuild(List.of(new PublicSearchDocument("itinerary", "a", "杭州旅行", List.of("杭州")),
                    new PublicSearchDocument("itinerary", "b", "杭州漫步", List.of("杭州"))));
            var pit = index.openSnapshot();
            snapshots.add(pit);
            var first = index.search(pit, "杭州", "itinerary", null, 1);
            assertEquals("a", first.hits().get(0).id());
            index.rebuild(List.of(new PublicSearchDocument("itinerary", "c", "杭州新旅行", List.of("杭州"))));
            var second = index.search(pit, "杭州", "itinerary", first.nextSort(), 1);
            assertEquals("b", second.hits().get(0).id());
            var current = index.openSnapshot();
            snapshots.add(current);
            assertTrue(index.search(current, "不存在的地点", "itinerary", null, 10).hits().isEmpty());
            index.closeSnapshot(current);
            snapshots.remove(current);
            String currentIndex = index.createdIndexes().get(index.createdIndexes().size() - 1);
            var delete = java.net.http.HttpRequest.newBuilder(URI.create(endpoint + "/" + currentIndex)).DELETE().build();
            assertEquals(200, java.net.http.HttpClient.newHttpClient().send(delete, java.net.http.HttpResponse.BodyHandlers.discarding()).statusCode());
            index.rebuild(List.of(new PublicSearchDocument("travelogue", "42", "游记", List.of(), "测试数据：游记正文")));
            var recovered = index.openSnapshot();
            snapshots.add(recovered);
            assertEquals("42", index.search(recovered, "游记正文", "travelogue", null, 10).hits().get(0).id());
            index.removePost(42);
            var afterDeletion = index.openSnapshot();
            snapshots.add(afterDeletion);
            assertTrue(index.search(afterDeletion, "游记正文", "travelogue", null, 10).hits().isEmpty());
            UUID withdrawn = UUID.randomUUID();
            index.rebuild(List.of(new PublicSearchDocument("itinerary", withdrawn.toString(), "测试行程", List.of()),
                    new PublicSearchDocument("destination", withdrawn + "-0", "测试目的地", List.of())));
            index.removeItinerary(withdrawn);
            var afterWithdrawal = index.openSnapshot();
            snapshots.add(afterWithdrawal);
            assertTrue(index.search(afterWithdrawal, "", "itinerary", null, 10).hits().isEmpty());
            assertTrue(index.search(afterWithdrawal, "", "destination", null, 10).hits().isEmpty());
        } finally {
            for (String snapshot : snapshots) index.closeSnapshot(snapshot);
            for (String name : index.createdIndexes()) {
                var request = java.net.http.HttpRequest.newBuilder(URI.create(endpoint + "/" + name)).DELETE().build();
                var response = java.net.http.HttpClient.newHttpClient().send(request, java.net.http.HttpResponse.BodyHandlers.discarding());
                assertTrue(response.statusCode() == 200 || response.statusCode() == 404);
            }
        }
    }
}
