package com.jiawa.lyw.moderation.infrastructure;

import com.fasterxml.jackson.databind.json.JsonMapper;
import com.jiawa.lyw.moderation.application.ContentRiskService;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;

import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class HttpContentRiskProviderTests {
    @Test
    void unconfiguredProviderIsUnknownAndRequiresReview() {
        var provider = new ModerationConfiguration().contentRiskProvider("", "", JsonMapper.builder().build());
        var queued = new java.util.ArrayList<ContentRiskService.Assessment>();
        var candidate = new ContentRiskService.Candidate(UUID.randomUUID(), 42,
                ContentRiskService.Kind.COMMENT, "测试", "测试数据");

        var result = new ContentRiskService(provider, queued::add).assess(candidate);

        assertEquals(ContentRiskService.Risk.UNKNOWN, result.risk());
        assertFalse(result.publishable());
        assertEquals(1, queued.size());
    }
    @Test
    void aProviderThatStallsAfterHeadersCannotBlockTheRequestIndefinitely() throws Exception {
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/classify", exchange -> {
            exchange.sendResponseHeaders(200, 0);
            exchange.getResponseBody().write('{');
            exchange.getResponseBody().flush();
            try { Thread.sleep(9000); }
            catch (InterruptedException error) { Thread.currentThread().interrupt(); }
            exchange.close();
        });
        server.start();
        try {
            var provider = new HttpContentRiskProvider(URI.create("http://127.0.0.1:" + server.getAddress().getPort() + "/classify"),
                    "", JsonMapper.builder().build());
            var candidate = new ContentRiskService.Candidate(UUID.randomUUID(), 42,
                    ContentRiskService.Kind.COMMENT, "测试", "测试数据");
            assertTimeoutPreemptively(java.time.Duration.ofSeconds(8),
                    () -> assertThrows(IllegalStateException.class, () -> provider.assess(candidate)));
        } finally {
            server.stop(0);
        }
    }
    @Test
    void rejectsOversizedProviderResponses() throws Exception {
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/classify", exchange -> {
            byte[] response = new byte[8193];
            exchange.sendResponseHeaders(200, response.length);
            exchange.getResponseBody().write(response);
            exchange.close();
        });
        server.start();
        try {
            var provider = new HttpContentRiskProvider(URI.create("http://127.0.0.1:" + server.getAddress().getPort() + "/classify"),
                    "", JsonMapper.builder().build());
            assertThrows(IllegalStateException.class, () -> provider.assess(new ContentRiskService.Candidate(UUID.randomUUID(),
                    42, ContentRiskService.Kind.COMMENT, "测试", "测试数据")));
        } finally {
            server.stop(0);
        }
    }
    @Test
    void doesNotTrustAnErrorResponseEvenWhenItsBodySaysLowRisk() throws Exception {
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/classify", exchange -> {
            byte[] response = "{\"risk\":\"LOW\"}".getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(503, response.length);
            exchange.getResponseBody().write(response);
            exchange.close();
        });
        server.start();
        try {
            var provider = new HttpContentRiskProvider(URI.create("http://127.0.0.1:" + server.getAddress().getPort() + "/classify"),
                    "", JsonMapper.builder().build());
            assertThrows(IllegalStateException.class, () -> provider.assess(new ContentRiskService.Candidate(UUID.randomUUID(),
                    42, ContentRiskService.Kind.COMMENT, "测试", "测试数据")));
        } finally {
            server.stop(0);
        }
    }
    @Test
    void sendsCandidateAndUnderstandsRiskDecision() throws Exception {
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/classify", exchange -> {
            assertEquals("POST", exchange.getRequestMethod());
            String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            assertTrue(body.contains("测试数据"));
            byte[] response = "{\"risk\":\"HIGH\",\"reason\":\"需复核\",\"evidence\":\"测试片段\"}".getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, response.length);
            exchange.getResponseBody().write(response);
            exchange.close();
        });
        server.start();
        try {
            var provider = new HttpContentRiskProvider(URI.create("http://127.0.0.1:" + server.getAddress().getPort() + "/classify"),
                    "", JsonMapper.builder().build());
            var result = provider.assess(new ContentRiskService.Candidate(UUID.randomUUID(), 42,
                    ContentRiskService.Kind.COMMENT, "测试", "测试数据"));
            assertEquals(ContentRiskService.Risk.HIGH, result.risk());
            assertEquals("需复核", result.reason());
            assertEquals("测试片段", result.evidence());
        } finally {
            server.stop(0);
        }
    }
}
