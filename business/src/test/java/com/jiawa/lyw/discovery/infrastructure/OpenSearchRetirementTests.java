package com.jiawa.lyw.discovery.infrastructure;

import com.fasterxml.jackson.databind.json.JsonMapper;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.*;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import static org.junit.jupiter.api.Assertions.*;

class OpenSearchRetirementTests {
    @Test
    void restartedProcessKeepsRetiredGenerationsForSnapshotLifetimeThenDeletesOnlyOwnedRetiredIndex() throws Exception {
        var deleted = new ArrayList<String>();
        var aliasUpdate = new AtomicReference<String>();
        String old = "test-discovery-" + "1".repeat(32);
        String active = "test-discovery-" + "2".repeat(32);
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", request -> {
            String path = request.getRequestURI().getPath();
            if (request.getRequestMethod().equals("DELETE")) deleted.add(path);
            if (path.equals("/_aliases")) aliasUpdate.set(new String(request.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            String response = path.equals("/_alias/test-discovery-retired") ? "{\"" + old + "\":{},\"unrelated-index\":{}}"
                    : path.equals("/_alias/test-discovery") ? "{\"" + active + "\":{}}" : "{}";
            var body = response.getBytes(StandardCharsets.UTF_8);
            request.sendResponseHeaders(200, body.length);
            request.getResponseBody().write(body);
            request.close();
        });
        server.start();
        try {
            var now = new AtomicReference<>(Instant.parse("2026-01-01T00:00:00Z"));
            Clock clock = new Clock() {
                public ZoneId getZone() { return ZoneOffset.UTC; }
                public Clock withZone(ZoneId zone) { return this; }
                public Instant instant() { return now.get(); }
            };
            var index = new OpenSearchIndex(URI.create("http://127.0.0.1:" + server.getAddress().getPort()),
                    "test-discovery", JsonMapper.builder().build(), "", "", clock);
            index.rebuild(List.of());
            assertTrue(deleted.isEmpty());
            var actions = JsonMapper.builder().build().readTree(aliasUpdate.get()).path("actions");
            assertTrue(actions.toString().contains("\"alias\":\"test-discovery-retired\""));
            assertTrue(actions.toString().contains("\"index\":\"" + active + "\""));
            now.set(now.get().plus(Duration.ofMinutes(4)));
            index.rebuild(List.of());
            assertEquals(List.of("/" + old), deleted);
        } finally { server.stop(0); }
    }
}
