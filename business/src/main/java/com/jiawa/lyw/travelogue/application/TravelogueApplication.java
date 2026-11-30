package com.jiawa.lyw.travelogue.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jiawa.lyw.itineraryexecution.domain.ExecutionComparison;
import com.jiawa.lyw.travelogue.domain.TravelogueDraft;
import org.springframework.transaction.annotation.Transactional;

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

    public TravelogueApplication(Source source, Repository repository, TravelogueGateway gateway,
                                Publisher publisher, LongSupplier ids, ObjectMapper json) {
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
    public TravelogueDraft get(long actor, long itinerary, long draftId) {
        source.completed(actor, itinerary);
        return requireDraft(draftId, actor, itinerary);
    }

    @Transactional
    public TravelogueDraft generate(long actor, long itinerary, UUID commandId,
                                    List<TravelogueInput.SelectedVisit> selected) {
        var comparison = source.completed(actor, itinerary);
        var input = TravelogueInput.reviewed(comparison, selected);
        String hash = hash(selected);
        var replay = replay(commandId, actor, itinerary, "generate", hash);
        if (replay.isPresent()) return requireDraft(replay.get().draftId(), actor, itinerary);
        repository.reserve(new StoredCommand(commandId, actor, itinerary, "generate", hash, 0, null));
        var generated = gateway.generate(actor, input);
        var draft = new TravelogueDraft(ids.getAsLong(), itinerary, actor, generated.title(),
                generated.content(), generated.runId(), generated.modelName(), 1, null);
        repository.insert(draft, List.copyOf(selected));
        repository.record(new StoredCommand(commandId, actor, itinerary, "generate", hash, draft.id(), null));
        return draft;
    }

    @Transactional
    public TravelogueDraft edit(long actor, long itinerary, long draftId, long version, String title, String content) {
        source.completed(actor, itinerary);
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

    public interface Source { ExecutionComparison.Result completed(long actor, long itinerary); }
    public interface Repository {
        Optional<TravelogueDraft> find(long id);
        List<TravelogueDraft> list(long actor, long itinerary);
        Optional<StoredCommand> command(UUID id);
        void reserve(StoredCommand command);
        void insert(TravelogueDraft draft, List<TravelogueInput.SelectedVisit> selected);
        void replace(TravelogueDraft draft);
        void record(StoredCommand command);
    }
    public interface Publisher { long publish(long actor, String category, String title, String content); }
    public record StoredCommand(UUID commandId, long actor, long itinerary, String operation,
                                String hash, long draftId, Long postId) { }
}
