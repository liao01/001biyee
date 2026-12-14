package com.jiawa.lyw.itineraryexpense.domain;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public final class ExpenseModels {
    private ExpenseModels() {
    }

    public enum ExpenseType {
        ESTIMATED("预计"), ACTUAL("实际");

        private final String label;

        ExpenseType(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }
    }

    public enum Visibility {
        PERSONAL("个人"), SHARED("共同");

        private final String label;

        Visibility(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }
    }
    public enum Category {
        TRANSPORT("交通"), LODGING("住宿"), FOOD("餐饮"), ACTIVITY("活动"), SHOPPING("购物"), OTHER("其他");

        private final String label;

        Category(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }
    }

    public record Command(
            UUID commandId, ExpenseType type, Category category, Visibility visibility, String description,
            BigDecimal amount, String currency, List<Long> participantMemberIds
    ) {
        public Command {
            if (commandId == null || type == null || category == null || currency == null
                    || !currency.matches("[A-Z]{3}")) {
                throw invalidExpense();
            }
            visibility = visibility == null ? Visibility.PERSONAL : visibility;
            description = description == null ? "" : description.strip();
            if (description.codePointCount(0, description.length()) > 200) {
                throw invalidExpense();
            }
            amount = normalizeAmount(amount);
            var participants = participantMemberIds == null ? List.<Long>of() : participantMemberIds;
            if (visibility == Visibility.SHARED) {
                participantMemberIds = ExpenseAllocation.orderedMembers(participants);
            } else {
                if (!participants.isEmpty()) {
                    throw invalidExpense();
                }
                participantMemberIds = List.of();
            }
        }
    }

    public record Entry(
            long id, long itineraryId, Long replacesExpenseId, ExpenseType type, Category category,
            Visibility visibility, String description, BigDecimal amount, String currency, long paidByMemberId,
            Instant createdAt, List<Share> shares
    ) {
        public Entry {
            shares = List.copyOf(shares);
        }
    }

    public record Share(long memberId, BigDecimal amount) {
        public Share {
            if (memberId <= 0 || amount == null || amount.signum() < 0 || amount.scale() != 2) {
                throw invalidExpense();
            }
        }
    }

    public record CategoryTotal(String currency, ExpenseType type, Category category, Visibility visibility,
                                BigDecimal amount) {
    }

    public record Balance(String currency, long memberId, BigDecimal netAmount) {
    }

    public record Settlement(String currency, long fromMemberId, long toMemberId, BigDecimal amount) {
    }

    public record Overview(List<Entry> entries, List<CategoryTotal> totals, List<Balance> balances,
                           List<Settlement> settlements) {
        public Overview {
            entries = List.copyOf(entries);
            totals = List.copyOf(totals);
            balances = List.copyOf(balances);
            settlements = List.copyOf(settlements);
        }
    }

    static BigDecimal normalizeAmount(BigDecimal amount) {
        if (amount == null || amount.signum() < 0 || amount.scale() > 2
                || amount.compareTo(new BigDecimal("999999999999.99")) > 0) {
            throw invalidExpense();
        }
        return amount.setScale(2, RoundingMode.UNNECESSARY);
    }

    static ExpenseException invalidExpense() {
        return new ExpenseException(ExpenseError.INVALID_EXPENSE, "费用信息无效");
    }
}
