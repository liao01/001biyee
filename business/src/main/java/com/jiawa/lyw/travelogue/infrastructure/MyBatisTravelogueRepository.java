package com.jiawa.lyw.travelogue.infrastructure;

import com.jiawa.lyw.travelogue.application.TravelogueApplication;
import com.jiawa.lyw.travelogue.application.TravelogueInput;
import com.jiawa.lyw.travelogue.domain.TravelogueDraft;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

final class MyBatisTravelogueRepository implements TravelogueApplication.Repository {
    private final TravelogueMapper mapper;

    MyBatisTravelogueRepository(TravelogueMapper mapper) { this.mapper = mapper; }

    @Override public Optional<TravelogueDraft> find(long id) { return Optional.ofNullable(mapper.find(id)); }
    @Override public List<TravelogueDraft> list(long actor, long itinerary) { return mapper.list(actor, itinerary); }
    @Override public Optional<TravelogueApplication.StoredCommand> command(UUID id) {
        return Optional.ofNullable(mapper.command(id.toString())).filter(row -> row.draftId() != null).map(row -> {
            return new TravelogueApplication.StoredCommand(id, row.actorMemberId(), row.itineraryId(),
                    row.operation(), row.requestHash(), row.draftId(), row.postId());
        });
    }
    @Override public TravelogueApplication.CommandStatus status(UUID id, long actor, long itinerary) {
        var row = mapper.command(id.toString());
        if (row == null || row.actorMemberId() != actor || row.itineraryId() != itinerary)
            return new TravelogueApplication.CommandStatus("missing", null);
        if ("cancel".equals(row.operation())) return new TravelogueApplication.CommandStatus("cancelled", null);
        if (row.draftId() != null) return new TravelogueApplication.CommandStatus("completed", Long.toString(row.draftId()));
        return new TravelogueApplication.CommandStatus(mapper.leaseActive(id.toString()) == 1 ? "pending" : "retryable", null);
    }
    @Override public void cancel(UUID id, long actor, long itinerary) {
        var row = mapper.lockCommand(id.toString());
        if (row == null) { mapper.insertCancellation(id.toString(), actor, itinerary); return; }
        if (row.actorMemberId() != actor || row.itineraryId() != itinerary) throw new IllegalArgumentException("请求不可用");
        if ("cancel".equals(row.operation())) return;
        if (mapper.cancelExpired(id.toString()) != 1) throw new IllegalStateException("请求正在处理或已完成");
    }
    @Override public void claim(TravelogueApplication.StoredCommand command, String token) {
        var row = mapper.lockCommand(command.commandId().toString());
        if (row == null) {
            mapper.reserveGeneration(command.commandId().toString(), command.actor(), command.itinerary(), command.hash(), token);
            return;
        }
        if (row.actorMemberId() != command.actor() || row.itineraryId() != command.itinerary()
                || !row.operation().equals(command.operation()) || !row.requestHash().equals(command.hash()))
            throw new IllegalArgumentException("请求标识已用于其他操作");
        if (mapper.reclaim(command.commandId().toString(), token) != 1) throw new IllegalStateException("游记请求仍在处理");
    }
    @Override public void release(UUID id, String token) { mapper.release(id.toString(), token); }
    @Override public void finishGeneration(TravelogueApplication.StoredCommand command, String token) {
        if (mapper.finishGeneration(command.commandId().toString(), command.draftId(), token) != 1)
            throw new IllegalStateException("游记请求已过期");
    }
    @Override public void reserve(TravelogueApplication.StoredCommand command) {
        mapper.reserve(command.commandId().toString(), command.actor(), command.itinerary(),
                command.operation(), command.hash());
    }
    @Override public Optional<TravelogueApplication.EditResult> editResult(UUID id) {
        var row = mapper.command(id.toString());
        if (row == null || row.resultVersion() == null) return Optional.empty();
        return Optional.of(new TravelogueApplication.EditResult(row.resultTitle(), row.resultContent(), row.resultVersion()));
    }
    @Override public void recordEdit(TravelogueApplication.StoredCommand command, TravelogueDraft draft) {
        if (mapper.finishEdit(command.commandId().toString(), draft.id(), draft.title(), draft.content(), draft.version()) != 1)
            throw new IllegalStateException("游记编辑请求无法完成");
    }
    @Override public void insert(TravelogueDraft draft, List<TravelogueInput.SelectedVisit> selected) {
        mapper.insert(draft);
        selected.forEach(value -> mapper.insertSource(draft.id(), value.visitId(), value.publicDescription()));
    }
    @Override public void replace(TravelogueDraft draft) {
        if (mapper.replace(draft.id(), draft.title(), draft.content(), draft.version(), draft.version() - 1,
                draft.postId()) != 1) throw new IllegalStateException("游记已更新或发布");
    }
    @Override public void record(TravelogueApplication.StoredCommand command) {
        if (mapper.complete(command.commandId().toString(), command.draftId(), command.postId()) != 1)
            throw new IllegalStateException("游记请求无法完成");
    }
}
