package com.jiawa.lyw.controller.web;

import com.jiawa.lyw.context.LoginMemberContext;
import com.jiawa.lyw.controller.ControllerExceptionHandler;
import com.jiawa.lyw.domain.Comment;
import com.jiawa.lyw.domain.CommentExample;
import com.jiawa.lyw.mapper.CommentMapper;
import com.jiawa.lyw.mapper.CommentMapperCust;
import com.jiawa.lyw.resp.CommentResp;
import com.jiawa.lyw.resp.MemberLoginResp;
import com.jiawa.lyw.service.CommentService;
import com.jiawa.lyw.service.CommentModerationService;
import com.jiawa.lyw.moderation.application.ModerationSubmissionService;
import com.jiawa.lyw.moderation.application.ModerationReviewService;
import com.jiawa.lyw.moderation.application.ContentRiskService;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Instant;
import java.util.Optional;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.validation.beanvalidation.LocalValidatorFactoryBean;

import java.util.Date;
import java.util.concurrent.atomic.AtomicReference;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ExtendWith(MockitoExtension.class)
class CommentControllerTests {

    private static final long COMMENT_ID = 900L;
    private static final long COMMENT_AUTHOR_ID = 200L;

    private MockMvc mockMvc;

    @Mock
    private CommentMapper commentMapper;

    @Mock
    private CommentMapperCust commentMapperCust;

    @Mock
    private ModerationSubmissionService moderation;

    @BeforeEach
    void setUp() {
        CommentService commentService = new CommentService();
        ReflectionTestUtils.setField(commentService, "commentMapper", commentMapper);
        ReflectionTestUtils.setField(commentService, "commentMapperCust", commentMapperCust);

        CommentController commentController = new CommentController();
        ReflectionTestUtils.setField(commentController, "commentService", commentService);
        ReflectionTestUtils.setField(commentController, "commentModerationService",
                new CommentModerationService(commentMapper, commentMapperCust, moderation, new ObjectMapper(), org.mockito.Mockito.mock(com.jiawa.lyw.moderation.application.ModerationPublicationHistory.class), entries -> java.util.Set.of()));

        LocalValidatorFactoryBean validator = new LocalValidatorFactoryBean();
        validator.afterPropertiesSet();

        mockMvc = MockMvcBuilders.standaloneSetup(commentController)
                .setControllerAdvice(new ControllerExceptionHandler())
                .setValidator(validator)
                .build();
    }

    @AfterEach
    void tearDown() {
        LoginMemberContext.removeMember();
    }

    @Test
    void updateShouldRejectAUserWhoDoesNotOwnTheComment() throws Exception {
        loginAs(100L, "other-user");
        when(moderation.find(any())).thenReturn(Optional.empty());
        when(commentMapper.selectByPrimaryKey(COMMENT_ID)).thenReturn(storedComment("old content"));

        mockMvc.perform(post("/web/comment/update-comment")
                        .contentType("application/json")
                        .content("""
                                {
                                  "id": 900,
                                  "userId": 200,
                                  "commandId": "0f00a000-0000-4000-8000-000000000001",
                                  "content": "forged update"
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.message").value("评论不存在或无权操作"));
    }

    @Test
    void deleteShouldRejectAUserWhoDoesNotOwnTheComment() throws Exception {
        loginAs(100L, "post-author");
        when(commentMapper.deleteByExample(any(CommentExample.class)))
                .thenAnswer(invocation -> matchesStoredComment(invocation.getArgument(0)) ? 1 : 0);

        mockMvc.perform(post("/web/comment/del-comment")
                        .contentType("application/json")
                        .content("""
                                {
                                  "id": 900,
                                  "userId": 200
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.message").value("评论不存在或无权操作"));
    }

    @Test
    void saveShouldIgnoreClientUserIdAndReturnTheCanonicalComment() throws Exception {
        loginAs(COMMENT_AUTHOR_ID, "comment-author");
        when(moderation.find(any())).thenReturn(Optional.empty());
        when(commentMapperCust.lockPostStatus(300L)).thenReturn("1");
        when(moderation.submit(any())).thenAnswer(invocation -> pending(invocation.getArgument(0)));

        mockMvc.perform(post("/web/comment/save-comment")
                        .contentType("application/json")
                        .content("""
                                {
                                  "postId": 300,
                                  "userId": 999,
                                  "commandId": "0f00a000-0000-4000-8000-000000000002",
                                  "content": "canonical content"
                                }
                                """))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.content.pendingReview").value(true));
        org.mockito.Mockito.verify(commentMapper, org.mockito.Mockito.never()).insert(any());
    }

    @Test
    void updateShouldReturnTheCanonicalCommentForItsAuthor() throws Exception {
        loginAs(COMMENT_AUTHOR_ID, "comment-author");
        when(moderation.find(any())).thenReturn(Optional.empty());
        when(commentMapper.selectByPrimaryKey(COMMENT_ID)).thenReturn(storedComment("old content"));
        when(commentMapperCust.lockPostStatus(300L)).thenReturn("1");
        when(commentMapperCust.lockComment(COMMENT_ID)).thenReturn(new CommentMapperCust.LockedComment(COMMENT_ID, 300L, COMMENT_AUTHOR_ID, "old content", 0));
        when(moderation.submit(any())).thenAnswer(invocation -> pending(invocation.getArgument(0)));

        mockMvc.perform(post("/web/comment/update-comment")
                        .contentType("application/json")
                        .content("""
                                {
                                  "id": 900,
                                  "userId": 999,
                                  "commandId": "0f00a000-0000-4000-8000-000000000003",
                                  "content": "updated content"
                                }
                                """))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.content.pendingReview").value(true));
        org.mockito.Mockito.verify(commentMapperCust, org.mockito.Mockito.never()).updateReviewed(any(), org.mockito.ArgumentMatchers.anyLong(), org.mockito.ArgumentMatchers.anyLong(), org.mockito.ArgumentMatchers.anyString());
    }

    @Test
    void deleteShouldReturnTheDeletedCommentIdForItsAuthor() throws Exception {
        loginAs(COMMENT_AUTHOR_ID, "comment-author");
        when(commentMapper.deleteByExample(any(CommentExample.class)))
                .thenAnswer(invocation -> matchesStoredComment(invocation.getArgument(0)) ? 1 : 0);

        mockMvc.perform(post("/web/comment/del-comment")
                        .contentType("application/json")
                        .content("""
                                {
                                  "id": 900,
                                  "userId": 999
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.content").value("900"));
    }

    private boolean matchesStoredComment(CommentExample example) {
        return example.getOredCriteria().stream().anyMatch(criteria -> {
            boolean idMatches = criteria.getAllCriteria().stream()
                    .filter(criterion -> "id =".equals(criterion.getCondition()))
                    .anyMatch(criterion -> Long.valueOf(COMMENT_ID).equals(criterion.getValue()));
            boolean hasUserCriterion = criteria.getAllCriteria().stream()
                    .anyMatch(criterion -> "user_id =".equals(criterion.getCondition()));
            boolean userMatches = criteria.getAllCriteria().stream()
                    .filter(criterion -> "user_id =".equals(criterion.getCondition()))
                    .anyMatch(criterion -> Long.valueOf(COMMENT_AUTHOR_ID).equals(criterion.getValue()));
            return idMatches && (!hasUserCriterion || userMatches);
        });
    }

    private ModerationSubmissionService.Submission pending(ModerationReviewService.Case candidate) {
        return new ModerationSubmissionService.Submission(candidate,
                new ContentRiskService.Assessment(candidate.candidate(), ContentRiskService.Risk.UNKNOWN, "待审核", ""), Instant.EPOCH);
    }

    private CommentResp canonicalComment(Comment comment) {
        CommentResp response = new CommentResp();
        response.setId(String.valueOf(comment.getId()));
        response.setUserId(String.valueOf(comment.getUserId()));
        response.setMembername("comment-author");
        response.setAvatar("/avatar/author.png");
        response.setCommentContent(comment.getContent());
        response.setCommentTime(new Date(1_700_000_000_000L));
        return response;
    }

    private Comment storedComment(String content) {
        Comment comment = new Comment();
        comment.setId(COMMENT_ID);
        comment.setPostId(300L);
        comment.setUserId(COMMENT_AUTHOR_ID);
        comment.setContent(content);
        comment.setCreateTime(new Date(1_700_000_000_000L));
        return comment;
    }

    private void loginAs(Long id, String name) {
        MemberLoginResp member = new MemberLoginResp();
        member.setId(id);
        member.setName(name);
        LoginMemberContext.setMember(member);
    }
}
