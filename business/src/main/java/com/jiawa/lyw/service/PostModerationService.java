package com.jiawa.lyw.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jiawa.lyw.context.LoginMemberContext;
import com.jiawa.lyw.enums.PostStatusEnum;
import com.jiawa.lyw.mapper.PostMapper;
import com.jiawa.lyw.mapper.PostMapperCust;
import com.jiawa.lyw.moderation.application.ContentRiskService;
import com.jiawa.lyw.moderation.application.ModerationPermit;
import com.jiawa.lyw.moderation.application.ModerationReviewService;
import com.jiawa.lyw.moderation.application.ModerationSubmissionService;
import com.jiawa.lyw.moderation.application.ModerationTarget;
import com.jiawa.lyw.moderation.application.ModerationPublicationHistory;
import com.jiawa.lyw.req.PostReq;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.io.IOException;
import java.util.List;

@Service
public class PostModerationService implements ModerationTarget {
    private final ModerationSubmissionService submissions;
    private final PostService posts;
    private final PostCategoryService categories;
    private final ObjectMapper json;
    @Autowired private PostMapper postMapper;
    @Autowired private PostMapperCust postMapperCust;
    @Autowired private ApplicationEventPublisher events;
    @Autowired private ModerationPublicationHistory history;
    public record Payload(PostReq request) { }

    public PostModerationService(ModerationSubmissionService submissions, PostService posts,
                                 PostCategoryService categories, ObjectMapper json) {
        this.submissions = submissions; this.posts = posts; this.categories = categories; this.json = json;
    }

    @Transactional
    public ModerationSubmissionService.Submission submit(PostReq req) {
        if (req == null || req.getCommandId() == null || req.getTitle() == null || req.getTitle().isBlank()
                || req.getContent() == null || req.getContent().isBlank()) throw new IllegalArgumentException("帖子内容无效");
        long actor = LoginMemberContext.getId();
        categories.requireEnabled(req.getCategoryCode());
        validateImages(req);
        long postId = postId(req.getCommandId());
        try {
            var candidate = new ContentRiskService.Candidate(req.getCommandId(), actor, kind(), req.getTitle(), req.getContent());
            return submissions.submitRequiringImageReview(new ModerationReviewService.Case(candidate, Long.toString(postId), 0,
                    json.writeValueAsString(new Payload(req)), ModerationReviewService.State.PENDING));
        } catch (com.fasterxml.jackson.core.JsonProcessingException e) { throw new IllegalArgumentException("审核候选无效"); }
    }
    public boolean publiclyVisible(ModerationReviewService.Case reviewed) {
        if (reviewed.state() != ModerationReviewService.State.APPROVED) return false;
        var candidate = reviewed.candidate();
        var current = postMapper.selectByPrimaryKey(postId(candidate.id()));
        return current != null && java.util.Objects.equals(current.getUserId(), candidate.authorId())
                && PostStatusEnum.OPEN.getCode().equals(current.getStatus())
                && candidate.title().equals(current.getTitle()) && candidate.content().equals(current.getContent());
    }

    private static long postId(java.util.UUID commandId) {
        long id = commandId.getMostSignificantBits() & Long.MAX_VALUE;
        return id == 0 ? 1 : id;
    }
    private static List<PostImageInput.Image> validateImages(PostReq req) {
        if (req.getImages() == null || req.getImages().isEmpty() || req.getImages().size() > 8)
            throw new IllegalArgumentException("图片数量无效");
        var decoded = req.getImages().stream().map(image -> PostImageInput.decode(image.getImageUrl())).toList();
        if (decoded.stream().mapToLong(image -> image.bytes().length).sum() > 4L * 1024 * 1024)
            throw new IllegalArgumentException("图片总大小不能超过 4 MiB");
        return decoded;
    }
    private PostReq request(ModerationReviewService.Case reviewed) {
        try {
            var req = json.readValue(reviewed.candidatePayload(), Payload.class).request();
            if (req == null || !reviewed.candidate().id().equals(req.getCommandId())
                    || reviewed.sourceVersion() != 0 || !reviewed.target().equals(Long.toString(postId(req.getCommandId())))
                    || !reviewed.candidate().title().equals(req.getTitle()) || !reviewed.candidate().content().equals(req.getContent()))
                throw new IllegalArgumentException("审核候选无效");
            if (req.getImages() == null || req.getImages().isEmpty() || req.getImages().size() > 8)
                throw new IllegalArgumentException("审核附件无效");
            return req;
        } catch (com.fasterxml.jackson.core.JsonProcessingException e) { throw new IllegalArgumentException("审核候选无效"); }
    }
    @Override public ContentRiskService.Kind kind() { return ContentRiskService.Kind.POST; }
    @Override @Transactional(rollbackFor = Exception.class)
    public void apply(ModerationReviewService.Case reviewed, ModerationReviewService.Action action, ModerationPermit permit) {
        permit.require(reviewed, action);
        if (reviewed.candidate().kind() != kind()) throw new IllegalArgumentException("审核候选无效");
        var req = request(reviewed);
        validateImages(req);
        long id = postId(req.getCommandId()), actor = reviewed.candidate().authorId();
        if (reviewed.state() == ModerationReviewService.State.PENDING && action != ModerationReviewService.Action.APPROVE) return;
        // An unpublished case owns no post, even if another command maps to the same numeric ID.
        if (action == ModerationReviewService.Action.DELETE && reviewed.state() == ModerationReviewService.State.RESTRICTED
                && !history.wasApproved(reviewed.candidate().id())) return;
        var existing = postMapper.selectByPrimaryKey(id);
        if (action == ModerationReviewService.Action.APPROVE && existing == null) {
            if (reviewed.state().withdrawn()
                    && (history == null || history.wasApproved(reviewed.candidate().id())))
                throw new IllegalStateException("已发布帖子不存在或历史不可用");
            try { posts.saveApproved(req, actor, id); }
            catch (IOException error) { throw new IllegalStateException("图片保存失败", error); }
            return;
        }
        if (existing == null) throw new IllegalStateException("帖子不存在");
        if (reviewed.state() == ModerationReviewService.State.PENDING || history == null
                || !history.wasApproved(reviewed.candidate().id())
                || !java.util.Objects.equals(existing.getCategoryCode(), req.getCategoryCode()))
            throw new IllegalStateException("帖子标识冲突或发布历史不可核验");
        String status = switch (action) {
            case APPROVE -> PostStatusEnum.OPEN.getCode();
            case RESTRICT -> PostStatusEnum.GRASS.getCode();
            case DELETE -> PostStatusEnum.DELETE.getCode();
        };
        // 恢复已删除帖子时只接受删除状态，避免把作者自行删除前的其他状态一并改写。
        String hidden = reviewed.state() == ModerationReviewService.State.DELETED ? PostStatusEnum.DELETE.getCode() : PostStatusEnum.GRASS.getCode();
        String live = reviewed.state() == ModerationReviewService.State.DELETED ? hidden : PostStatusEnum.OPEN.getCode();
        if (postMapperCust.moderateExactPost(id, actor, status, live, hidden, req.getTitle(), req.getContent()) != 1)
            throw new IllegalStateException("帖子已变更或不存在");
        if (action != ModerationReviewService.Action.APPROVE) events.publishEvent(new PublicPostDeleted(id));
    }
    private static void requireReviewable(ModerationReviewService.Case reviewed) {
        if (reviewed == null || reviewed.candidate().kind() != ContentRiskService.Kind.POST
                || (reviewed.state() != ModerationReviewService.State.PENDING && reviewed.state() != ModerationReviewService.State.RESTRICTED))
            throw new IllegalArgumentException("审核附件不可用");
    }
    @Override public int attachmentCount(ModerationReviewService.Case reviewed) {
        if (reviewed == null || reviewed.candidate().kind() != ContentRiskService.Kind.POST)
            throw new IllegalArgumentException("审核附件不可用");
        if (com.jiawa.lyw.moderation.application.ReportSource.legacy(reviewed)) return 0;
        return request(reviewed).getImages().size();
    }
    @Override public Attachment attachment(ModerationReviewService.Case reviewed, int index) {
        requireReviewable(reviewed);
        return reportedImage(reviewed,index);
    }
    Attachment reportedImage(ModerationReviewService.Case reviewed, int index) {
        var images = request(reviewed).getImages();
        if (index < 0 || index >= images.size()) throw new IllegalArgumentException("审核附件不存在");
        var image = PostImageInput.decode(images.get(index).getImageUrl());
        String type = switch (image.suffix()) { case ".png" -> "image/png"; case ".jpg" -> "image/jpeg"; case ".gif" -> "image/gif"; case ".webp" -> "image/webp"; default -> throw new IllegalArgumentException("审核附件无效"); };
        return new Attachment(type, image.bytes());
    }
}
