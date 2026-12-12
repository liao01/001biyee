package com.jiawa.lyw.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jiawa.lyw.domain.Comment;
import com.jiawa.lyw.domain.CommentExample;
import com.jiawa.lyw.enums.PostStatusEnum;
import com.jiawa.lyw.exception.BusinessException;
import com.jiawa.lyw.exception.BusinessExceptionEnum;
import com.jiawa.lyw.mapper.CommentMapper;
import com.jiawa.lyw.mapper.CommentMapperCust;
import com.jiawa.lyw.moderation.application.ContentRiskService;
import com.jiawa.lyw.moderation.application.ModerationPermit;
import com.jiawa.lyw.moderation.application.ModerationReviewService;
import com.jiawa.lyw.moderation.application.ModerationSubmissionService;
import com.jiawa.lyw.moderation.application.ModerationTarget;
import com.jiawa.lyw.moderation.application.ModerationPublicationHistory;
import com.jiawa.lyw.moderation.application.ModerationVisibility;
import com.jiawa.lyw.resp.CommentResp;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.annotation.Isolation;

import java.util.Date;
import java.util.Objects;
import java.util.UUID;

/** Moderation owns the candidate; this boundary owns publication of exact comment revisions. */
@Service
public class CommentModerationService implements ModerationTarget {
    public record Outcome(UUID reviewId, boolean pendingReview, CommentResp comment) { }
    public record Snapshot(long id, long postId, long previousVersion, String previousContent, boolean create) { }
    private final CommentMapper comments;
    private final CommentMapperCust queries;
    private final ModerationSubmissionService submissions;
    private final ObjectMapper json;
    private final ModerationPublicationHistory history;
    private final ModerationVisibility visibility;

    public CommentModerationService(CommentMapper comments, CommentMapperCust queries,
                                    ModerationSubmissionService submissions, ObjectMapper json, ModerationPublicationHistory history,
                                    ModerationVisibility visibility) {
        this.comments = comments; this.queries = queries; this.submissions = submissions; this.json = json; this.history = history; this.visibility = visibility;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Outcome submit(long author, UUID commandId, Long commentId, Long postId, String content) {
        if (author <= 0 || commandId == null || content == null || content.isBlank() || content.length() > 500)
            throw new IllegalArgumentException("评论内容或请求标识无效");
        var existing = submissions.find(commandId);
        if (existing.isPresent()) return replay(existing.get(), author, commentId, postId, content);
        boolean create = commentId == null;
        long id = create ? (commandId.getMostSignificantBits() & Long.MAX_VALUE) : commentId;
        if (id == 0) throw new IllegalArgumentException("评论标识无效");
        var initial = create ? null : comments.selectByPrimaryKey(id);
        if (!create && (initial == null || !Objects.equals(initial.getUserId(), author)))
            throw new BusinessException(BusinessExceptionEnum.COMMENT_OPERATION_FORBIDDEN);
        long parent = create ? Objects.requireNonNull(postId, "帖子不能为空") : initial.getPostId();
        requireOpen(parent);
        existing = submissions.find(commandId);
        if (existing.isPresent()) return replay(existing.get(), author, commentId, postId, content);
        if (create) rejectDuplicate(parent, content);
        CommentMapperCust.LockedComment current = create ? null : queries.lockComment(id);
        if (!create && (current == null || !Objects.equals(current.userId(), author)))
            throw new BusinessException(BusinessExceptionEnum.COMMENT_OPERATION_FORBIDDEN);
        if (!create && !Objects.equals(current.postId(), parent)) throw new IllegalStateException("评论已变化");
        if (!create) requireVisible(current);
        long previous = create ? -1 : current.moderationVersion();
        var candidate = new ContentRiskService.Candidate(commandId, author, kind(), "评论", content);
        var state = new ModerationReviewService.Case(candidate, Long.toString(id), previous + 1,
                encode(new Snapshot(id, parent, previous, create ? "" : current.content(), create)), ModerationReviewService.State.PENDING);
        return outcome(submissions.submit(state));
    }

    private Outcome replay(ModerationSubmissionService.Submission existing, long author, Long commentId, Long postId, String content) {
        var original = existing.reviewCase();
        var prior = snapshot(original);
        if (original.candidate().authorId() != author || original.candidate().kind() != kind()
                || !original.candidate().content().equals(content)
                || (commentId == null ? !prior.create() || !Objects.equals(postId, prior.postId())
                                      : prior.create() || !Objects.equals(commentId, prior.id())))
            throw new IllegalArgumentException("请求标识已用于其他内容");
        return outcome(existing);
    }

    private Outcome outcome(ModerationSubmissionService.Submission submission) {
        var review = submission.reviewCase();
        if (review.state() == ModerationReviewService.State.DELETED || review.state() == ModerationReviewService.State.RESTRICTED)
            throw new IllegalStateException("评论审核未通过");
        if (review.state() == ModerationReviewService.State.PENDING)
            return new Outcome(review.candidate().id(), true, null);
        var original = snapshot(review);
        requireOpen(original.postId());
        var current = queries.lockComment(original.id());
        if (current == null || !Objects.equals(current.postId(), original.postId())
                || !Objects.equals(current.userId(), review.candidate().authorId())
                || current.moderationVersion() != review.sourceVersion()
                || !Objects.equals(current.content(), review.candidate().content()))
            throw new IllegalStateException("评论已变化或不存在");
        requireVisible(current);
        return new Outcome(review.candidate().id(), false, queries.findCommentById(original.id()));
    }

    private void requireVisible(CommentMapperCust.LockedComment current) {
        String id = current.id().toString();
        var version = new ModerationVisibility.CommentVersion(current.content(), current.moderationVersion());
        if (visibility.hiddenComments(java.util.Map.of(id, version)).contains(id))
            throw new IllegalStateException("评论已被限制或删除");
    }

    @Override public ContentRiskService.Kind kind() { return ContentRiskService.Kind.COMMENT; }

    @Override
    @Transactional
    public void apply(ModerationReviewService.Case reviewed, ModerationReviewService.Action action, ModerationPermit permit) {
        permit.require(reviewed, action);
        Snapshot s = snapshot(reviewed);
        if (!reviewed.target().equals(Long.toString(s.id())) || reviewed.sourceVersion() != s.previousVersion() + 1)
            throw new IllegalStateException("评论审核候选无效");
        // Never-published candidates can be closed even after the source has changed or disappeared.
        if (action != ModerationReviewService.Action.APPROVE
                && (reviewed.state() == ModerationReviewService.State.PENDING
                    || (reviewed.state() == ModerationReviewService.State.RESTRICTED
                        && !history.wasPublished(reviewed.candidate().id())))) return;
        requireOpen(s.postId());
        var current = queries.lockComment(s.id());
        if (action == ModerationReviewService.Action.APPROVE && s.create() && current == null) {
            if (reviewed.state() != ModerationReviewService.State.PASSED && history.wasPublished(reviewed.candidate().id()))
                throw new IllegalStateException("评论已删除，不可重新发布");
            rejectDuplicate(s.postId(), reviewed.candidate().content());
            var comment = new Comment();
            comment.setId(s.id()); comment.setPostId(s.postId()); comment.setUserId(reviewed.candidate().authorId());
            comment.setContent(reviewed.candidate().content()); comment.setCreateTime(new Date());
            comments.insert(comment);
            return;
        }
        if (action != ModerationReviewService.Action.APPROVE && s.create() && current == null) return;
        if (current == null || !Objects.equals(current.postId(), s.postId())
                || !Objects.equals(current.userId(), reviewed.candidate().authorId()))
            throw new IllegalStateException("评论已变化或不存在");
        if (action == ModerationReviewService.Action.APPROVE && !s.create()) {
            if (current.moderationVersion() == reviewed.sourceVersion()
                    && Objects.equals(current.content(), reviewed.candidate().content())
                    && reviewed.state() == ModerationReviewService.State.RESTRICTED
                    && history.wasPublished(reviewed.candidate().id())) return;
            requireVisible(current);
            if (current.moderationVersion() != s.previousVersion() || !Objects.equals(current.content(), s.previousContent())
                    || queries.updateReviewed(s.id(), reviewed.candidate().authorId(), s.previousVersion(), reviewed.candidate().content()) != 1)
                throw new IllegalStateException("评论已变化，请重新提交审核");
            return;
        }
        if (s.create() && action == ModerationReviewService.Action.APPROVE
                && reviewed.state() != ModerationReviewService.State.RESTRICTED)
            throw new IllegalStateException("评论标识冲突或发布历史不可核验");
        if (reviewed.state() == ModerationReviewService.State.PENDING
                || !history.wasPublished(reviewed.candidate().id()))
            throw new IllegalStateException("评论标识冲突或发布历史不可核验");
        if (current.moderationVersion() != reviewed.sourceVersion() || !Objects.equals(current.content(), reviewed.candidate().content()))
            throw new IllegalStateException("评论已变化，请重新提交审核");
        // Decisions hide the exact revision through the moderation visibility port; replies remain intact.
    }

    private void requireOpen(long postId) {
        if (!PostStatusEnum.OPEN.getCode().equals(queries.lockPostStatus(postId)))
            throw new IllegalStateException("帖子不存在或不可评论");
    }

    private void rejectDuplicate(long postId, String content) {
        var example = new CommentExample();
        example.createCriteria().andPostIdEqualTo(postId).andContentEqualTo(content);
        if (comments.countByExample(example) > 0) throw new BusinessException(BusinessExceptionEnum.COMMENT_CONTENT_IN);
    }

    private String encode(Snapshot snapshot) {
        try { return json.writeValueAsString(snapshot); }
        catch (Exception error) { throw new IllegalArgumentException("评论审核内容无效", error); }
    }
    private Snapshot snapshot(ModerationReviewService.Case review) {
        try { return json.readValue(review.candidatePayload(), Snapshot.class); }
        catch (Exception error) { throw new IllegalArgumentException("评论审核内容无效", error); }
    }
}
