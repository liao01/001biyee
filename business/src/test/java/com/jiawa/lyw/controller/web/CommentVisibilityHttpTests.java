package com.jiawa.lyw.controller.web;

import com.jiawa.lyw.controller.ControllerExceptionHandler;
import com.jiawa.lyw.mapper.CommentMapperCust;
import com.jiawa.lyw.mapper.PostImageMapper;
import com.jiawa.lyw.mapper.PostMapperCust;
import com.jiawa.lyw.mapper.UserActionMapper;
import com.jiawa.lyw.moderation.application.ModerationVisibility;
import com.jiawa.lyw.resp.CommentResp;
import com.jiawa.lyw.resp.PostResp;
import com.jiawa.lyw.service.CommentService;
import com.jiawa.lyw.service.PostDetailService;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.List;
import java.util.Set;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class CommentVisibilityHttpTests {
    @Test
    void bothPublicReadersHideOnlyRestrictedCurrentRevision() throws Exception {
        var postMapper = mock(PostMapperCust.class);
        var commentMapper = mock(CommentMapperCust.class);
        var imageMapper = mock(PostImageMapper.class);
        var actions = mock(UserActionMapper.class);
        var post = new PostResp(); post.setPostId("42"); post.setUserId("7");
        when(postMapper.findPublicDetailById(42L)).thenReturn(post);
        var visible = new CommentResp(); visible.setId("501"); visible.setCommentContent("测试数据-可见"); visible.setModerationVersion(2);
        var hidden = new CommentResp(); hidden.setId("502"); hidden.setCommentContent("测试数据-受限"); hidden.setModerationVersion(3);
        when(commentMapper.findCommentByPostId(42L)).thenReturn(List.of(visible, hidden));
        when(imageMapper.selectByExample(any())).thenReturn(List.of());
        when(actions.countByExample(any())).thenReturn(0L);
        ModerationVisibility visibility = versions -> {
            org.junit.jupiter.api.Assertions.assertEquals(new ModerationVisibility.CommentVersion("测试数据-受限", 3), versions.get("502"));
            return Set.of("502");
        };
        var comments = new CommentService();
        ReflectionTestUtils.setField(comments, "commentMapperCust", commentMapper);
        ReflectionTestUtils.setField(comments, "postMapperCust", postMapper);
        ReflectionTestUtils.setField(comments, "moderationVisibility", visibility);
        var detail = new PostDetailService();
        ReflectionTestUtils.setField(detail, "postMapperCust", postMapper);
        ReflectionTestUtils.setField(detail, "commentMapperCust", commentMapper);
        ReflectionTestUtils.setField(detail, "moderationVisibility", visibility);
        ReflectionTestUtils.setField(detail, "postImageMapper", imageMapper);
        ReflectionTestUtils.setField(detail, "userActionMapper", actions);
        var commentController = new CommentController(); ReflectionTestUtils.setField(commentController, "commentService", comments);
        var postController = new PostController(); ReflectionTestUtils.setField(postController, "postDetailService", detail);
        var mvc = MockMvcBuilders.standaloneSetup(commentController, postController).setControllerAdvice(new ControllerExceptionHandler()).build();
        mvc.perform(get("/web/comment/findall-comment").param("postId", "42"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.content.length()").value(1))
                .andExpect(jsonPath("$.content[0].id").value("501"))
                .andExpect(jsonPath("$.content[0].moderationVersion").doesNotExist());
        mvc.perform(get("/web/post/detail").param("postId", "42"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.content.comments.length()").value(1))
                .andExpect(jsonPath("$.content.comments[0].id").value("501"));
    }

    @Test
    void privateOrMissingPostCannotExposeCommentsThroughLegacyEndpoint() throws Exception {
        var postMapper = mock(PostMapperCust.class);
        var commentMapper = mock(CommentMapperCust.class);
        var service = new CommentService();
        ReflectionTestUtils.setField(service, "commentMapperCust", commentMapper);
        ReflectionTestUtils.setField(service, "postMapperCust", postMapper);
        var controller = new CommentController(); ReflectionTestUtils.setField(controller, "commentService", service);
        var mvc = MockMvcBuilders.standaloneSetup(controller).setControllerAdvice(new ControllerExceptionHandler()).build();
        mvc.perform(get("/web/comment/findall-comment").param("postId", "42"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.success").value(false));
        verify(commentMapper, never()).findCommentByPostId(any());
    }
}
