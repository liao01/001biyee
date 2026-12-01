package com.jiawa.lyw.discovery.infrastructure;

import com.fasterxml.jackson.databind.json.JsonMapper;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicInteger;
import static org.junit.jupiter.api.Assertions.*;

class OpenSearchSnapshotLimitTests {
    @Test
    void suppliesConfiguredCredentialsToTheSearchService() throws Exception {
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        var authorization = new java.util.concurrent.atomic.AtomicReference<String>();
        server.createContext("/", request -> {
            authorization.set(request.getRequestHeaders().getFirst("Authorization"));
            var body = "{\"pit_id\":\"test-snapshot\"}".getBytes(StandardCharsets.UTF_8);
            request.sendResponseHeaders(200, body.length);
            request.getResponseBody().write(body);
            request.close();
        });
        server.start();
        try {
            var index = new OpenSearchIndex(URI.create("http://127.0.0.1:" + server.getAddress().getPort()),
                    "test-discovery", JsonMapper.builder().build(), "test", "test-pass");
            index.openSnapshot();
            assertEquals("Basic dGVzdDp0ZXN0LXBhc3M=", authorization.get());
        } finally { server.stop(0); }
    }

    @Test
    void refusesCredentialsOverNonLoopbackPlainHttp() {
        assertThrows(IllegalArgumentException.class, () -> new OpenSearchIndex(
                URI.create("http://search.example.test:9200"), "test-discovery", JsonMapper.builder().build(), "test-user", "test-password"));
    }

    @Test
    void oldestAnonymousSnapshotIsEvictedAtCapacity() throws Exception {
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        var sequence = new AtomicInteger();
        var failClose = new java.util.concurrent.atomic.AtomicBoolean(true);
        server.createContext("/", request -> {
            var body = (request.getRequestMethod().equals("POST")
                    ? "{\"pit_id\":\"snapshot-" + sequence.incrementAndGet() + "\"}" : "{}").getBytes(StandardCharsets.UTF_8);
            request.sendResponseHeaders(request.getRequestMethod().equals("DELETE") && failClose.get() ? 503 : 200, body.length);
            request.getResponseBody().write(body);
            request.close();
        });
        server.start();
        try {
            var index = new OpenSearchIndex(URI.create("http://127.0.0.1:" + server.getAddress().getPort()),
                    "test-discovery", JsonMapper.builder().build());
            String first = index.openSnapshot();
            for (int i = 1; i < 64; i++) index.openSnapshot();
            assertThrows(IllegalStateException.class, index::openSnapshot);
            assertThrows(IllegalStateException.class, () -> index.closeSnapshot(first));
            assertThrows(IllegalStateException.class, index::openSnapshot);
            failClose.set(false);
            index.closeSnapshot(first);
            assertNotNull(index.openSnapshot());
            assertNotNull(index.openSnapshot());
            assertThrows(IllegalArgumentException.class, () -> index.search("snapshot-2", "", "itinerary", null, 1));
        } finally { server.stop(0); }
    }
}
