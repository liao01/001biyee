package com.jiawa.lyw.service;

import com.jiawa.lyw.context.LoginMemberContext;
import com.jiawa.lyw.domain.CommentExample;
import com.jiawa.lyw.exception.BusinessException;
import com.jiawa.lyw.exception.BusinessExceptionEnum;
import com.jiawa.lyw.mapper.CommentMapper;
import com.jiawa.lyw.mapper.CommentMapperCust;
import com.jiawa.lyw.req.CommentDelReq;
import com.jiawa.lyw.req.CommentfinndReq;
import com.jiawa.lyw.resp.CommentResp;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.LinkedHashMap;
import com.jiawa.lyw.moderation.application.ModerationVisibility;
import com.jiawa.lyw.mapper.PostMapperCust;

@Slf4j
@Service
public class CommentService {
    @Autowired
    private CommentMapper commentMapper;

    @Autowired
    private CommentMapperCust  commentMapperCust;

    @Autowired
    private PostMapperCust postMapperCust;

    @Autowired
    private ModerationVisibility moderationVisibility;

    public List<CommentResp> findComment(CommentfinndReq req) {
        log.info("根据帖子查找全部评论开始: {}", req.getPostId());

        if (postMapperCust.findPublicDetailById(req.getPostId()) == null)
            throw new BusinessException(BusinessExceptionEnum.POST_ID_EMPTY);

        List<CommentResp> comments = commentMapperCust.findCommentByPostId(req.getPostId());

        if (comments == null) {
            comments = new ArrayList<>();
        }

        log.info("根据帖子查找全部评论结束: {}", req.getPostId());
        return visible(comments, moderationVisibility);
    }

    static List<CommentResp> visible(List<CommentResp> comments, ModerationVisibility visibility) {
        var versions = new LinkedHashMap<String, ModerationVisibility.CommentVersion>();
        for (var comment : comments) versions.put(comment.getId(),
                new ModerationVisibility.CommentVersion(comment.getCommentContent(), comment.getModerationVersion()));
        var hidden = visibility.hiddenComments(versions);
        return comments.stream().filter(comment -> !hidden.contains(comment.getId())).toList();
    }

    public String deleteComment(CommentDelReq req) {
        log.info("删除评论开始: {}", req.getId());
        if (req.getId() == null) {
            throw new BusinessException(BusinessExceptionEnum.COMMENT_CONTENT_PARAM_ERROR);
        }

        CommentExample commentExample = new CommentExample();
        commentExample.createCriteria()
                .andIdEqualTo(req.getId())
                .andUserIdEqualTo(LoginMemberContext.getId());
        int deleted = commentMapper.deleteByExample(commentExample);
        if (deleted != 1) {
            throw new BusinessException(BusinessExceptionEnum.COMMENT_OPERATION_FORBIDDEN);
        }
        log.info("删除评论结束: {}", req.getId());
        return String.valueOf(req.getId());
    }

}
