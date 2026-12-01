package com.jiawa.lyw.discovery.infrastructure;

import com.fasterxml.jackson.databind.json.JsonMapper;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;

class OpenSearchDeletionTests {
    @Test
    void rejectsOversizedSearchResponse() throws Exception {
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", request -> {
            byte[] bytes = new byte[1024 * 1024 + 1];
            try {
                request.sendResponseHeaders(200, bytes.length);
                request.getResponseBody().write(bytes);
            } finally { request.close(); }
        });
        server.start();
        try {
            var index = new OpenSearchIndex(URI.create("http://127.0.0.1:" + server.getAddress().getPort()),
                    "test-discovery", JsonMapper.builder().build());
            assertThrows(IllegalStateException.class, () -> index.removePost(42));
        } finally { server.stop(0); }
    }

    @Test
    void stalledResponseBodyDoesNotBlockForever() throws Exception {
        var release = new java.util.concurrent.CountDownLatch(1);
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", request -> {
            try {
                request.sendResponseHeaders(200, 100);
                request.getResponseBody().write('{');
                request.getResponseBody().flush();
                release.await();
            } catch (InterruptedException interrupted) { Thread.currentThread().interrupt(); }
            finally { request.close(); }
        });
        server.start();
        var worker = java.util.concurrent.Executors.newSingleThreadExecutor();
        try {
            var index = new OpenSearchIndex(URI.create("http://127.0.0.1:" + server.getAddress().getPort()),
                    "test-discovery", JsonMapper.builder().build());
            var call = worker.submit(() -> assertThrows(IllegalStateException.class, () -> index.removePost(42)));
            call.get(30, java.util.concurrent.TimeUnit.SECONDS);
        } finally { release.countDown(); worker.shutdownNow(); server.stop(0); }
    }

    @Test
    void deletesOnlyWithdrawnPublicationAndItsDestinationsOrDeletedPost() throws Exception {
        var requests = new ArrayList<String>();
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", request -> {
            requests.add(request.getRequestURI() + " " + new String(request.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            byte[] body = "{}".getBytes(StandardCharsets.UTF_8);
            request.sendResponseHeaders(200, body.length);
            request.getResponseBody().write(body);
            request.close();
        });
        server.start();
        try {
            var index = new OpenSearchIndex(URI.create("http://127.0.0.1:" + server.getAddress().getPort()),
                    "test-discovery", JsonMapper.builder().build());
            UUID publicId = UUID.randomUUID();
            index.removeItinerary(publicId);
            index.removePost(42);
            assertTrue(requests.get(0).startsWith("/test-discovery/_delete_by_query?refresh=true"));
            assertTrue(requests.get(0).contains(publicId.toString()));
            assertTrue(requests.get(0).contains("\"destination\""));
            assertTrue(requests.get(0).contains("\"itinerary\""));
            assertTrue(requests.get(1).contains("\"travelogue\""));
            assertTrue(requests.get(1).contains("\"42\""));
            assertThrows(IllegalArgumentException.class, () -> index.removePost(0));
        } finally { server.stop(0); }
    }
}
