package com.jiawa.lyw.moderation.application;

import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.dao.DuplicateKeyException;

import java.time.Clock;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/** Persists the immutable review candidate before it can affect a public business object. */
public class ModerationSubmissionService {
    public record Submission(ModerationReviewService.Case reviewCase, ContentRiskService.Assessment assessment,
                             Instant createdAt) { }

    public interface Repository {
        Optional<Submission> find(UUID id);
        void insert(Submission submission);
    }

    private final Repository repository;
    private final ContentRiskService.Provider provider;
    private final ModerationReviewService.Disposition disposition;
    private final Clock clock;

    public ModerationSubmissionService(Repository repository, ContentRiskService.Provider provider,
                                       ModerationReviewService.Disposition disposition, Clock clock) {
        this.repository = Objects.requireNonNull(repository);
        this.provider = Objects.requireNonNull(provider);
        this.disposition = Objects.requireNonNull(disposition);
        this.clock = Objects.requireNonNull(clock);
    }

    @Transactional(readOnly = true)
    public Optional<Submission> find(UUID id) {
        return id == null ? Optional.empty() : repository.find(id);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Submission submit(ModerationReviewService.Case request) {
        if (request != null && request.candidate().kind() == ContentRiskService.Kind.POST)
            throw new IllegalArgumentException("图片帖子必须经过图片复核");
        return submitInternal(request, false);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Submission submitRequiringImageReview(ModerationReviewService.Case request) {
        if (request == null || request.candidate().kind() != ContentRiskService.Kind.POST)
            throw new IllegalArgumentException("图片审核候选无效");
        return submitInternal(request, true);
    }

    private Submission submitInternal(ModerationReviewService.Case request, boolean imageReviewRequired) {
        Objects.requireNonNull(request);
        if (request.state() != ModerationReviewService.State.PENDING)
            throw new IllegalArgumentException("审核候选状态无效");
        var prior = repository.find(request.candidate().id());
        if (prior.isPresent()) {
            return replay(request, prior.get());
        }
        var assessment = new ContentRiskService(provider, ignored -> { }).assess(request.candidate());
        if (imageReviewRequired && assessment.risk() == ContentRiskService.Risk.LOW)
            assessment = new ContentRiskService.Assessment(request.candidate(), ContentRiskService.Risk.UNKNOWN,
                    "图片内容需人工复核", "");
        var state = assessment.publishable() ? ModerationReviewService.State.PASSED : ModerationReviewService.State.PENDING;
        var reviewCase = new ModerationReviewService.Case(request.candidate(), request.target(), request.sourceVersion(),
                request.candidatePayload(), state);
        var submission = new Submission(reviewCase, assessment, clock.instant());
        try {
            repository.insert(submission);
        } catch (DuplicateKeyException concurrent) {
            return replay(request, repository.find(request.candidate().id()).orElseThrow(() -> concurrent));
        }
        if (assessment.publishable()) disposition.apply(reviewCase, ModerationReviewService.Action.APPROVE,
                ModerationPermit.issue(reviewCase, ModerationReviewService.Action.APPROVE));
        return submission;
    }

    private Submission replay(ModerationReviewService.Case request, Submission existing) {
        var original = existing.reviewCase();
        if (!original.candidate().equals(request.candidate()) || !original.target().equals(request.target())
                || original.sourceVersion() != request.sourceVersion()
                || !original.candidatePayload().equals(request.candidatePayload()))
            throw new IllegalArgumentException("请求标识已用于其他内容");
        return existing;
    }
}
