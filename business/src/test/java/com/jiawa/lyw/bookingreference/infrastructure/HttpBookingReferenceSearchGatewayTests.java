package com.jiawa.lyw.bookingreference.infrastructure;

import com.jiawa.lyw.bookingreference.domain.BookingReferenceModels;
import com.jiawa.lyw.bookingreference.domain.ProviderUnavailableException;
import com.jiawa.lyw.config.BookingReferenceProperties;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDate;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class HttpBookingReferenceSearchGatewayTests {
    private HttpServer server;
    private AtomicReference<String> requestBody;

    @BeforeEach
    void startServer() throws IOException {
        requestBody = new AtomicReference<>();
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.start();
    }

    @AfterEach
    void stopServer() {
        server.stop(0);
    }

    @Test
    void sendsOnlyTheNormalizedSearchContractAndMapsAConfiguredSource() {
        server.createContext("/v1/booking-references/search", exchange -> {
            requestBody.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            respond(exchange, 200, """
                    {"items":[{"type":"HOTEL","title":"西湖畔酒店","summary":"双床房",
                    "placeName":"杭州西湖区","startAt":"2026-09-20T06:00:00Z",
                    "endAt":"2026-09-21T04:00:00Z","sourceUpdatedAt":"2026-09-12T00:00:00Z",
                    "referencePrice":688.00,"currency":"CNY",
                    "externalUrl":"https://provider.example.test/hotel/1"}]}""");
        });

        List<BookingReferenceModels.CandidateDraft> candidates = gateway().search(query());

        assertEquals(1, candidates.size());
        assertEquals("测试供应商", candidates.get(0).sourceName());
        assertEquals(BookingReferenceModels.SourceKind.EXTERNAL, candidates.get(0).sourceKind());
        assertTrue(requestBody.get().contains("\"destination\":\"杭州\""));
        assertTrue(!requestBody.get().contains("targetDayId"));
    }

    @Test
    void mapsInvalidProviderPayloadToTheSafeUnavailableSignal() {
        server.createContext("/v1/booking-references/search", exchange -> respond(exchange, 200, "{\"items\":{}}"));

        assertThrows(ProviderUnavailableException.class, () -> gateway().search(query()));
    }

    private HttpBookingReferenceSearchGateway gateway() {
        return new HttpBookingReferenceSearchGateway(new BookingReferenceProperties(
                java.net.URI.create("http://127.0.0.1:" + server.getAddress().getPort()),
                "t".repeat(32), "测试供应商", "k".repeat(32),
                Duration.ofSeconds(1), Duration.ofSeconds(3), Duration.ofMinutes(5), Duration.ofMinutes(30),
                262_144, 20
        ));
    }

    private BookingReferenceModels.SearchQuery query() {
        return new BookingReferenceModels.SearchQuery(
                BookingReferenceModels.ReferenceType.HOTEL, 30L, null, "杭州",
                LocalDate.of(2026, 9, 20), LocalDate.of(2026, 9, 21), 10
        );
    }

    private void respond(HttpExchange exchange, int status, String body) throws IOException {
        byte[] value = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json");
        exchange.sendResponseHeaders(status, value.length);
        exchange.getResponseBody().write(value);
        exchange.close();
    }
}
