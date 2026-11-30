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
        return Optional.ofNullable(mapper.command(id.toString())).map(row -> {
            if (row.draftId() == null) throw new IllegalStateException("游记请求仍在处理");
            return new TravelogueApplication.StoredCommand(id, row.actorMemberId(), row.itineraryId(),
                    row.operation(), row.requestHash(), row.draftId(), row.postId());
        });
    }
    @Override public void reserve(TravelogueApplication.StoredCommand command) {
        mapper.reserve(command.commandId().toString(), command.actor(), command.itinerary(),
                command.operation(), command.hash());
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
