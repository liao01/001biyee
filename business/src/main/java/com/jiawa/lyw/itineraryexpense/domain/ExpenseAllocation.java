package com.jiawa.lyw.itineraryexpense.domain;

import com.jiawa.lyw.itineraryexpense.domain.ExpenseModels.Balance;
import com.jiawa.lyw.itineraryexpense.domain.ExpenseModels.Category;
import com.jiawa.lyw.itineraryexpense.domain.ExpenseModels.CategoryTotal;
import com.jiawa.lyw.itineraryexpense.domain.ExpenseModels.Entry;
import com.jiawa.lyw.itineraryexpense.domain.ExpenseModels.ExpenseType;
import com.jiawa.lyw.itineraryexpense.domain.ExpenseModels.Overview;
import com.jiawa.lyw.itineraryexpense.domain.ExpenseModels.Settlement;
import com.jiawa.lyw.itineraryexpense.domain.ExpenseModels.Visibility;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.IntStream;

public final class ExpenseAllocation {
    private ExpenseAllocation() {
    }

    public static List<ExpenseModels.Share> equalSplit(BigDecimal amount, List<Long> memberIds) {
        List<Long> ordered = orderedMembers(memberIds);
        long cents = ExpenseModels.normalizeAmount(amount).movePointRight(2).longValueExact();
        long each = cents / ordered.size();
        long remainder = cents % ordered.size();
        return IntStream.range(0, ordered.size())
                .mapToObj(index -> new ExpenseModels.Share(
                        ordered.get(index), BigDecimal.valueOf(each + (index < remainder ? 1 : 0), 2)
                ))
                .toList();
    }

    static List<Long> orderedMembers(List<Long> memberIds) {
        if (memberIds == null || memberIds.isEmpty()
                || memberIds.stream().anyMatch(memberId -> memberId == null || memberId <= 0)
                || memberIds.stream().distinct().count() != memberIds.size()) {
            throw ExpenseModels.invalidExpense();
        }
        return memberIds.stream().sorted().toList();
    }

    public static Overview overview(long actor, List<Entry> activeEntries) {
        var entries = activeEntries.stream()
                .filter(entry -> entry.paidByMemberId() == actor
                        || (entry.visibility() == Visibility.SHARED
                        && entry.shares().stream().anyMatch(share -> share.memberId() == actor)))
                .toList();
        Map<TotalKey, BigDecimal> amounts = new LinkedHashMap<>();
        Map<String, Map<Long, BigDecimal>> net = new TreeMap<>();
        Map<Pair, BigDecimal> pairAmounts = new TreeMap<>(
                java.util.Comparator.comparing(Pair::currency).thenComparingLong(Pair::low)
                        .thenComparingLong(Pair::high));
        for (Entry entry : entries) {
            amounts.merge(new TotalKey(entry.currency(), entry.type(), entry.category(), entry.visibility()),
                    entry.amount(), BigDecimal::add);
            if (entry.type() == ExpenseType.ACTUAL && entry.visibility() == Visibility.SHARED) {
                var currencyNet = net.computeIfAbsent(entry.currency(), ignored -> new TreeMap<>());
                currencyNet.merge(entry.paidByMemberId(), entry.amount(), BigDecimal::add);
                for (var share : entry.shares()) {
                    currencyNet.merge(share.memberId(), share.amount().negate(), BigDecimal::add);
                    if (share.memberId() != entry.paidByMemberId()) {
                        long low = Math.min(share.memberId(), entry.paidByMemberId());
                        long high = Math.max(share.memberId(), entry.paidByMemberId());
                        BigDecimal signed = share.memberId() == low ? share.amount() : share.amount().negate();
                        pairAmounts.merge(new Pair(entry.currency(), low, high), signed, BigDecimal::add);
                    }
                }
            }
        }
        var totals = amounts.entrySet().stream()
                .map(entry -> entry.getKey().total(entry.getValue()))
                .sorted(java.util.Comparator.comparing(CategoryTotal::currency).thenComparing(CategoryTotal::type)
                        .thenComparing(CategoryTotal::category).thenComparing(CategoryTotal::visibility))
                .toList();
        List<Balance> balances = new ArrayList<>();
        net.forEach((currency, currencyNet) -> {
            var members = currencyNet.entrySet().stream()
                    .filter(entry -> entry.getKey() == actor)
                    .map(entry -> new Balance(currency, entry.getKey(), entry.getValue()))
                    .toList();
            balances.addAll(members);
        });
        List<Settlement> settlements = new ArrayList<>();
        pairAmounts.forEach((pair, amount) -> {
            if (pair.low() != actor && pair.high() != actor) {
                return;
            }
            if (amount.signum() > 0) {
                settlements.add(new Settlement(pair.currency(), pair.low(), pair.high(), amount));
            } else if (amount.signum() < 0) {
                settlements.add(new Settlement(pair.currency(), pair.high(), pair.low(), amount.negate()));
            }
        });
        return new Overview(entries, totals, balances, settlements);
    }

    private record Pair(String currency, long low, long high) {
    }

    private record TotalKey(String currency, ExpenseType type, Category category, Visibility visibility) {
        CategoryTotal total(BigDecimal amount) {
            return new CategoryTotal(currency, type, category, visibility, amount);
        }
    }
}
