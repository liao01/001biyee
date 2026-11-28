package com.jiawa.lyw.itineraryexpense.domain;

import com.jiawa.lyw.itineraryexpense.domain.ExpenseModels.Category;
import com.jiawa.lyw.itineraryexpense.domain.ExpenseModels.Entry;
import com.jiawa.lyw.itineraryexpense.domain.ExpenseModels.ExpenseType;
import com.jiawa.lyw.itineraryexpense.domain.ExpenseModels.Settlement;
import com.jiawa.lyw.itineraryexpense.domain.ExpenseModels.Share;
import com.jiawa.lyw.itineraryexpense.domain.ExpenseModels.Visibility;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ExpenseOverviewTests {
    @Test
    void settlementsRemainConsistentAcrossPartialVisibilityWithoutTriangularCompression() {
        var entries = List.of(
                expense(1, ExpenseType.ACTUAL, "CNY", "10.00", 1, new Share(2, money("10.00"))),
                expense(2, ExpenseType.ACTUAL, "CNY", "10.00", 2, new Share(3, money("10.00")))
        );
        assertEquals(List.of(new Settlement("CNY", 2, 1, money("10.00"))),
                ExpenseAllocation.overview(1, entries).settlements());
        assertEquals(List.of(new Settlement("CNY", 2, 1, money("10.00")),
                        new Settlement("CNY", 3, 2, money("10.00"))),
                ExpenseAllocation.overview(2, entries).settlements());
        assertEquals(List.of(new Settlement("CNY", 3, 2, money("10.00"))),
                ExpenseAllocation.overview(3, entries).settlements());
    }

    @Test
    void oppositeSharesBetweenSameTwoMembersCancelWithinCurrency() {
        var entries = List.of(
                expense(1, ExpenseType.ACTUAL, "CNY", "10.00", 1, new Share(2, money("10.00"))),
                expense(2, ExpenseType.ACTUAL, "CNY", "4.00", 2, new Share(1, money("4.00"))),
                expense(3, ExpenseType.ACTUAL, "USD", "2.00", 2, new Share(1, money("2.00")))
        );
        var expected = List.of(new Settlement("CNY", 2, 1, money("6.00")),
                new Settlement("USD", 1, 2, money("2.00")));
        assertEquals(expected, ExpenseAllocation.overview(1, entries).settlements());
        assertEquals(expected, ExpenseAllocation.overview(2, entries).settlements());
        assertEquals(expected, ExpenseAllocation.overview(2, entries).settlements());
    }

    @Test
    void reportsExpectedTotalsAndNetsActualSharedExpensesSeparatelyByCurrency() {
        var overview = ExpenseAllocation.overview(2L, List.of(
                expense(1, ExpenseType.ACTUAL, "CNY", "10.00", 2, new Share(9, money("10.00"))),
                expense(2, ExpenseType.ACTUAL, "CNY", "3.00", 9, new Share(2, money("3.00"))),
                expense(3, ExpenseType.ACTUAL, "USD", "1.00", 9, new Share(2, money("1.00"))),
                expense(4, ExpenseType.ESTIMATED, "CNY", "20.00", 9, new Share(2, money("20.00"))),
                new Entry(5, 10, null, ExpenseType.ACTUAL, Category.FOOD, Visibility.PERSONAL,
                        "Other member's expense", money("8.00"), "CNY", 9, Instant.EPOCH, List.of())
        ));

        assertEquals(List.of(new Settlement("CNY", 9, 2, money("7.00")),
                new Settlement("USD", 2, 9, money("1.00"))), overview.settlements());
        assertEquals(List.of(1L, 2L, 3L, 4L), overview.entries().stream().map(Entry::id).toList());
        assertEquals(List.of(money("20.00"), money("13.00"), money("1.00")),
                overview.totals().stream().map(ExpenseModels.CategoryTotal::amount).toList());
    }

    private static Entry expense(long id, ExpenseType type, String currency, String amount, long payer, Share share) {
        return new Entry(id, 10, null, type, Category.FOOD, Visibility.SHARED, "",
                money(amount), currency, payer, Instant.EPOCH, List.of(share));
    }

    private static BigDecimal money(String amount) {
        return new BigDecimal(amount);
    }
}
