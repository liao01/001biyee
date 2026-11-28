package com.jiawa.lyw.itineraryexpense.api;

import com.jiawa.lyw.itineraryexpense.application.ItineraryExpenseApplicationService.View;
import com.jiawa.lyw.itineraryexpense.application.ItineraryExpenseApplicationService.WriteResult;
import com.jiawa.lyw.itineraryexpense.domain.ExpenseError;
import com.jiawa.lyw.itineraryexpense.domain.ExpenseException;
import com.jiawa.lyw.itineraryexpense.domain.ExpenseModels.Category;
import com.jiawa.lyw.itineraryexpense.domain.ExpenseModels.Command;
import com.jiawa.lyw.itineraryexpense.domain.ExpenseModels.Entry;
import com.jiawa.lyw.itineraryexpense.domain.ExpenseModels.ExpenseType;
import com.jiawa.lyw.itineraryexpense.domain.ExpenseModels.Visibility;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

final class ItineraryExpenseHttpModels {
    private ItineraryExpenseHttpModels() {
    }

    record WriteRequest(UUID commandId, ExpenseType type, Category category, Visibility visibility,
                        String description, BigDecimal amount, String currency, List<String> participantMemberIds) {
        Command command() {
            var ids = participantMemberIds == null ? List.<Long>of() : participantMemberIds.stream().map(WriteRequest::id).toList();
            return new Command(commandId, type, category, visibility, description, amount, currency, ids);
        }

        private static long id(String value) {
            try {
                return Long.parseLong(value);
            } catch (NumberFormatException invalid) {
                throw new ExpenseException(ExpenseError.INVALID_PARTICIPANT, "参与成员编号无效");
            }
        }
    }

    record Choice(String value, String label) {
    }

    record Participant(String memberId, String displayName) {
    }

    record Share(String memberId, String amount) {
    }

    record EntryResponse(String id, String itineraryId, String replacesExpenseId, ExpenseType type, Category category,
                         Visibility visibility, String description, String amount, String currency,
                         String paidByMemberId, Instant createdAt, List<Share> shares) {
        static EntryResponse from(Entry entry) {
            return new EntryResponse(Long.toString(entry.id()), Long.toString(entry.itineraryId()),
                    entry.replacesExpenseId() == null ? null : entry.replacesExpenseId().toString(),
                    entry.type(), entry.category(), entry.visibility(), entry.description(), entry.amount().toPlainString(),
                    entry.currency(), Long.toString(entry.paidByMemberId()), entry.createdAt(),
                    entry.shares().stream().map(share -> new Share(
                            Long.toString(share.memberId()), share.amount().toPlainString())).toList());
        }
    }

    record Total(String currency, ExpenseType type, Category category, Visibility visibility, String amount) {
    }

    record Balance(String currency, String memberId, String netAmount) {
    }

    record Settlement(String currency, String fromMemberId, String toMemberId, String amount) {
    }

    record OverviewResponse(String baseCurrency, List<ExpenseType> writableTypes, List<Choice> categories,
                            List<Choice> types, List<Choice> visibilities, List<Participant> participants,
                            List<EntryResponse> entries, List<Total> totals, List<Balance> balances,
                            List<Settlement> settlements) {
        static OverviewResponse from(View view) {
            var overview = view.overview();
            return new OverviewResponse(view.baseCurrency(), view.writableTypes(),
                    Arrays.stream(Category.values()).map(category -> new Choice(category.name(), category.label())).toList(),
                    Arrays.stream(ExpenseType.values()).map(type -> new Choice(type.name(), type.label())).toList(),
                    Arrays.stream(Visibility.values()).map(visibility ->
                            new Choice(visibility.name(), visibility.label())).toList(),
                    view.participants().stream().map(member ->
                            new Participant(Long.toString(member.memberId()), member.displayName())).toList(),
                    overview.entries().stream().map(EntryResponse::from).toList(),
                    overview.totals().stream().map(total -> new Total(total.currency(), total.type(), total.category(),
                            total.visibility(), total.amount().toPlainString())).toList(),
                    overview.balances().stream().map(balance -> new Balance(balance.currency(),
                            Long.toString(balance.memberId()), balance.netAmount().toPlainString())).toList(),
                    overview.settlements().stream().map(settlement -> new Settlement(settlement.currency(),
                            Long.toString(settlement.fromMemberId()), Long.toString(settlement.toMemberId()),
                            settlement.amount().toPlainString())).toList());
        }
    }

    record WriteResponse(EntryResponse entry, boolean replayed) {
        static WriteResponse from(WriteResult result) {
            return new WriteResponse(EntryResponse.from(result.entry()), result.replayed());
        }
    }

    record ErrorContent(String errorCode) {
    }
}
