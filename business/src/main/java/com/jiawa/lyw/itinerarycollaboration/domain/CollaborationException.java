package com.jiawa.lyw.itinerarycollaboration.domain;

/** 协作领域拒绝的明确业务状态。 */
public final class CollaborationException extends RuntimeException {
    private final CollaborationError error;

    public CollaborationException(CollaborationError error, String message) {
        super(message);
        this.error = error;
    }

    public CollaborationError error() {
        return error;
    }
}
