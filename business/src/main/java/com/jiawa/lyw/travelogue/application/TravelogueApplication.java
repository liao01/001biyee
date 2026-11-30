package com.jiawa.lyw.travelogue.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jiawa.lyw.itineraryexecution.domain.ExecutionComparison;
import com.jiawa.lyw.travelogue.domain.TravelogueDraft;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.support.TransactionOperations;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.LongSupplier;

/** Coordinates the private draft lifecycle. Source must lock and authorize the completed itinerary. */
public class TravelogueApplication {
    private final Source source;
    private final Repository repository;
    private final TravelogueGateway gateway;
    private final Publisher publisher;
    private final LongSupplier ids;
    private final ObjectMapper json;
    private final TransactionOperations transactions;

    public TravelogueApplication(Source source, Repository repository, TravelogueGateway gateway,
                                Publisher publisher, LongSupplier ids, ObjectMapper json) {
        this(source, repository, gateway, publisher, ids, json, TransactionOperations.withoutTransaction());
    }

    public TravelogueApplication(Source source, Repository repository, TravelogueGateway gateway,
                                Publisher publisher, LongSupplier ids, ObjectMapper json, TransactionOperations transactions) {
        this.transactions = transactions;
        this.source = source;
        this.repository = repository;
        this.gateway = gateway;
        this.publisher = publisher;
        this.ids = ids;
        this.json = json;
    }

    @Transactional
    public List<TravelogueDraft> list(long actor, long itinerary) {
        source.completed(actor, itinerary);
        return repository.list(actor, itinerary);
    }

    @Transactional
    public CommandStatus status(long actor, long itinerary, UUID commandId) {
        if (commandId == null) throw new IllegalArgumentException("请求标识不能为空");
        source.authorize(actor, itinerary);
        return repository.status(commandId, actor, itinerary);
    }

    @Transactional
    public CommandStatus cancel(long actor, long itinerary, UUID commandId) {
        if (commandId == null) throw new IllegalArgumentException("请求标识不能为空");
        source.authorize(actor, itinerary);
        repository.cancel(commandId, actor, itinerary);
        return new CommandStatus("cancelled", null);
    }

    @Transactional
    public TravelogueDraft get(long actor, long itinerary, long draftId) {
        source.completed(actor, itinerary);
        return requireDraft(draftId, actor, itinerary);
    }

    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public TravelogueDraft generate(long actor, long itinerary, UUID commandId,
                                    List<TravelogueInput.SelectedVisit> selected) {
        if (commandId == null) throw new IllegalArgumentException("请求标识不能为空");
        String hash = hash(selected);
        String token = UUID.randomUUID().toString();
        var prepared = transactions.execute(status -> {
            var comparison = source.completed(actor, itinerary);
            long version = source.version(actor, itinerary);
            var input = TravelogueInput.reviewed(comparison, selected);
            var replay = replay(commandId, actor, itinerary, "generate", hash);
            if (replay.isPresent()) return new Generation(input, version, requireDraft(replay.get().draftId(), actor, itinerary));
            repository.claim(new StoredCommand(commandId, actor, itinerary, "generate", hash, 0, null), token);
            return new Generation(input, version, null);
        });
        if (prepared.replay() != null) return prepared.replay();
        try {
            var generated = gateway.generate(actor, prepared.input());
            return transactions.execute(status -> {
                source.completed(actor, itinerary);
                if (source.version(actor, itinerary) != prepared.version()) throw new IllegalStateException("行程已更新，请重试");
                var draft = new TravelogueDraft(ids.getAsLong(), itinerary, actor, generated.title(),
                        generated.content(), generated.runId(), generated.modelName(), 1, null);
                repository.insert(draft, List.copyOf(selected));
                repository.finishGeneration(new StoredCommand(commandId, actor, itinerary, "generate", hash, draft.id(), null), token);
                return draft;
            });
        } catch (RuntimeException failure) {
            transactions.executeWithoutResult(status -> repository.release(commandId, token));
            throw failure;
        }
    }

    private record Generation(TravelogueInput input, long version, TravelogueDraft replay) { }

    @Transactional
    public TravelogueDraft edit(long actor, long itinerary, long draftId, UUID commandId, long version, String title, String content) {
        source.completed(actor, itinerary);
        if (commandId == null || title == null || content == null) throw new IllegalArgumentException("游记请求无效");
        String hash = hash(List.of(draftId, version, title, content));
        var replay = replay(commandId, actor, itinerary, "edit", hash);
        if (replay.isPresent()) {
            var original = requireDraft(replay.get().draftId(), actor, itinerary);
            var result = repository.editResult(commandId).orElseThrow(() -> new IllegalStateException("游记编辑结果不可用"));
            return new TravelogueDraft(original.id(), original.itineraryId(), original.authorId(), result.title(), result.content(),
                    original.runId(), original.modelName(), result.version(), null);
        }
        repository.reserve(new StoredCommand(commandId, actor, itinerary, "edit", hash, 0, null));
        var draft = requireDraft(draftId, actor, itinerary);
        if (draft.version() != version || draft.postId() != null) {
            throw new IllegalStateException("游记已更新或发布");
        }
        if (title == null || title.isBlank() || title.length() > 255 || content == null
                || content.isBlank() || content.length() > 20000) {
            throw new IllegalArgumentException("游记内容无效");
        }
        var edited = new TravelogueDraft(draft.id(), draft.itineraryId(), draft.authorId(), title, content,
                draft.runId(), draft.modelName(), draft.version() + 1, null);
        repository.replace(edited);
        repository.recordEdit(new StoredCommand(commandId, actor, itinerary, "edit", hash, draft.id(), null), edited);
        return edited;
    }

    @Transactional
    public TravelogueDraft publish(long actor, long itinerary, long draftId, UUID commandId,
                                   long version, boolean confirmed, String category) {
        source.completed(actor, itinerary);
        if (category == null || category.isBlank()) throw new IllegalArgumentException("请选择帖子分类");
        String hash = hash(List.of(draftId, version, confirmed, category));
        var replay = replay(commandId, actor, itinerary, "publish", hash);
        if (replay.isPresent()) return requireDraft(replay.get().draftId(), actor, itinerary);
        repository.reserve(new StoredCommand(commandId, actor, itinerary, "publish", hash, 0, null));
        var draft = requireDraft(draftId, actor, itinerary);
        var publication = draft.preparePublication(actor, version, confirmed);
        long postId = publisher.publish(actor, category, publication.title(), publication.content());
        var published = new TravelogueDraft(draft.id(), draft.itineraryId(), draft.authorId(), draft.title(),
                draft.content(), draft.runId(), draft.modelName(), draft.version() + 1, postId);
        repository.replace(published);
        repository.record(new StoredCommand(commandId, actor, itinerary, "publish", hash, draft.id(), postId));
        return published;
    }

    private TravelogueDraft requireDraft(long id, long actor, long itinerary) {
        var draft = repository.find(id).orElseThrow(() -> new IllegalArgumentException("游记不存在"));
        if (draft.authorId() != actor || draft.itineraryId() != itinerary) {
            throw new IllegalArgumentException("游记不可用");
        }
        return draft;
    }

    private Optional<StoredCommand> replay(UUID id, long actor, long itinerary, String operation, String hash) {
        if (id == null) throw new IllegalArgumentException("请求标识不能为空");
        var existing = repository.command(id);
        existing.ifPresent(command -> {
            if (command.actor() != actor || command.itinerary() != itinerary
                    || !command.operation().equals(operation) || !command.hash().equals(hash)) {
                throw new IllegalArgumentException("请求标识已用于其他操作");
            }
        });
        return existing;
    }

    private String hash(Object value) {
        try {
            byte[] bytes = json.writeValueAsString(value).getBytes(StandardCharsets.UTF_8);
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException | com.fasterxml.jackson.core.JsonProcessingException e) {
            throw new IllegalStateException("无法验证请求", e);
        }
    }

    public interface Source {
        ExecutionComparison.Result completed(long actor, long itinerary);
        default long version(long actor, long itinerary) { return 0; }
        default void authorize(long actor, long itinerary) { completed(actor, itinerary); }
    }
    public interface Repository {
        Optional<TravelogueDraft> find(long id);
        List<TravelogueDraft> list(long actor, long itinerary);
        Optional<StoredCommand> command(UUID id);
        void reserve(StoredCommand command);
        default void claim(StoredCommand command, String token) { reserve(command); }
        default void release(UUID id, String token) { }
        default void finishGeneration(StoredCommand command, String token) { record(command); }
        default void recordEdit(StoredCommand command, TravelogueDraft draft) { record(command); }
        default Optional<EditResult> editResult(UUID id) { return Optional.empty(); }
        default CommandStatus status(UUID id, long actor, long itinerary) { return new CommandStatus("missing", null); }
        default void cancel(UUID id, long actor, long itinerary) { throw new UnsupportedOperationException(); }
        void insert(TravelogueDraft draft, List<TravelogueInput.SelectedVisit> selected);
        void replace(TravelogueDraft draft);
        void record(StoredCommand command);
    }
    public record CommandStatus(String state, String draftId) { }
    public record EditResult(String title, String content, long version) { }
    public interface Publisher { long publish(long actor, String category, String title, String content); }
    public record StoredCommand(UUID commandId, long actor, long itinerary, String operation,
                                String hash, long draftId, Long postId) { }
}
