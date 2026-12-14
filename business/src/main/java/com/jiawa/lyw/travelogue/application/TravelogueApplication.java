package com.jiawa.lyw.travelogue.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jiawa.lyw.itineraryexecution.domain.ExecutionComparison;
import com.jiawa.lyw.travelogue.domain.TravelogueDraft;
import com.jiawa.lyw.moderation.application.ContentRiskService;
import com.jiawa.lyw.moderation.application.ModerationPermit;
import com.jiawa.lyw.moderation.application.ModerationReviewService;
import com.jiawa.lyw.moderation.application.ModerationSubmissionService;
import com.jiawa.lyw.moderation.application.ModerationTarget;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Isolation;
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
public class TravelogueApplication implements ModerationTarget {
    private final Source source;
    private final Repository repository;
    private final TravelogueGateway gateway;
    private final Publisher publisher;
    private final LongSupplier ids;
    private final ObjectMapper json;
    private final TransactionOperations transactions;
    private final ModerationSubmissionService moderation;

    public TravelogueApplication(Source source, Repository repository, TravelogueGateway gateway,
                                Publisher publisher, LongSupplier ids, ObjectMapper json) {
        this(source, repository, gateway, publisher, ids, json, TransactionOperations.withoutTransaction(), null);
    }

    public TravelogueApplication(Source source, Repository repository, TravelogueGateway gateway,
                                Publisher publisher, LongSupplier ids, ObjectMapper json, TransactionOperations transactions) {
        this(source, repository, gateway, publisher, ids, json, transactions, null);
    }

    public TravelogueApplication(Source source, Repository repository, TravelogueGateway gateway,
                                Publisher publisher, LongSupplier ids, ObjectMapper json, TransactionOperations transactions,
                                ModerationSubmissionService moderation) {
        this.transactions = transactions;
        this.source = source;
        this.repository = repository;
        this.gateway = gateway;
        this.publisher = publisher;
        this.ids = ids;
        this.json = json;
        this.moderation = moderation;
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
        var result = repository.status(commandId, actor, itinerary);
        if (!"missing".equals(result.state())) return result;
        var pending = reviewSubmission(actor, itinerary, commandId);
        if (pending.isEmpty()) return result;
        var entry = pending.get().reviewCase();
        String draftId = entry.target().substring(entry.target().indexOf(':') + 1);
        return switch (entry.state()) {
            case PENDING -> new CommandStatus("pending", draftId, true, false);
            case RESTRICTED, DELETED -> new CommandStatus("cancelled", draftId, false, true);
            case PASSED, APPROVED -> throw new IllegalStateException("游记发布状态不可用");
        };
    }

    @Transactional
    public CommandStatus cancel(long actor, long itinerary, UUID commandId) {
        if (commandId == null) throw new IllegalArgumentException("请求标识不能为空");
        source.authorize(actor, itinerary);
        if (moderation != null && moderation.find(commandId).isPresent())
            throw new IllegalStateException("游记审核状态已变化，请重新检查");
        repository.cancel(commandId, actor, itinerary);
        return new CommandStatus("cancelled", null);
    }

    private Optional<ModerationSubmissionService.Submission> reviewSubmission(long actor, long itinerary, UUID commandId) {
        if (moderation == null) return Optional.empty();
        return moderation.find(commandId).filter(item -> item.reviewCase().candidate().authorId() == actor
                && item.reviewCase().candidate().kind() == ContentRiskService.Kind.TRAVELOGUE
                && item.reviewCase().target().startsWith(itinerary + ":"));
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

    public record PublishResult(TravelogueDraft draft, UUID reviewId, boolean pendingReview) {
        public Long postId() { return draft.postId(); }
    }

    private record PublicationCommand(long itineraryId, long draftId, long version, boolean confirmed, String category) { }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public PublishResult publish(long actor, long itinerary, long draftId, UUID commandId,
                                 long version, boolean confirmed, String category) {
        source.completed(actor, itinerary);
        if (category == null || category.isBlank()) throw new IllegalArgumentException("请选择帖子分类");
        String hash = hash(List.of(draftId, version, confirmed, category));
        var replay = replay(commandId, actor, itinerary, "publish", hash);
        if (replay.isPresent()) return new PublishResult(requireDraft(replay.get().draftId(), actor, itinerary), commandId, false);
        var draft = requireDraft(draftId, actor, itinerary);
        var publication = draft.preparePublication(actor, version, confirmed);
        publisher.validateCategory(category);
        if (moderation == null) throw new IllegalStateException("内容审核不可用");
        var candidate = new ContentRiskService.Candidate(commandId, actor, ContentRiskService.Kind.TRAVELOGUE,
                publication.title(), publication.content());
        var payload = new PublicationCommand(itinerary, draftId, version, confirmed, category);
        final String serialized;
        try { serialized = json.writeValueAsString(payload); }
        catch (com.fasterxml.jackson.core.JsonProcessingException error) { throw new IllegalArgumentException("审核候选无效"); }
        var entry = new ModerationReviewService.Case(candidate, itinerary + ":" + draftId, version, serialized,
                ModerationReviewService.State.PENDING);
        var submitted = moderation.submit(entry);
        boolean pending = submitted.reviewCase().state() == ModerationReviewService.State.PENDING;
        return new PublishResult(pending ? draft : requireDraft(draftId, actor, itinerary), commandId, pending);
    }

    @Override
    public ContentRiskService.Kind kind() { return ContentRiskService.Kind.TRAVELOGUE; }

    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void apply(ModerationReviewService.Case reviewed, ModerationReviewService.Action action, ModerationPermit permit) {
        permit.require(reviewed, action);
        if (reviewed.candidate().kind() != ContentRiskService.Kind.TRAVELOGUE)
            throw new IllegalArgumentException("审核候选无效");
        try {
            var request = json.readValue(reviewed.candidatePayload(), PublicationCommand.class);
            if (!reviewed.target().equals(request.itineraryId() + ":" + request.draftId())
                    || reviewed.sourceVersion() != request.version()) throw new IllegalArgumentException("审核候选无效");
            boolean approving = action == ModerationReviewService.Action.APPROVE;
            if (!approving && reviewed.state() == ModerationReviewService.State.PENDING) return;
            if (approving) source.completed(reviewed.candidate().authorId(), request.itineraryId());
            String hash = hash(List.of(request.draftId(), request.version(), request.confirmed(), request.category()));
            var publishedCommand = replay(reviewed.candidate().id(), reviewed.candidate().authorId(), request.itineraryId(), "publish", hash);
            // A restricted, never-published candidate must not affect the same draft released by another command.
            if (!approving && publishedCommand.isEmpty()) {
                if (reviewed.state() == ModerationReviewService.State.RESTRICTED) return;
                throw new IllegalStateException("游记发布记录不存在");
            }
            var draft = requireDraft(request.draftId(), reviewed.candidate().authorId(), request.itineraryId());
            if (publishedCommand.isPresent()) {
                var prior = publishedCommand.get();
                if (!request.confirmed() || prior.draftId() != draft.id() || prior.postId() == null
                        || !prior.postId().equals(draft.postId()) || draft.version() != request.version() + 1
                        || !draft.title().equals(reviewed.candidate().title()) || !draft.content().equals(reviewed.candidate().content()))
                    throw new IllegalStateException("公开游记已变更");
                if (!approving) {
                    publisher.moderate(draft.authorId(), prior.postId(), draft.title(), draft.content(), action);
                } else if (reviewed.state().withdrawn()) {
                    publisher.validateCategory(request.category());
                    publisher.restore(draft.authorId(), prior.postId(), request.category(), draft.title(), draft.content(),
                            reviewed.state() == ModerationReviewService.State.DELETED);
                }
                return;
            }
            var publication = draft.preparePublication(reviewed.candidate().authorId(), request.version(), request.confirmed());
            if (!publication.title().equals(reviewed.candidate().title()) || !publication.content().equals(reviewed.candidate().content()))
                throw new IllegalStateException("审核候选已变更");
            publisher.validateCategory(request.category());
            repository.reserve(new StoredCommand(reviewed.candidate().id(), reviewed.candidate().authorId(), request.itineraryId(), "publish", hash, 0, null));
            long postId = publisher.publish(reviewed.candidate().authorId(), request.category(), publication.title(), publication.content());
            var published = new TravelogueDraft(draft.id(), draft.itineraryId(), draft.authorId(), draft.title(),
                    draft.content(), draft.runId(), draft.modelName(), draft.version() + 1, postId);
            repository.replace(published);
            repository.record(new StoredCommand(reviewed.candidate().id(), reviewed.candidate().authorId(), request.itineraryId(), "publish", hash, draft.id(), postId));
        } catch (com.fasterxml.jackson.core.JsonProcessingException error) {
            throw new IllegalArgumentException("审核候选无效");
        }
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
    public record CommandStatus(String state, String draftId, boolean pendingReview, boolean reviewRejected) {
        public CommandStatus(String state, String draftId) { this(state, draftId, false, false); }
    }
    public record EditResult(String title, String content, long version) { }
    public interface Publisher {
        long publish(long actor, String category, String title, String content);
        default void validateCategory(String category) { }
        /** @param deleted 原处置为删除；只从对应的隐藏状态恢复，不改写作者自行删除的游记。 */
        default void restore(long actor, long postId, String category, String title, String content, boolean deleted) {
            throw new IllegalStateException("游记恢复不可用");
        }
        default void moderate(long actor, long postId, String title, String content, ModerationReviewService.Action action) {
            throw new IllegalStateException("游记处置不可用");
        }
    }
    public record StoredCommand(UUID commandId, long actor, long itinerary, String operation,
                                String hash, long draftId, Long postId) { }
}
