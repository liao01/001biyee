package com.jiawa.lyw.itineraryexecution.application;

import com.jiawa.lyw.itinerary.application.ItineraryApplicationService;
import com.jiawa.lyw.itinerary.application.ItineraryFinancialAccessApplicationService;
import com.jiawa.lyw.itinerary.application.ItineraryIdGenerator;
import com.jiawa.lyw.itinerary.domain.ItineraryModels;
import com.jiawa.lyw.itinerary.domain.ItineraryStatus;
import com.jiawa.lyw.itineraryexpense.application.ItineraryExpenseApplicationService;
import com.jiawa.lyw.itineraryexecution.domain.ExecutionComparison;
import com.jiawa.lyw.itineraryexecution.domain.ExecutionRecord;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Objects;
import java.util.stream.Collectors;

public class DefaultItineraryExecutionApplicationService implements ItineraryExecutionApplicationService {
    private final ItineraryApplicationService itineraries;
    private final ItineraryFinancialAccessApplicationService access;
    private final ItineraryExpenseApplicationService expenses;
    private final ExecutionRepository repository;
    private final ItineraryIdGenerator ids;
    private final com.fasterxml.jackson.databind.ObjectMapper json;
    private final java.time.Clock clock;

    public DefaultItineraryExecutionApplicationService(ItineraryApplicationService itineraries,
            ItineraryFinancialAccessApplicationService access, ItineraryExpenseApplicationService expenses,
            ExecutionRepository repository, ItineraryIdGenerator ids, com.fasterxml.jackson.databind.ObjectMapper json,
            java.time.Clock clock) {
        this.itineraries = itineraries;
        this.access = access;
        this.expenses = expenses;
        this.repository = repository;
        this.ids = ids;
        this.json = json;
        this.clock = clock;
    }

    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public WriteResult create(long actor, long itineraryId, ExecutionCommand command) {
        Objects.requireNonNull(command);
        var context = access.requireExpenseWrite(actor, itineraryId);
        String hash = hash(command);
        var existing = repository.byCommand(command.commandId());
        if (existing.isPresent()) {
            var prior = existing.get();
            if (prior.actorMemberId() != actor || prior.itineraryId() != itineraryId || !prior.requestHash().equals(hash)) {
                throw new IllegalStateException("执行命令已被其他请求使用");
            }
            return new WriteResult(prior.id(), true);
        }
        ExecutionRecord.requireInProgress(context.status());
        var snapshot = itineraries.get(actor, itineraryId);
        if (command.plannedItemId() != null && snapshot.days().stream().flatMap(day -> day.items().stream())
                .noneMatch(item -> !item.deleted() && item.id() == command.plannedItemId())) {
            throw new IllegalArgumentException("计划安排不存在");
        }
        Long expenseId = null;
        if (command.expense() != null) {
            var expense = expenses.create(actor, itineraryId, command.expense());
            if (expense.replayed()) throw new IllegalStateException("费用操作编号已被使用");
            expenseId = expense.entry().id();
        }
        var visit = new ExecutionRepository.Visit(ids.nextId(), itineraryId, actor, command.commandId(), hash,
                command.plannedItemId(), command.placeName(), command.experience(), command.visitedAt(), expenseId);
        try {
            repository.insert(visit);
        } catch (org.springframework.dao.DuplicateKeyException conflict) {
            throw new IllegalStateException("执行命令或费用已被其他请求使用", conflict);
        }
        return new WriteResult(visit.id(), false);
    }

    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public ExecutionComparison.Result comparison(long actor, long itineraryId) {
        ItineraryModels.Snapshot snapshot = itineraries.get(actor, itineraryId);
        if (snapshot.status() != ItineraryStatus.COMPLETED) {
            throw new IllegalArgumentException("只有已完成的行程可以查看计划与实际对比");
        }
        return project(actor, itineraryId, snapshot);
    }

    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Overview overview(long actor, long itineraryId) {
        ItineraryModels.Snapshot snapshot = itineraries.get(actor, itineraryId);
        var projection = project(actor, itineraryId, snapshot);
        var today = java.time.LocalDate.now(clock.withZone(snapshot.timeZone()));
        return new Overview(today, snapshot.timeZone().getId(), snapshot.status() == ItineraryStatus.IN_PROGRESS,
                projection.planned().stream().filter(stop -> stop.date().equals(today)).toList(),
                projection.actual());
    }

    private ExecutionComparison.Result project(long actor, long itineraryId, ItineraryModels.Snapshot snapshot) {
        var planned = snapshot.days().stream().flatMap(day -> day.items().stream()
                .filter(item -> !item.deleted())
                .map(item -> new ExecutionComparison.PlannedStop(item.id(), day.date(), item.title(),
                        item.placeReference() == null ? item.placeName() : item.placeReference().name(),
                        item.startTime(), item.endTime(), item.estimatedCost()))).toList();
        var records = repository.byItinerary(itineraryId);
        var originalIds = records.stream().map(ExecutionRepository.Visit::expenseId)
                .filter(Objects::nonNull).collect(Collectors.toSet());
        var visibleExpenses = expenses.visibleCurrent(actor, itineraryId, originalIds);
        var visits = records.stream().map(visit -> {
            var expense = visit.expenseId() == null ? null : visibleExpenses.get(visit.expenseId());
            if (expense != null && expense.type() != com.jiawa.lyw.itineraryexpense.domain.ExpenseModels.ExpenseType.ACTUAL) {
                expense = null;
            }
            return new ExecutionComparison.ActualVisit(visit.id(), visit.plannedItemId(), visit.placeName(),
                    visit.experience(), visit.visitedAt(), expense == null ? null : expense.currency(),
                    expense == null ? null : expense.amount());
        }).toList();
        var actualCosts = expenses.overview(actor, itineraryId).overview().entries().stream()
                .filter(entry -> entry.type() == com.jiawa.lyw.itineraryexpense.domain.ExpenseModels.ExpenseType.ACTUAL)
                .collect(Collectors.toMap(entry -> entry.currency(), entry -> entry.amount(), java.math.BigDecimal::add));
        return ExecutionComparison.compare(planned, visits, snapshot.timeZone(), actualCosts);
    }

    private String hash(ExecutionCommand command) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(json.writeValueAsBytes(command)));
        } catch (NoSuchAlgorithmException | com.fasterxml.jackson.core.JsonProcessingException exception) {
            throw new IllegalStateException("无法计算执行命令摘要", exception);
        }
    }
}
