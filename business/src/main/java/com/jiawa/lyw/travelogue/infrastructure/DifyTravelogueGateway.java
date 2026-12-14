package com.jiawa.lyw.travelogue.infrastructure;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.jiawa.lyw.operations.application.AiCallMetrics;
import com.jiawa.lyw.travelogue.application.TravelogueGateway;
import com.jiawa.lyw.travelogue.application.TravelogueInput;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.HexFormat;
import java.util.Map;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Flow;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/** Dify receives only a dedicated, caller-reviewed travelogue projection. */
public final class DifyTravelogueGateway implements TravelogueGateway {
    private final URI endpoint;
    private final String key;
    private final byte[] userHashKey;
    private final Duration readTimeout;
    private final int maxResponseBytes;
    private final ObjectMapper json;
    private final HttpClient client;
    private final AiCallMetrics metrics;
    private final AiCallMetrics.Descriptor descriptor;

    public DifyTravelogueGateway(URI baseUrl, String key, String userHashKey, Duration connectTimeout,
                                Duration readTimeout, int maxResponseBytes, ObjectMapper json) {
        this(baseUrl, key, userHashKey, connectTimeout, readTimeout, maxResponseBytes, json, null, null);
    }

    public DifyTravelogueGateway(URI baseUrl, String key, String userHashKey, Duration connectTimeout,
                                Duration readTimeout, int maxResponseBytes, ObjectMapper json,
                                AiCallMetrics metrics, AiCallMetrics.Descriptor descriptor) {
        this.metrics = metrics;
        this.descriptor = descriptor;
        if (baseUrl == null || baseUrl.getHost() == null
                || !("http".equals(baseUrl.getScheme()) || "https".equals(baseUrl.getScheme()))
                || baseUrl.getUserInfo() != null || baseUrl.getQuery() != null || baseUrl.getFragment() != null
                || key == null || key.isBlank() || userHashKey == null || userHashKey.length() < 32
                || connectTimeout == null || connectTimeout.isNegative() || connectTimeout.isZero()
                || readTimeout == null || readTimeout.isNegative() || readTimeout.isZero() || readTimeout.compareTo(Duration.ofSeconds(240)) > 0
                || maxResponseBytes < 1 || json == null) {
            throw new IllegalArgumentException("游记生成服务配置无效");
        }
        this.endpoint = URI.create(baseUrl.toString().replaceAll("/+$", "") + "/v1/workflows/run");
        this.key = key;
        this.userHashKey = userHashKey.getBytes(StandardCharsets.UTF_8);
        this.readTimeout = readTimeout;
        this.maxResponseBytes = maxResponseBytes;
        this.json = json;
        this.client = HttpClient.newBuilder().connectTimeout(connectTimeout)
                .followRedirects(HttpClient.Redirect.NEVER).build();
    }

    @Override
    public Generated generate(long actorMemberId, TravelogueInput input) {
        if (actorMemberId <= 0 || input == null) throw new IllegalArgumentException("游记输入无效");
        try (var call = new AiCallMetrics.Attempt(metrics, descriptor)) {
            String inputJson = json.writeValueAsString(input);
            String body = json.writeValueAsString(Map.of(
                    "inputs", Map.of("travelogue_input_json", inputJson, "contract_version", "travelogue/v1"),
                    "response_mode", "blocking", "user", pseudonym(actorMemberId)
            ));
            var request = HttpRequest.newBuilder(endpoint).timeout(readTimeout)
                    .header("Authorization", "Bearer " + key).header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8)).build();
            var pending = client.sendAsync(request, ignored -> new BoundedBody(maxResponseBytes));
            try {
                var response = pending.get(readTimeout.toMillis(), TimeUnit.MILLISECONDS);
                if (response.statusCode() != 200) throw unavailable();
                JsonNode root = json.readTree(response.body());
                if (root == null) throw unavailable();
                JsonNode data = root.path("data");
                var usage = data.path("usage");
                call.reportCharge(usage.path("total_price").asText(), usage.path("currency").asText());
                JsonNode output = data.path("outputs");
                if (!"succeeded".equals(data.path("status").asText())) throw unavailable();
                String title = required(output, "title", 255);
                String content = required(output, "content", 20000);
                String runId = required(root, "workflow_run_id", 128);
                String model = optional(output, "model_name", 128);
                var result = new Generated(title, content, runId, model);
                call.finish(true);
                return result;
            } catch (InterruptedException exception) {
                pending.cancel(true);
                throw exception;
            } catch (ExecutionException | TimeoutException exception) {
                pending.cancel(true);
                throw unavailable();
            }
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw unavailable();
        } catch (java.io.IOException | java.security.GeneralSecurityException exception) {
            throw unavailable();
        }
    }

    private static final class BoundedBody implements HttpResponse.BodySubscriber<byte[]> {
        private final int limit;
        private final CompletableFuture<byte[]> result = new CompletableFuture<>();
        private final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        private Flow.Subscription subscription;

        BoundedBody(int limit) {
            this.limit = limit;
        }

        @Override public CompletionStage<byte[]> getBody() { return result; }
        @Override public void onSubscribe(Flow.Subscription value) {
            subscription = value;
            value.request(1);
        }
        @Override public void onNext(List<ByteBuffer> buffers) {
            for (ByteBuffer buffer : buffers) {
                if (buffer.remaining() > limit - bytes.size()) {
                    subscription.cancel();
                    result.completeExceptionally(unavailable());
                    return;
                }
                byte[] chunk = new byte[buffer.remaining()];
                buffer.get(chunk);
                bytes.writeBytes(chunk);
            }
            subscription.request(1);
        }
        @Override public void onError(Throwable failure) { result.completeExceptionally(failure); }
        @Override public void onComplete() { result.complete(bytes.toByteArray()); }
    }

    private String pseudonym(long actor) throws java.security.GeneralSecurityException {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(userHashKey, "HmacSHA256"));
        return "travel-" + HexFormat.of().formatHex(
                mac.doFinal(Long.toString(actor).getBytes(StandardCharsets.US_ASCII)), 0, 16);
    }

    private static String required(JsonNode object, String name, int limit) {
        String value = optional(object, name, limit);
        if (value == null || value.isBlank()) throw unavailable();
        return value;
    }

    private static String optional(JsonNode object, String name, int limit) {
        JsonNode value = object.path(name);
        if (value.isMissingNode() || value.isNull()) return null;
        if (!value.isTextual() || value.textValue().length() > limit) throw unavailable();
        return value.textValue();
    }

    private static IllegalStateException unavailable() {
        return new IllegalStateException("游记生成服务暂时不可用");
    }
}
