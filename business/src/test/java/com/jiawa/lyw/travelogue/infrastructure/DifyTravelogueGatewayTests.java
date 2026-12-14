package com.jiawa.lyw.travelogue.infrastructure;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jiawa.lyw.operations.application.AiCallMetrics;
import com.jiawa.lyw.travelogue.application.TravelogueInput;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;

import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDate;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

class DifyTravelogueGatewayTests {
    @Test
    void generatesDraftFromSafeFactsAndReturnsWorkflowSource() throws Exception {
        AtomicReference<String> received = new AtomicReference<>();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v1/workflows/run", exchange -> {
            received.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            byte[] body = """
                    {"workflow_run_id":"test-run","data":{"status":"succeeded","usage":{"currency":"USD","total_price":"0.025"},"outputs":
                    {"title":"旅行回忆","content":"这一天有一次到访。","model_name":"fixture-model"}}}
                    """.getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.start();
        try {
            var metrics = org.mockito.Mockito.mock(AiCallMetrics.class);
            var descriptor = new AiCallMetrics.Descriptor(AiCallMetrics.Capability.TRAVELOGUE,"writer-v1","journal-v2");
            var gateway = new DifyTravelogueGateway(
                    URI.create("http://127.0.0.1:" + server.getAddress().getPort()),
                    "fixture-key", "01234567890123456789012345678901",
                    Duration.ofSeconds(2), Duration.ofSeconds(3), 65536,
                    new ObjectMapper().findAndRegisterModules(), metrics, descriptor
            );
            var draft = gateway.generate(42, new TravelogueInput(
                    List.of(new TravelogueInput.Day(LocalDate.of(2026, 10, 1), 1, 1))
            ));
            assertEquals("旅行回忆", draft.title());
            org.mockito.Mockito.verify(metrics).record(org.mockito.ArgumentMatchers.eq(descriptor),
                    org.mockito.ArgumentMatchers.anyLong(), org.mockito.ArgumentMatchers.eq(true),
                    org.mockito.ArgumentMatchers.eq(AiCallMetrics.Charge.of("0.025","USD")));
            assertEquals("test-run", draft.runId());
            assertFalse(new ObjectMapper().readTree(received.get()).path("user").asText().equals("42"));
            assertFalse(received.get().contains("fixture-key"));
        } finally {
            server.stop(0);
        }
    }

    @Test
    void timesOutWhileReadingSlowResponseBody() throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v1/workflows/run", exchange -> {
            exchange.sendResponseHeaders(200, 10);
            exchange.getResponseBody().write('x');
            exchange.getResponseBody().flush();
            try { Thread.sleep(2000); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
            exchange.close();
        });
        server.start();
        try {
            var gateway = new DifyTravelogueGateway(URI.create("http://127.0.0.1:" + server.getAddress().getPort()),
                    "fixture-key", "01234567890123456789012345678901", Duration.ofSeconds(1),
                    Duration.ofMillis(250), 1024, new ObjectMapper().findAndRegisterModules());
            org.junit.jupiter.api.Assertions.assertTimeoutPreemptively(Duration.ofMillis(1200), () ->
                    assertThrows(IllegalStateException.class, () -> gateway.generate(42, new TravelogueInput(List.of()))));
        } finally {
            server.stop(0);
        }
    }

    @Test
    void rejectsProviderOutputWithoutSucceededWorkflow() throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v1/workflows/run", exchange -> {
            byte[] body = "{\"data\":{\"status\":\"failed\"}}".getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.start();
        try {
            var gateway = new DifyTravelogueGateway(
                    URI.create("http://127.0.0.1:" + server.getAddress().getPort()),
                    "fixture-key", "01234567890123456789012345678901",
                    Duration.ofSeconds(2), Duration.ofSeconds(3), 65536,
                    new ObjectMapper().findAndRegisterModules()
            );
            assertThrows(IllegalStateException.class, () -> gateway.generate(42, new TravelogueInput(List.of())));
        } finally {
            server.stop(0);
        }
    }
}
