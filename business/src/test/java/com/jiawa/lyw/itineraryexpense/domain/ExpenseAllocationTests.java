package com.jiawa.lyw.itineraryexpense.domain;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class ExpenseAllocationTests {
    @Test
    void distributesUnavoidableRemainderToAscendingMemberIds() {
        List<ExpenseModels.Share> shares = ExpenseAllocation.equalSplit(
                new BigDecimal("10.00"), List.of(9L, 2L, 7L)
        );

        assertEquals(List.of(
                new ExpenseModels.Share(2L, new BigDecimal("3.34")),
                new ExpenseModels.Share(7L, new BigDecimal("3.33")),
                new ExpenseModels.Share(9L, new BigDecimal("3.33"))
        ), shares);
    }

    @Test
    void rejectsMissingOrRepeatedParticipantsInsteadOfProducingAmbiguousShares() {
        assertThrows(ExpenseException.class, () -> ExpenseAllocation.equalSplit(
                new BigDecimal("10.00"), List.of()
        ));
        assertThrows(ExpenseException.class, () -> ExpenseAllocation.equalSplit(
                new BigDecimal("10.00"), List.of(2L, 2L)
        ));
    }

    @Test
    void rejectsNullMemberAndAmountOutsideDatabasePrecision() {
        assertThrows(ExpenseException.class, () -> ExpenseAllocation.equalSplit(
                new BigDecimal("10.00"), Arrays.asList(2L, null)
        ));
        assertThrows(ExpenseException.class, () -> ExpenseAllocation.equalSplit(
                new BigDecimal("1000000000000.00"), List.of(2L)
        ));
    }
}
