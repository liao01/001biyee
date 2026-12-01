package com.jiawa.lyw.discovery.infrastructure;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.jiawa.lyw.discovery.domain.PublicSearchDocument;
import com.jiawa.lyw.discovery.domain.DiscoveryKind;
import com.jiawa.lyw.discovery.application.DiscoveryIndex;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** OpenSearch is a disposable projection; none of these methods mutate MySQL. */
public final class OpenSearchIndex implements DiscoveryIndex {
    private final URI endpoint;
    private final String alias;
    private final String authorization;
    private final java.time.Clock clock;
    private final ObjectMapper json;
    private final HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build();
    private final List<String> created = new ArrayList<>();
    private final java.util.concurrent.atomic.AtomicBoolean rebuilding = new java.util.concurrent.atomic.AtomicBoolean();
    private final Object mutationLock = new Object();
    private final List<List<Object>> pendingWithdrawals = new ArrayList<>();
    private final Map<String, java.time.Instant> retiredObserved = new java.util.HashMap<>();
    private final Map<String, java.time.Instant> snapshots = new java.util.LinkedHashMap<>();

    public OpenSearchIndex(URI endpoint, String alias, ObjectMapper json) {
        this(endpoint, alias, json, "", "");
    }

    public OpenSearchIndex(URI endpoint, String alias, ObjectMapper json, String username, String password) {
        this(endpoint, alias, json, username, password, java.time.Clock.systemUTC());
    }

    OpenSearchIndex(URI endpoint, String alias, ObjectMapper json, String username, String password, java.time.Clock clock) {
        if (!("http".equals(endpoint.getScheme()) || "https".equals(endpoint.getScheme()))
                || endpoint.getHost() == null || endpoint.getUserInfo() != null
                || endpoint.getQuery() != null || endpoint.getFragment() != null
                || (endpoint.getPath() != null && !endpoint.getPath().isEmpty() && !"/".equals(endpoint.getPath()))
                || !alias.matches("[a-z][a-z0-9-]{0,95}")) throw new IllegalArgumentException("Invalid search configuration");
        if (username == null || password == null || username.isBlank() != password.isBlank()
                || username.contains(":") || username.chars().anyMatch(Character::isISOControl)
                || password.chars().anyMatch(Character::isISOControl)) throw new IllegalArgumentException("Invalid search credentials");
        if (!username.isBlank() && !"https".equals(endpoint.getScheme())
                && !List.of("localhost", "127.0.0.1", "::1").contains(endpoint.getHost()))
            throw new IllegalArgumentException("Search credentials require TLS or loopback");
        this.endpoint = endpoint;
        this.alias = alias;
        this.json = json;
        this.clock = java.util.Objects.requireNonNull(clock);
        this.authorization = username.isBlank() ? null : "Basic " + java.util.Base64.getEncoder().encodeToString(
                (username + ":" + password).getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }

    public void rebuild(List<PublicSearchDocument> documents) {
        rebuildBatches(write -> write.accept(documents));
    }

    /** Build one generation at a time without blocking searches or committed withdrawals. */
    public void rebuildBatches(java.util.function.Consumer<java.util.function.Consumer<List<PublicSearchDocument>>> source) {
        synchronized (mutationLock) {
            if (!rebuilding.compareAndSet(false, true)) throw new IllegalStateException("Discovery rebuild already running");
            pendingWithdrawals.clear();
        }
        String name = alias + "-" + UUID.randomUUID().toString().replace("-", "");
        boolean switched = false;
        try {
            removeExpiredGeneratedIndexes();
            created.add(name);
            call("PUT", "/" + name, Map.of("mappings", Map.of("dynamic", "strict", "properties", Map.of(
                    "type", Map.of("type", "keyword"), "id", Map.of("type", "keyword"),
                    "title", Map.of("type", "text"), "destinations", Map.of("type", "text"),
                    "content", Map.of("type", "text"), "sourceTitle", Map.of("type", "text")))));
            source.accept(documents -> writeBatch(name, documents));
            ensureComplete(call("POST", "/" + name + "/_refresh", Map.of()));
            synchronized (mutationLock) {
                for (var clauses : pendingWithdrawals) deleteMatching(name, clauses);
                var previous = callAllow404("GET", "/_alias/" + alias, null);
                List<Object> actions = new ArrayList<>();
                previous.fieldNames().forEachRemaining(old -> {
                    actions.add(Map.of("remove", Map.of("index", old, "alias", alias)));
                    if (isOwnedGeneration(old)) actions.add(Map.of("add", Map.of("index", old, "alias", retiredAlias())));
                });
                actions.add(Map.of("add", Map.of("index", name, "alias", alias)));
                call("POST", "/_aliases", Map.of("actions", actions));
                switched = true;
            }
        } finally {
            if (!switched) {
                try {
                    // A timed-out alias switch may have succeeded; never delete an active generation.
                    if (!callAllow404("GET", "/_alias/" + alias, null).has(name)) callAllow404("DELETE", "/" + name, null);
                } catch (RuntimeException ignored) {
                    org.slf4j.LoggerFactory.getLogger(OpenSearchIndex.class).warn("Could not safely clean failed discovery generation");
                }
            }
            synchronized (mutationLock) {
                pendingWithdrawals.clear();
                rebuilding.set(false);
            }
        }
    }

    private void writeBatch(String name, List<PublicSearchDocument> documents) {
        if (documents.isEmpty()) return;
        if (documents.size() > 100) {
            for (int start = 0; start < documents.size(); start += 100)
                writeBatch(name, documents.subList(start, Math.min(start + 100, documents.size())));
            return;
        }
        var lines = new StringBuilder();
        for (PublicSearchDocument document : documents) {
            if (!document.type().matches("[a-z]+") || !document.id().matches("[a-zA-Z0-9-]+"))
                throw new IllegalArgumentException("Invalid search document identity");
            try {
                lines.append(json.writeValueAsString(Map.of("index", Map.of("_index", name, "_id", document.type() + ":" + document.id())))).append('\n');
                lines.append(json.writeValueAsString(document)).append('\n');
            } catch (IOException error) { throw new IllegalStateException("Cannot encode search document", error); }
        }
        var response = executeRaw("POST", "/" + name + "/_bulk", lines.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8), "application/x-ndjson", false);
        if (response.path("errors").asBoolean(false)) throw new IllegalStateException("Search bulk indexing failed");
    }

    public void removeItinerary(UUID publicId) {
        String id = java.util.Objects.requireNonNull(publicId).toString();
        deleteMatching(List.of(
                Map.of("bool", Map.of("filter", List.of(Map.of("term", Map.of("type", DiscoveryKind.ITINERARY.code())), Map.of("term", Map.of("id", id))))),
                Map.of("bool", Map.of("filter", List.of(Map.of("term", Map.of("type", DiscoveryKind.DESTINATION.code())), Map.of("prefix", Map.of("id", id + "-")))))));
    }

    public void removePost(long postId) {
        if (postId <= 0) throw new IllegalArgumentException("Invalid post id");
        deleteMatching(List.of(Map.of("bool", Map.of("filter", List.of(
                Map.of("term", Map.of("type", DiscoveryKind.TRAVELOGUE.code())), Map.of("term", Map.of("id", Long.toString(postId))))))));
    }

    private void deleteMatching(List<Object> clauses) {
        synchronized (mutationLock) {
            if (rebuilding.get()) pendingWithdrawals.add(clauses);
            deleteMatching(alias, clauses);
        }
    }

    private void deleteMatching(String target, List<Object> clauses) {
        ensureComplete(callAllow404("POST", "/" + target + "/_delete_by_query?refresh=true&conflicts=proceed",
                Map.of("query", Map.of("bool", Map.of("should", clauses, "minimum_should_match", 1)))));
    }

    private void ensureComplete(JsonNode response) {
        if (response.path("timed_out").asBoolean(false) || response.path("_shards").path("failed").asInt(0) > 0
                || response.path("version_conflicts").asLong(0) > 0 || response.path("failures").size() > 0)
            throw new IllegalStateException("Search operation was incomplete");
    }

    public synchronized String openSnapshot() {
        var now = clock.instant();
        snapshots.entrySet().removeIf(entry -> !entry.getValue().isAfter(now));
        if (snapshots.size() >= 64) closeSnapshot(snapshots.keySet().iterator().next());
        String pit = call("POST", "/" + alias + "/_search/point_in_time?keep_alive=2m", Map.of()).path("pit_id").asText();
        if (pit.isBlank()) throw new IllegalStateException("Search service returned no snapshot");
        snapshots.put(pit, now.plus(Duration.ofMinutes(2)));
        return pit;
    }

    public synchronized void closeSnapshot(String pit) {
        if (pit == null || pit.isBlank() || pit.length() > 16384) throw new IllegalArgumentException("Invalid search snapshot");
        if (snapshots.containsKey(pit)) {
            call("DELETE", "/_search/point_in_time", Map.of("pit_id", List.of(pit)));
            snapshots.remove(pit);
        }
    }

    public CandidatePage search(String pit, String keyword, String type, List<String> after, int size) {
        if (pit == null || pit.isBlank() || pit.length() > 16384 || size < 1 || size > 100
                || keyword == null || keyword.length() > 200 || type == null || !type.matches("[a-z]+")
                || (after != null && after.size() != 2)) throw new IllegalArgumentException("Invalid search request");
        synchronized (this) {
            if (!snapshots.containsKey(pit) || !snapshots.get(pit).isAfter(clock.instant()))
                throw new DiscoveryIndex.SnapshotExpired();
        }
        var filters = new ArrayList<Object>();
        filters.add(Map.of("term", Map.of("type", type)));
        Object text = keyword.isBlank() ? Map.of("match_all", Map.of())
                : Map.of("multi_match", Map.of("query", keyword, "fields", List.of("title", "destinations", "content")));
        var request = new java.util.LinkedHashMap<String, Object>();
        request.put("pit", Map.of("id", pit));
        request.put("_source", List.of("type", "id", "title", "destinations", "sourceTitle"));
        request.put("size", size + 1);
        request.put("query", Map.of("bool", Map.of("must", text, "filter", filters)));
        request.put("sort", List.of(Map.of("type", "asc"), Map.of("id", "asc")));
        if (after != null) request.put("search_after", after);
        var response = call("POST", "/_search", request);
        if (response.path("timed_out").asBoolean(false) || response.path("_shards").path("failed").asInt(0) > 0)
            throw new IllegalStateException("Search service returned incomplete results");
        var hits = new ArrayList<PublicSearchDocument>();
        List<String> last = null;
        boolean hasMore = false;
        for (JsonNode hit : response.path("hits").path("hits")) {
            if (hits.size() == size) { hasMore = true; break; }
            hits.add(json.convertValue(hit.path("_source"), PublicSearchDocument.class));
            last = List.of(hit.path("sort").get(0).asText(), hit.path("sort").get(1).asText());
        }
        return new CandidatePage(List.copyOf(hits), hasMore ? last : null);
    }

    List<String> createdIndexes() { return List.copyOf(created); }

    private void removeExpiredGeneratedIndexes() {
        var active = callAllow404("GET", "/_alias/" + alias, null);
        var retired = callAllow404("GET", "/_alias/" + retiredAlias(), null);
        var now = clock.instant();
        var cutoff = now.minus(Duration.ofMinutes(3));
        retiredObserved.keySet().removeIf(name -> !retired.has(name) || active.has(name));
        var names = retired.fieldNames();
        while (names.hasNext()) {
            String name = names.next();
            if (!isOwnedGeneration(name) || active.has(name)) continue;
            var firstSeen = retiredObserved.putIfAbsent(name, now);
            if (firstSeen != null && firstSeen.isBefore(cutoff)) {
                callAllow404("DELETE", "/" + name, null);
                retiredObserved.remove(name);
            }
        }
    }

    private String retiredAlias() { return alias + "-retired"; }
    private boolean isOwnedGeneration(String name) {
        return name.matches(java.util.regex.Pattern.quote(alias) + "-[0-9a-f]{32}");
    }

    private JsonNode call(String method, String path, Object body) { return execute(method, path, body, false); }
    private JsonNode callAllow404(String method, String path, Object body) { return execute(method, path, body, true); }

    private JsonNode execute(String method, String path, Object body, boolean allow404) {
        try {
            byte[] data = body == null ? new byte[0] : json.writeValueAsBytes(body);
            return executeRaw(method, path, data, "application/json", allow404);
        } catch (IOException error) {
            throw new IllegalStateException("Cannot encode search request", error);
        }
    }

    private JsonNode executeRaw(String method, String path, byte[] data, String contentType, boolean allow404) {
        try {
            var builder = HttpRequest.newBuilder(endpoint.resolve(path)).timeout(Duration.ofSeconds(15))
                    .header("Content-Type", contentType);
            if (authorization != null) builder.header("Authorization", authorization);
            var request = builder
                    .method(method, data.length == 0 ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofByteArray(data))
                    .build();
            var pending = client.sendAsync(request, info -> new LimitedBodySubscriber());
            java.net.http.HttpResponse<byte[]> response;
            try {
                response = pending.get(15, java.util.concurrent.TimeUnit.SECONDS);
            } catch (java.util.concurrent.TimeoutException error) {
                pending.cancel(true);
                throw new IllegalStateException("Search request timed out", error);
            } catch (java.util.concurrent.ExecutionException error) {
                throw new IllegalStateException("Search service unavailable", error);
            } catch (InterruptedException error) {
                pending.cancel(true);
                throw error;
            }
            byte[] result = response.body();
            if (allow404 && response.statusCode() == 404) return json.createObjectNode();
            if (response.statusCode() < 200 || response.statusCode() >= 300)
                throw new IllegalStateException("Search service request failed: " + response.statusCode());
            return result.length == 0 ? json.createObjectNode() : json.readTree(result);
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Search request interrupted", error);
        } catch (IOException error) {
            throw new IllegalStateException("Search service unavailable", error);
        }
    }

    private static final class LimitedBodySubscriber implements HttpResponse.BodySubscriber<byte[]> {
        private static final int MAX_BYTES = 1024 * 1024;
        private final java.util.concurrent.CompletableFuture<byte[]> result = new java.util.concurrent.CompletableFuture<>();
        private final java.io.ByteArrayOutputStream output = new java.io.ByteArrayOutputStream();
        private java.util.concurrent.Flow.Subscription subscription;

        public java.util.concurrent.CompletionStage<byte[]> getBody() { return result; }
        public void onSubscribe(java.util.concurrent.Flow.Subscription subscription) {
            this.subscription = subscription;
            subscription.request(1);
        }
        public void onNext(List<java.nio.ByteBuffer> buffers) {
            for (var buffer : buffers) {
                if (buffer.remaining() > MAX_BYTES - output.size()) {
                    subscription.cancel();
                    result.completeExceptionally(new IOException("Search response too large"));
                    return;
                }
                byte[] bytes = new byte[buffer.remaining()];
                buffer.get(bytes);
                output.writeBytes(bytes);
            }
            subscription.request(1);
        }
        public void onError(Throwable error) { result.completeExceptionally(error); }
        public void onComplete() { result.complete(output.toByteArray()); }
    }
}
