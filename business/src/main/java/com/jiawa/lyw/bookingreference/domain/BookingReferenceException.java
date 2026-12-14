package com.jiawa.lyw.bookingreference.domain;

public class BookingReferenceException extends RuntimeException {
    private final BookingReferenceError error;

    public BookingReferenceException(BookingReferenceError error, String safeMessage) {
        super(safeMessage);
        this.error = error;
    }

    public BookingReferenceError error() {
        return error;
    }
}
