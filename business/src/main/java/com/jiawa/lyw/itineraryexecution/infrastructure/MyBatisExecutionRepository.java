package com.jiawa.lyw.itineraryexecution.infrastructure;

import com.jiawa.lyw.itineraryexecution.application.ExecutionRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public class MyBatisExecutionRepository implements ExecutionRepository {
    private final ExecutionMapper mapper;

    public MyBatisExecutionRepository(ExecutionMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public Optional<Visit> byCommand(UUID commandId) {
        return Optional.ofNullable(mapper.byCommand(commandId.toString())).map(this::visit);
    }

    @Override
    public List<Visit> byItinerary(long itineraryId) {
        return mapper.byItinerary(itineraryId).stream().map(this::visit).toList();
    }

    @Override
    public void insert(Visit visit) {
        mapper.insert(new ExecutionMapper.Row(visit.id(), visit.itineraryId(), visit.actorMemberId(),
                visit.commandId().toString(), visit.requestHash(), visit.plannedItemId(), visit.placeName(),
                visit.experience(), visit.visitedAt(), visit.expenseId()));
    }

    private Visit visit(ExecutionMapper.Row row) {
        return new Visit(row.id(), row.itineraryId(), row.actorMemberId(), UUID.fromString(row.commandId()),
                row.requestHash(), row.plannedItemId(), row.placeName(), row.experience(), row.visitedAt(),
                row.expenseId());
    }
}
