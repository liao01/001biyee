package com.jiawa.lyw.moderation.application;

import java.util.Objects;

/** Capability scoped to one immutable candidate and one moderation action. */
public final class ModerationPermit {
    private final ModerationReviewService.Case reviewed;
    private final ModerationReviewService.Action action;
    private final java.util.concurrent.atomic.AtomicBoolean used = new java.util.concurrent.atomic.AtomicBoolean();

    private ModerationPermit(ModerationReviewService.Case reviewed, ModerationReviewService.Action action) {
        this.reviewed = reviewed;
        this.action = action;
    }

    static ModerationPermit issue(ModerationReviewService.Case reviewed, ModerationReviewService.Action action) {
        return new ModerationPermit(Objects.requireNonNull(reviewed), Objects.requireNonNull(action));
    }

    /** The target module must independently recheck source ownership, version and current state. */
    public void require(ModerationReviewService.Case expected, ModerationReviewService.Action expectedAction) {
        if (!reviewed.equals(expected) || action != expectedAction)
            throw new IllegalArgumentException("审核授权与候选或操作不匹配");
        if (!used.compareAndSet(false, true)) throw new IllegalStateException("审核授权已使用");
    }
}
