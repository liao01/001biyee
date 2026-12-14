package com.jiawa.lyw.itineraryexpense.application;

import com.jiawa.lyw.itinerary.application.ItineraryFinancialAccessApplicationService;
import com.jiawa.lyw.itinerary.application.ItineraryFinancialAccessApplicationService.FinancialContext;
import com.jiawa.lyw.itinerary.application.ItineraryIdGenerator;
import com.jiawa.lyw.itinerary.domain.ItineraryStatus;
import com.jiawa.lyw.itinerarycollaboration.application.ItineraryCollaborationApplicationService;
import com.jiawa.lyw.itineraryexpense.domain.ExpenseAllocation;
import com.jiawa.lyw.itineraryexpense.domain.ExpenseError;
import com.jiawa.lyw.itineraryexpense.domain.ExpenseException;
import com.jiawa.lyw.itineraryexpense.domain.ExpenseModels.Command;
import com.jiawa.lyw.itineraryexpense.domain.ExpenseModels.Entry;
import com.jiawa.lyw.itineraryexpense.domain.ExpenseModels.ExpenseType;
import com.jiawa.lyw.itineraryexpense.domain.ExpenseModels.Visibility;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Set;

public class DefaultItineraryExpenseApplicationService implements ItineraryExpenseApplicationService {
    private final ItineraryFinancialAccessApplicationService access;
    private final ItineraryCollaborationApplicationService collaboration;
    private final ExpenseRepository repository;
    private final ItineraryIdGenerator ids;
    private final Clock clock;

    public DefaultItineraryExpenseApplicationService(ItineraryFinancialAccessApplicationService access,
            ItineraryCollaborationApplicationService collaboration, ExpenseRepository repository,
            ItineraryIdGenerator ids, Clock clock) {
        this.access = access;
        this.collaboration = collaboration;
        this.repository = repository;
        this.ids = ids;
        this.clock = clock;
    }

    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public View overview(long actorMemberId, long itineraryId) {
        FinancialContext context = access.requireExpenseRead(actorMemberId, itineraryId);
        var overview = ExpenseAllocation.overview(actorMemberId, repository.visibleActive(itineraryId, actorMemberId));
        return new View(overview, context.baseCurrency().getCurrencyCode(),
                context.editable() ? allowedTypes(context.status()) : List.of(),
                participants(actorMemberId, itineraryId));
    }

    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Map<Long, Entry> visibleCurrent(long actorMemberId, long itineraryId, Set<Long> originalIds) {
        access.requireExpenseRead(actorMemberId, itineraryId);
        var result = new HashMap<Long, Entry>();
        for (Entry current : repository.visibleActive(itineraryId, actorMemberId)) {
            Entry ancestor = current;
            var visited = new HashSet<Long>();
            while (ancestor != null && visited.add(ancestor.id())) {
                if (originalIds.contains(ancestor.id())) result.put(ancestor.id(), current);
                ancestor = ancestor.replacesExpenseId() == null ? null
                        : repository.byId(itineraryId, ancestor.replacesExpenseId()).orElse(null);
            }
        }
        return Map.copyOf(result);
    }

    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public WriteResult create(long actorMemberId, long itineraryId, Command command) {
        return write(actorMemberId, itineraryId, null, command);
    }

    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public WriteResult correct(long actorMemberId, long itineraryId, long expenseId, Command command) {
        return write(actorMemberId, itineraryId, expenseId, command);
    }

    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public List<Entry> history(long actorMemberId, long itineraryId, long expenseId) {
        access.requireExpenseRead(actorMemberId, itineraryId);
        var byId = new HashMap<Long, Entry>();
        var byPredecessor = new HashMap<Long, Entry>();
        for (Entry entry : repository.payerHistory(itineraryId, actorMemberId)) {
            byId.put(entry.id(), entry);
            if (entry.replacesExpenseId() != null) {
                byPredecessor.put(entry.replacesExpenseId(), entry);
            }
        }
        Entry first = byId.get(expenseId);
        if (first == null) {
            throw notFound();
        }
        while (first.replacesExpenseId() != null) {
            first = byId.get(first.replacesExpenseId());
        }
        List<Entry> history = new ArrayList<>();
        for (Entry entry = first; entry != null; entry = byPredecessor.get(entry.id())) {
            history.add(entry);
        }
        return List.copyOf(history);
    }

    private WriteResult write(long actorMemberId, long itineraryId, Long predecessor, Command command) {
        if (command == null) {
            throw rejected(ExpenseError.INVALID_EXPENSE, "费用信息无效");
        }
        FinancialContext context = access.requireExpenseWrite(actorMemberId, itineraryId);
        String operation = predecessor == null ? "CREATE" : "CORRECT";
        String hash = requestHash(predecessor, command);
        var existing = repository.byCommand(command.commandId());
        if (existing.isPresent()) {
            return replay(existing.get(), actorMemberId, itineraryId, operation, hash);
        }
        if (predecessor != null) {
            Entry previous = repository.byId(itineraryId, predecessor)
                    .filter(entry -> entry.paidByMemberId() == actorMemberId).orElseThrow(
                            DefaultItineraryExpenseApplicationService::notFound);
            if (repository.isCorrected(previous.id())) {
                throw rejected(ExpenseError.EXPENSE_ALREADY_CORRECTED, "这条费用已更正，请刷新后重试");
            }
        }
        if (!context.baseCurrency().getCurrencyCode().equals(command.currency())) {
            throw rejected(ExpenseError.CURRENCY_MISMATCH, "请使用行程基础币种");
        }
        if (!allowedTypes(context.status()).contains(command.type())) {
            throw rejected(ExpenseError.EXPENSE_STATUS_NOT_ALLOWED, "当前行程状态不可登记此类费用");
        }
        if (command.visibility() == Visibility.SHARED) {
            var activeIds = new HashSet<Long>();
            participants(actorMemberId, itineraryId).forEach(member -> activeIds.add(member.memberId()));
            if (!activeIds.containsAll(command.participantMemberIds())) {
                throw rejected(ExpenseError.INVALID_PARTICIPANT, "请选择当前有效的行程成员");
            }
        }
        var now = clock.instant().truncatedTo(ChronoUnit.MILLIS);
        try {
            repository.reserve(command.commandId(), itineraryId, actorMemberId, operation, hash, now);
        } catch (DuplicateKeyException conflict) {
            return replay(repository.byCommand(command.commandId()).orElseThrow(() -> conflict),
                    actorMemberId, itineraryId, operation, hash);
        }
        var shares = command.visibility() == Visibility.SHARED
                ? ExpenseAllocation.equalSplit(command.amount(), command.participantMemberIds())
                : List.<com.jiawa.lyw.itineraryexpense.domain.ExpenseModels.Share>of();
        var entry = new Entry(ids.nextId(), itineraryId, predecessor, command.type(), command.category(),
                command.visibility(), command.description(), command.amount(), command.currency(),
                actorMemberId, now, shares);
        repository.insert(entry);
        repository.complete(command.commandId(), entry.id());
        return new WriteResult(entry, false);
    }

    private WriteResult replay(ExpenseRepository.StoredCommand command, long actorMemberId, long itineraryId,
            String operation, String hash) {
        if (command.actorMemberId() != actorMemberId || command.itineraryId() != itineraryId
                || !operation.equals(command.operation()) || !hash.equals(command.requestHash())
                || command.resultExpenseId() == null) {
            throw rejected(ExpenseError.IDEMPOTENCY_CONFLICT, "该操作编号已被其他请求使用");
        }
        Entry result = repository.byId(itineraryId, command.resultExpenseId()).orElseThrow(
                DefaultItineraryExpenseApplicationService::notFound);
        return new WriteResult(result, true);
    }

    private List<Participant> participants(long actorMemberId, long itineraryId) {
        return collaboration.listMembers(actorMemberId, itineraryId).stream()
                .filter(member -> member.owner() || member.state().active())
                .map(member -> new Participant(member.memberId(), member.displayName()))
                .toList();
    }

    private static List<ExpenseType> allowedTypes(ItineraryStatus status) {
        return switch (status) {
            case DRAFT, PLANNED -> List.of(ExpenseType.ESTIMATED);
            case IN_PROGRESS -> List.of(ExpenseType.ESTIMATED, ExpenseType.ACTUAL);
            case COMPLETED -> List.of(ExpenseType.ACTUAL);
            default -> List.of();
        };
    }

    private static String requestHash(Long predecessor, Command command) {
        // Only the final field contains user text, so separators cannot make distinct requests collide.
        String normalized = String.join("\u001f", String.valueOf(predecessor), command.type().name(),
                command.category().name(), command.visibility().name(), command.amount().toPlainString(),
                command.currency(), command.participantMemberIds().toString(), command.description());
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(normalized.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    private static ExpenseException notFound() {
        return rejected(ExpenseError.EXPENSE_NOT_FOUND, "费用不存在");
    }

    private static ExpenseException rejected(ExpenseError code, String message) {
        return new ExpenseException(code, message);
    }
}
