package com.jiawa.lyw.discovery.infrastructure;

import com.fasterxml.jackson.databind.json.JsonMapper;
import com.jiawa.lyw.discovery.domain.PublicSearchDocument;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import static org.junit.jupiter.api.Assertions.*;

class OpenSearchBuildFailureTests {
    @Test
    void failedAliasResponseNeverDeletesGenerationThatBecameActive() throws Exception {
        var generation = new java.util.concurrent.atomic.AtomicReference<String>();
        var switched = new java.util.concurrent.atomic.AtomicBoolean();
        var deleted = new CopyOnWriteArrayList<String>();
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", request -> {
            String path = request.getRequestURI().getPath();
            if (request.getRequestMethod().equals("PUT")) generation.set(path.substring(1));
            if (request.getRequestMethod().equals("DELETE")) deleted.add(path);
            int status = 200;
            if (path.equals("/_aliases")) { switched.set(true); status = 500; }
            String response = path.equals("/_alias/test-discovery") && switched.get()
                    ? "{\"" + generation.get() + "\":{}}" : "{}";
            byte[] bytes = response.getBytes(StandardCharsets.UTF_8);
            request.sendResponseHeaders(status, bytes.length);
            request.getResponseBody().write(bytes);
            request.close();
        });
        server.start();
        try {
            var index = new OpenSearchIndex(URI.create("http://127.0.0.1:" + server.getAddress().getPort()),
                    "test-discovery", JsonMapper.builder().build());
            assertThrows(IllegalStateException.class, () -> index.rebuild(List.of()));
            assertTrue(deleted.isEmpty());
        } finally { server.stop(0); }
    }

    @Test
    void incompleteRefreshOrWithdrawalFailsInsteadOfAcceptingPartialResults() throws Exception {
        var body = new java.util.concurrent.atomic.AtomicReference<>("{}");
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", request -> {
            String path = request.getRequestURI().getPath();
            String response = path.endsWith("/_refresh") || path.endsWith("/_delete_by_query") ? body.get() : "{}";
            byte[] bytes = response.getBytes(StandardCharsets.UTF_8);
            request.sendResponseHeaders(200, bytes.length);
            request.getResponseBody().write(bytes);
            request.close();
        });
        server.start();
        try {
            var index = new OpenSearchIndex(URI.create("http://127.0.0.1:" + server.getAddress().getPort()),
                    "test-discovery", JsonMapper.builder().build());
            for (String partial : List.of("{\"timed_out\":true}", "{\"_shards\":{\"failed\":1}}",
                    "{\"version_conflicts\":1}", "{\"failures\":[{}]}")) {
                body.set(partial);
                assertThrows(IllegalStateException.class, () -> index.rebuild(List.of()));
                assertThrows(IllegalStateException.class, () -> index.removePost(42));
            }
        } finally { server.stop(0); }
    }

    @Test
    void failedWriteDeletesOnlyTheNewNonActiveGenerationAndCanRetry() throws Exception {
        var deleted = new CopyOnWriteArrayList<String>();
        var fail = new java.util.concurrent.atomic.AtomicBoolean(true);
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", request -> {
            String path = request.getRequestURI().getPath();
            if (request.getRequestMethod().equals("DELETE")) deleted.add(path);
            int status = (path.endsWith("/_bulk") || path.contains("/_doc/")) && fail.get() ? 500 : 200;
            String response = path.equals("/_alias/test-discovery") ? "{\"external-index\":{}}" : "{}";
            byte[] bytes = response.getBytes(StandardCharsets.UTF_8);
            request.sendResponseHeaders(status, bytes.length);
            request.getResponseBody().write(bytes);
            request.close();
        });
        server.start();
        try {
            var index = new OpenSearchIndex(URI.create("http://127.0.0.1:" + server.getAddress().getPort()),
                    "test-discovery", JsonMapper.builder().build());
            var documents = List.of(new PublicSearchDocument("travelogue", "42", "测试数据", List.of()));
            assertThrows(IllegalStateException.class, () -> index.rebuild(documents));
            assertEquals(1, deleted.size());
            assertTrue(deleted.get(0).matches("/test-discovery-[a-f0-9]{32}"));
            assertFalse(deleted.contains("/external-index"));
            fail.set(false);
            index.rebuild(documents);
        } finally { server.stop(0); }
    }
}
