package com.jiawa.lyw.itineraryexpense.domain;

public final class ExpenseException extends RuntimeException {
    private final ExpenseError error;

    public ExpenseException(ExpenseError error, String message) {
        super(message);
        this.error = error;
    }

    public ExpenseError error() {
        return error;
    }
}
