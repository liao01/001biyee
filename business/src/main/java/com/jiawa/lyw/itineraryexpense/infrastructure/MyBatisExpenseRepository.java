package com.jiawa.lyw.itineraryexpense.infrastructure;

import com.jiawa.lyw.itineraryexpense.application.ExpenseRepository;
import com.jiawa.lyw.itineraryexpense.domain.ExpenseModels.Entry;
import com.jiawa.lyw.itineraryexpense.domain.ExpenseModels.Share;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

final class MyBatisExpenseRepository implements ExpenseRepository {
    private final ExpenseMapper mapper;

    MyBatisExpenseRepository(ExpenseMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public List<Entry> visibleActive(long itineraryId, long actorMemberId) {
        return hydrate(mapper.visibleActive(itineraryId, actorMemberId));
    }

    @Override
    public List<Entry> payerHistory(long itineraryId, long actorMemberId) {
        return hydrate(mapper.payerHistory(itineraryId, actorMemberId));
    }

    @Override
    public Optional<Entry> byId(long itineraryId, long expenseId) {
        return Optional.ofNullable(mapper.byId(itineraryId, expenseId))
                .map(row -> hydrate(List.of(row)).get(0));
    }

    @Override
    public Optional<StoredCommand> byCommand(UUID commandId) {
        return Optional.ofNullable(mapper.byCommand(commandId.toString()));
    }

    @Override
    public void reserve(UUID commandId, long itineraryId, long actorMemberId, String operation, String hash, Instant now) {
        mapper.reserve(commandId.toString(), itineraryId, actorMemberId, operation, hash, now);
    }

    @Override
    public void insert(Entry entry) {
        mapper.insert(entry);
        if (!entry.shares().isEmpty()) {
            mapper.insertShares(entry.id(), entry.shares());
        }
    }

    @Override
    public boolean isCorrected(long expenseId) {
        return mapper.isCorrected(expenseId);
    }

    @Override
    public void complete(UUID commandId, long expenseId) {
        mapper.complete(commandId.toString(), expenseId);
    }

    private List<Entry> hydrate(List<ExpenseMapper.EntryRow> rows) {
        if (rows.isEmpty()) {
            return List.of();
        }
        var shares = new HashMap<Long, List<Share>>();
        var ids = rows.stream().filter(row -> row.visibility() == com.jiawa.lyw.itineraryexpense.domain.ExpenseModels.Visibility.SHARED)
                .map(ExpenseMapper.EntryRow::id).toList();
        for (int offset = 0; offset < ids.size(); offset += 500) {
            for (var share : mapper.shares(ids.subList(offset, Math.min(offset + 500, ids.size())))) {
                shares.computeIfAbsent(share.expenseId(), ignored -> new ArrayList<>())
                        .add(new Share(share.memberId(), share.shareAmount()));
            }
        }
        return rows.stream().map(row -> new Entry(row.id(), row.itineraryId(), row.replacesExpenseId(),
                row.expenseType(), row.category(), row.visibility(), row.description(), row.amount(),
                row.currency(), row.paidByMemberId(), row.createdAt(),
                shares.getOrDefault(row.id(), List.of()))).toList();
    }
}
