package com.jiawa.lyw.travelogue.application;

import com.jiawa.lyw.itineraryexecution.domain.ExecutionComparison;
import com.jiawa.lyw.travelogue.domain.TravelogueDraft;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class TravelogueApplicationTests {
    @Test
    void reservesCommandBeforeCallingGenerator() {
        var drafts = new Drafts();
        UUID id = UUID.randomUUID();
        var service = new TravelogueApplication(new Source(), drafts, (actor, input) -> {
            assertEquals("generate", drafts.commands.get(id).operation());
            return new TravelogueGateway.Generated("标题", "内容", "run", "model");
        }, new Posts(), new AtomicLong(100)::incrementAndGet, new com.fasterxml.jackson.databind.ObjectMapper());
        service.generate(42, 10, id, List.of(new TravelogueInput.SelectedVisit(77, "漫步公园")));
    }

    @Test
    void generatedDraftRequiresReviewAndReplayDoesNotCreateAnotherPost() {
        var source = new Source();
        var drafts = new Drafts();
        var posts = new Posts();
        var entries = new HashMap<UUID, com.jiawa.lyw.moderation.application.ModerationSubmissionService.Submission>();
        var reviewRepository = new com.jiawa.lyw.moderation.application.ModerationSubmissionService.Repository() {
            public Optional<com.jiawa.lyw.moderation.application.ModerationSubmissionService.Submission> find(UUID id) { return Optional.ofNullable(entries.get(id)); }
            public void insert(com.jiawa.lyw.moderation.application.ModerationSubmissionService.Submission item) {
                entries.put(item.reviewCase().candidate().id(), item);
            }
        };
        var application = new java.util.concurrent.atomic.AtomicReference<TravelogueApplication>();
        var moderation = new com.jiawa.lyw.moderation.application.ModerationSubmissionService(reviewRepository,
                candidate -> new com.jiawa.lyw.moderation.application.ContentRiskService.ProviderResult(
                        com.jiawa.lyw.moderation.application.ContentRiskService.Risk.LOW, "", ""),
                (reviewed, action, permit) -> application.get().apply(reviewed, action, permit), java.time.Clock.systemUTC());
        var service = new TravelogueApplication(source, drafts,
                (actor, input) -> new TravelogueGateway.Generated("旅行", "实际体验", "test-run", "fixture"),
                posts, new AtomicLong(100)::incrementAndGet, new com.fasterxml.jackson.databind.ObjectMapper(),
                org.springframework.transaction.support.TransactionOperations.withoutTransaction(), moderation);
        application.set(service);
        UUID generateId = UUID.randomUUID();
        var selections = List.of(new TravelogueInput.SelectedVisit(77, "漫步公园"));
        var draft = service.generate(42, 10, generateId, selections);
        assertEquals(selections, drafts.sources.get(draft.id()));
        assertEquals(draft.id(), service.generate(42, 10, generateId, selections).id());
        assertEquals(0, posts.posts.size());
        var edited = service.edit(42, 10, draft.id(), UUID.randomUUID(), 1, "旅行编辑", "亲自审阅的内容");
        assertEquals(2, edited.version());
        assertThrows(IllegalStateException.class, () -> service.edit(42, 10, draft.id(), UUID.randomUUID(), 1, "旧版本", "内容"));
        assertThrows(IllegalArgumentException.class,
                () -> service.publish(42, 10, draft.id(), UUID.randomUUID(), 2, false, "FOOD"));
        UUID publishId = UUID.randomUUID();
        var published = service.publish(42, 10, draft.id(), publishId, 2, true, "FOOD");
        assertEquals(published.postId(), service.publish(42, 10, draft.id(), publishId, 2, true, "FOOD").postId());
        assertEquals(1, posts.posts.size());
        assertEquals("旅行编辑亲自审阅的内容", posts.posts.get(published.postId()));
        assertThrows(IllegalStateException.class,
                () -> service.publish(42, 10, draft.id(), UUID.randomUUID(), 2, true, "FOOD"));
    }

    static final class Source implements TravelogueApplication.Source {
        @Override public ExecutionComparison.Result completed(long actor, long itinerary) {
            if (actor != 42 || itinerary != 10) throw new IllegalArgumentException("行程不可用");
            var visit = new ExecutionComparison.LocalVisit(77, null, "隐私地点", "隐私经历",
                    Instant.parse("2026-10-01T02:00:00Z"), LocalDate.parse("2026-10-01"),
                    LocalTime.of(10, 0), null, null);
            return new ExecutionComparison.Result(List.of(), List.of(visit), BigDecimal.ZERO, Map.of());
        }
    }

    static final class Drafts implements TravelogueApplication.Repository {
        final Map<Long, TravelogueDraft> entries = new HashMap<>();
        final Map<UUID, TravelogueApplication.StoredCommand> commands = new HashMap<>();
        final Map<Long, List<TravelogueInput.SelectedVisit>> sources = new HashMap<>();
        @Override public Optional<TravelogueDraft> find(long id) { return Optional.ofNullable(entries.get(id)); }
        @Override public List<TravelogueDraft> list(long actor, long itinerary) {
            return entries.values().stream().filter(draft -> draft.authorId() == actor && draft.itineraryId() == itinerary).toList();
        }
        @Override public Optional<TravelogueApplication.StoredCommand> command(UUID id) { return Optional.ofNullable(commands.get(id)); }
        @Override public void insert(TravelogueDraft draft, List<TravelogueInput.SelectedVisit> selected) {
            entries.put(draft.id(), draft); sources.put(draft.id(), List.copyOf(selected));
        }
        @Override public void replace(TravelogueDraft draft) { entries.put(draft.id(), draft); }
        @Override public void record(TravelogueApplication.StoredCommand command) { commands.put(command.commandId(), command); }
        @Override public void reserve(TravelogueApplication.StoredCommand command) {
            if (commands.putIfAbsent(command.commandId(), command) != null) throw new IllegalStateException();
        }
    }

    static final class Posts implements TravelogueApplication.Publisher {
        final Map<Long, String> posts = new HashMap<>();
        @Override public long publish(long actor, String category, String title, String content) {
            long id = 900 + posts.size();
            posts.put(id, title + content);
            return id;
        }
    }
}
