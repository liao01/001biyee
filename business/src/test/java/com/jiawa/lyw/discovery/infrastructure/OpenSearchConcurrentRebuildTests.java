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
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import static org.junit.jupiter.api.Assertions.*;

class OpenSearchConcurrentRebuildTests {
    @Test
    void largeInputIsWrittenInBoundedBatchesWithoutLosingDocuments() throws Exception {
        var sizes = new CopyOnWriteArrayList<Integer>();
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", request -> {
            if (request.getRequestURI().getPath().endsWith("/_bulk")) {
                String content = new String(request.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
                sizes.add(content.lines().toList().size() / 2);
            }
            byte[] response = "{}".getBytes(StandardCharsets.UTF_8);
            request.sendResponseHeaders(200, response.length);
            request.getResponseBody().write(response);
            request.close();
        });
        server.start();
        try {
            var index = new OpenSearchIndex(URI.create("http://127.0.0.1:" + server.getAddress().getPort()),
                    "test-discovery", JsonMapper.builder().build());
            var documents = java.util.stream.IntStream.range(0, 205)
                    .mapToObj(id -> new PublicSearchDocument("travelogue", Integer.toString(id), "测试", List.of())).toList();
            index.rebuild(documents);
            assertEquals(List.of(100, 100, 5), sizes);
        } finally { server.stop(0); }
    }

    @Test
    void withdrawalDuringBuildCompletesPromptlyAndIsReappliedBeforeActivation() throws Exception {
        var entered = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var paths = new CopyOnWriteArrayList<String>();
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        var serverThreads = Executors.newCachedThreadPool();
        server.setExecutor(serverThreads);
        server.createContext("/", request -> {
            String path = request.getRequestURI().getPath();
            paths.add(path);
            try {
                if (path.endsWith("/_bulk")) { entered.countDown(); release.await(); }
                byte[] response = "{}".getBytes(StandardCharsets.UTF_8);
                request.sendResponseHeaders(200, response.length);
                request.getResponseBody().write(response);
            } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
            finally { request.close(); }
        });
        server.start();
        var workers = Executors.newFixedThreadPool(2);
        try {
            var index = new OpenSearchIndex(URI.create("http://127.0.0.1:" + server.getAddress().getPort()),
                    "test-discovery", JsonMapper.builder().build());
            var building = workers.submit(() -> index.rebuild(List.of(new PublicSearchDocument("travelogue", "42", "测试", List.of()))));
            assertTrue(entered.await(5, TimeUnit.SECONDS));
            workers.submit(() -> index.removePost(42)).get(5, TimeUnit.SECONDS);
            release.countDown();
            building.get(5, TimeUnit.SECONDS);
            int activation = paths.indexOf("/_aliases");
            assertTrue(paths.subList(0, activation).stream().anyMatch(path -> path.matches("/test-discovery-[a-f0-9]{32}/_delete_by_query")),
                    "withdrawal must be replayed against the new generation before activation");
        } finally { release.countDown(); workers.shutdownNow(); server.stop(0); serverThreads.shutdownNow(); }
    }
}
