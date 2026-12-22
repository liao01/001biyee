package com.jiawa.lyw.moderation.infrastructure;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jiawa.lyw.moderation.application.ContentRiskService;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** External classifier sees only content the author proposed to publish. */
public final class HttpContentRiskProvider implements ContentRiskService.Provider {
    private final URI endpoint;
    private final String token;
    private final ObjectMapper json;
    private final ZhipuModeration zhipu;
    private final HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build();

    public HttpContentRiskProvider(URI endpoint, String token, ObjectMapper json) {
        this(endpoint, token, json, null);
    }

    static HttpContentRiskProvider zhipu(String base, String model, String token, ObjectMapper json) {
        if (!(base.equals(ZhipuModeration.BASE) || base.equals(ZhipuModeration.BASE + "/"))
                || token.isBlank() || !model.matches("glm-[a-zA-Z0-9._-]{1,64}"))
            throw new IllegalArgumentException("Invalid Zhipu moderation configuration");
        return new HttpContentRiskProvider(URI.create(ZhipuModeration.BASE + "/chat/completions"),
                token, json, new ZhipuModeration(model, json));
    }

    private HttpContentRiskProvider(URI endpoint, String token, ObjectMapper json, ZhipuModeration zhipu) {
        this.zhipu = zhipu;
        Objects.requireNonNull(endpoint);
        if (endpoint.getHost() == null || endpoint.getUserInfo() != null || endpoint.getFragment() != null
                || !("https".equals(endpoint.getScheme()) || ("http".equals(endpoint.getScheme())
                && List.of("localhost", "127.0.0.1", "::1").contains(endpoint.getHost()))))
            throw new IllegalArgumentException("Invalid moderation endpoint");
        if (token == null || token.chars().anyMatch(Character::isISOControl))
            throw new IllegalArgumentException("Invalid moderation credentials");
        this.endpoint = endpoint;
        this.token = token;
        this.json = Objects.requireNonNull(json);
    }

    @Override
    public ContentRiskService.ProviderResult assess(ContentRiskService.Candidate candidate) {
        try {
            var fields = Map.of("type", candidate.kind().name(), "title", candidate.title(), "content", candidate.content());
            byte[] body = zhipu == null ? json.writeValueAsBytes(fields) : zhipu.request(fields);
            var request = HttpRequest.newBuilder(endpoint).timeout(Duration.ofSeconds(5))
                    .header("Content-Type", "application/json");
            if (!token.isBlank()) request.header("Authorization", "Bearer " + token);
            var pending = client.sendAsync(request.POST(HttpRequest.BodyPublishers.ofByteArray(body)).build(),
                    info -> new LimitedBody());
            HttpResponse<byte[]> response;
            try {
                response = pending.get(5, java.util.concurrent.TimeUnit.SECONDS);
            } catch (java.util.concurrent.TimeoutException error) {
                pending.cancel(true);
                throw new IllegalStateException("Moderation request timed out");
            } catch (InterruptedException error) {
                pending.cancel(true);
                throw error;
            }
            if (response.statusCode() < 200 || response.statusCode() >= 300)
                throw new IllegalStateException("Moderation provider rejected request");
            if (zhipu != null) return zhipu.parse(response.body(), candidate);
            var node = json.readTree(response.body());
            var risk = ContentRiskService.Risk.valueOf(node.path("risk").asText());
            String reason = node.path("reason").asText("");
            String evidence = node.path("evidence").asText("");
            if (reason.length() > 500 || evidence.length() > 2000) throw new IllegalStateException("Invalid moderation response");
            return new ContentRiskService.ProviderResult(risk, reason, evidence);
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Moderation provider unavailable");
        } catch (Exception error) {
            throw new IllegalStateException("Moderation provider unavailable");
        }
    }

    private static final class LimitedBody implements HttpResponse.BodySubscriber<byte[]> {
        private final java.util.concurrent.CompletableFuture<byte[]> result = new java.util.concurrent.CompletableFuture<>();
        private final java.io.ByteArrayOutputStream bytes = new java.io.ByteArrayOutputStream();
        private java.util.concurrent.Flow.Subscription subscription;

        public java.util.concurrent.CompletionStage<byte[]> getBody() { return result; }
        public void onSubscribe(java.util.concurrent.Flow.Subscription value) { subscription = value; value.request(1); }
        public void onNext(List<java.nio.ByteBuffer> buffers) {
            for (var buffer : buffers) {
                if (buffer.remaining() > 8192 - bytes.size()) {
                    subscription.cancel();
                    result.completeExceptionally(new IllegalStateException("Moderation response too large"));
                    return;
                }
                byte[] data = new byte[buffer.remaining()];
                buffer.get(data);
                bytes.writeBytes(data);
            }
            subscription.request(1);
        }
        public void onError(Throwable error) { result.completeExceptionally(error); }
        public void onComplete() { result.complete(bytes.toByteArray()); }
    }
}
