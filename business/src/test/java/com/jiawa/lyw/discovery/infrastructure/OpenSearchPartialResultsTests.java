package com.jiawa.lyw.discovery.infrastructure;

import com.fasterxml.jackson.databind.json.JsonMapper;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import static org.junit.jupiter.api.Assertions.*;

class OpenSearchPartialResultsTests {
    @Test
    void rejectsTimedOutAndFailedShardResponses() throws Exception {
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        var response = new java.util.concurrent.atomic.AtomicReference<>("{\"timed_out\":true,\"_shards\":{\"failed\":0},\"hits\":{\"hits\":[]}}");
        server.createContext("/", request -> {
            String body = request.getRequestURI().getPath().contains("point_in_time") ? "{\"pit_id\":\"pit\"}" : response.get();
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            request.sendResponseHeaders(200, bytes.length);
            request.getResponseBody().write(bytes);
            request.close();
        });
        server.start();
        try {
            var index = new OpenSearchIndex(URI.create("http://127.0.0.1:" + server.getAddress().getPort()), "test-discovery", JsonMapper.builder().build());
            var pit = index.openSnapshot();
            assertThrows(IllegalStateException.class, () -> index.search(pit, "", "itinerary", null, 20));
            response.set("{\"timed_out\":false,\"_shards\":{\"failed\":1},\"hits\":{\"hits\":[]}}");
            assertThrows(IllegalStateException.class, () -> index.search(pit, "", "itinerary", null, 20));
        } finally { server.stop(0); }
    }
}
