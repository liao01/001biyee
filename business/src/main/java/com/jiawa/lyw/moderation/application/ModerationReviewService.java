package com.jiawa.lyw.moderation.application;

import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.annotation.Isolation;

import java.time.Clock;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/** Serializes a moderator's decision with release of the exact reviewed candidate. */
public class ModerationReviewService {
    public enum State {
        PASSED("自动通过"), PENDING("待人工复核"), APPROVED("已批准"), RESTRICTED("已限制"), DELETED("已删除");
        private final String label;
        State(String label) { this.label = label; }
        public String label() { return label; }

        /** 曾公开、后被限制或删除；对它的批准就是恢复原内容。删除只能经申诉复核恢复。 */
        public boolean withdrawn() { return this == RESTRICTED || this == DELETED; }

        public boolean allows(Action action) {
            return switch (action) {
                case APPROVE -> this == PENDING || this == RESTRICTED;
                case RESTRICT -> this != DELETED && this != RESTRICTED;
                case DELETE -> this != DELETED;
            };
        }
    }
    public enum Action {
        APPROVE("批准"), RESTRICT("限制"), DELETE("删除");
        private final String label;
        Action(String label) { this.label = label; }
        public String label() { return label; }
    }

    public record Case(ContentRiskService.Candidate candidate, String target, long sourceVersion,
                       String candidatePayload, State state) {
        public Case {
            Objects.requireNonNull(candidate);
            Objects.requireNonNull(state);
            int payloadLimit = candidate.kind() == ContentRiskService.Kind.POST ? 6 * 1024 * 1024 : 100000;
            if (target == null || target.isBlank() || target.length() > 128 || sourceVersion < 0
                    || candidatePayload == null || candidatePayload.isBlank() || candidatePayload.length() > payloadLimit)
                throw new IllegalArgumentException("审核候选无效");
        }
    }

    public record Decision(UUID commandId, UUID caseId, long adminId, Action action, String reason, Instant at) { }

    public interface Repository {
        Optional<Case> lock(UUID id);
        Optional<Decision> findDecision(UUID commandId);
        boolean pendingAppeal(UUID caseId);
        void record(Decision decision);
    }

    /** Must recheck ownership, current source version and state in the same transaction. */
    @FunctionalInterface
    public interface Disposition { void apply(Case reviewed, Action action, ModerationPermit permit); }

    private final Repository repository;
    private final Disposition disposition;
    private final Clock clock;

    public ModerationReviewService(Repository repository, Disposition disposition, Clock clock) {
        this.repository = Objects.requireNonNull(repository);
        this.disposition = Objects.requireNonNull(disposition);
        this.clock = Objects.requireNonNull(clock);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void decide(long adminId, UUID commandId, UUID caseId, Action action, String reason) {
        decide(adminId, commandId, caseId, action, reason, false);
    }

    /**
     * 申诉复核撤销删除时恢复内容。只允许从已删除状态批准，一般审核不能用它绕过删除。
     * 来源模块收到的仍是 APPROVE 授权，按候选当前状态 DELETED 执行恢复。
     */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void restoreDeleted(long adminId, UUID commandId, UUID caseId, String reason) {
        decide(adminId, commandId, caseId, Action.APPROVE, reason, true);
    }

    private void decide(long adminId, UUID commandId, UUID caseId, Action action, String reason, boolean restoringDeletion) {
        if (adminId <= 0 || commandId == null || caseId == null || action == null || reason == null || reason.isBlank() || reason.length() > 500)
            throw new IllegalArgumentException("审核决定无效");
        if (isReplay(adminId, commandId, caseId, action, reason)) return;
        var candidate = repository.lock(caseId).orElseThrow(() -> new IllegalArgumentException("审核候选不存在"));
        if (isReplay(adminId, commandId, caseId, action, reason)) return;
        boolean allowed = restoringDeletion ? candidate.state() == State.DELETED : candidate.state().allows(action);
        if (!candidate.candidate().id().equals(caseId) || !allowed
                || repository.pendingAppeal(caseId))
            throw new IllegalStateException("审核候选已处理");
        disposition.apply(candidate, action, ModerationPermit.issue(candidate, action));
        repository.record(new Decision(commandId, caseId, adminId, action, reason, clock.instant()));
    }

    private boolean isReplay(long adminId, UUID commandId, UUID caseId, Action action, String reason) {
        var previous = repository.findDecision(commandId);
        if (previous.isEmpty()) return false;
        var decision = previous.get();
        if (decision.adminId() != adminId || !decision.caseId().equals(caseId)
                || decision.action() != action || !decision.reason().equals(reason))
            throw new IllegalArgumentException("审核命令标识已用于其他决定");
        return true;
    }
}
