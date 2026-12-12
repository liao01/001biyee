package com.jiawa.lyw.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jiawa.lyw.context.LoginMemberContext;
import com.jiawa.lyw.moderation.application.ModerationSubmissionService;
import com.jiawa.lyw.req.PostReq;
import com.jiawa.lyw.resp.MemberLoginResp;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import java.util.List;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class PostModerationTests {
    @AfterEach void clear() { LoginMemberContext.removeMember(); }

    @Test void historicalCasesExposeOnlyAttachmentCount() throws Exception {
        var submission = mock(ModerationSubmissionService.class);
        var service = new PostModerationService(submission, mock(PostService.class), mock(PostCategoryService.class), new ObjectMapper());
        var actor = new MemberLoginResp(); actor.setId(42L); LoginMemberContext.setMember(actor);
        var request = new PostReq(); request.setCommandId(UUID.randomUUID()); request.setTitle("测试标题");
        request.setContent("测试正文"); request.setCategoryCode("CITY_WALK");
        var image = new PostReq.PostImage(); image.setImageUrl(PostImageInputTests.png()); request.setImages(List.of(image));
        service.submit(request);
        var captured = org.mockito.ArgumentCaptor.forClass(com.jiawa.lyw.moderation.application.ModerationReviewService.Case.class);
        verify(submission).submitRequiringImageReview(captured.capture());
        var pending = captured.getValue();
        for (var state : com.jiawa.lyw.moderation.application.ModerationReviewService.State.values()) {
            var entry = new com.jiawa.lyw.moderation.application.ModerationReviewService.Case(pending.candidate(), pending.target(), pending.sourceVersion(), pending.candidatePayload(), state);
            assertEquals(1, service.attachmentCount(entry));
            if (state == com.jiawa.lyw.moderation.application.ModerationReviewService.State.PENDING || state == com.jiawa.lyw.moderation.application.ModerationReviewService.State.RESTRICTED)
                assertTrue(service.attachment(entry, 0).bytes().length > 0);
            else assertThrows(IllegalArgumentException.class, () -> service.attachment(entry, 0));
        }
    }

    @Test void adminHistoryListsImagesButDeniesHistoricalImageBytes() throws Exception {
        new com.jiawa.lyw.Util.JwtUtil("moderation-test-signing-secret-at-least-32-bytes");
        var submission = mock(ModerationSubmissionService.class);
        var service = new PostModerationService(submission, mock(PostService.class), mock(PostCategoryService.class), new ObjectMapper());
        var actor = new MemberLoginResp(); actor.setId(42L); LoginMemberContext.setMember(actor);
        var req = new PostReq(); req.setCommandId(UUID.randomUUID()); req.setTitle("测试标题"); req.setContent("测试正文"); req.setCategoryCode("CITY_WALK");
        var image = new PostReq.PostImage(); image.setImageUrl(PostImageInputTests.png()); req.setImages(List.of(image)); service.submit(req);
        var captured = org.mockito.ArgumentCaptor.forClass(com.jiawa.lyw.moderation.application.ModerationReviewService.Case.class);
        verify(submission).submitRequiringImageReview(captured.capture()); var original = captured.getValue();
        var store = mock(com.jiawa.lyw.moderation.infrastructure.ModerationStore.class);
        @SuppressWarnings("unchecked") var targets = (org.springframework.beans.factory.ObjectProvider<com.jiawa.lyw.moderation.application.ModerationTarget>) mock(org.springframework.beans.factory.ObjectProvider.class);
        when(targets.orderedStream()).thenAnswer(ignored -> java.util.stream.Stream.of(service));
        var mvc = org.springframework.test.web.servlet.setup.MockMvcBuilders.standaloneSetup(new com.jiawa.lyw.moderation.api.ModerationAdminController(store, mock(com.jiawa.lyw.moderation.application.ModerationReviewService.class), targets)).addInterceptors(new com.jiawa.lyw.interceptor.AdminLoginInterceptor()).build();
        var token = com.jiawa.lyw.Util.JwtUtil.createLoginToken(java.util.Map.of("id", 7L, "LoginName", "审核测试员"));
        for (var state : com.jiawa.lyw.moderation.application.ModerationReviewService.State.values()) {
            var entry = new com.jiawa.lyw.moderation.application.ModerationReviewService.Case(original.candidate(), original.target(), 0, original.candidatePayload(), state);
            var assessment = new com.jiawa.lyw.moderation.application.ContentRiskService.Assessment(entry.candidate(), com.jiawa.lyw.moderation.application.ContentRiskService.Risk.UNKNOWN, "审核", "");
            var item = new ModerationSubmissionService.Submission(entry, assessment, java.time.Instant.now());
            when(store.find(req.getCommandId())).thenReturn(java.util.Optional.of(item));
            when(store.page(eq(state), eq(50), isNull(), any())).thenAnswer(invocation -> {
                @SuppressWarnings("unchecked") var projection = (java.util.function.Function<ModerationSubmissionService.Submission, Object>) invocation.getArgument(3);
                return new com.jiawa.lyw.moderation.infrastructure.ModerationStore.Page<>(List.of(projection.apply(item)), null);
            });
            boolean preview = state == com.jiawa.lyw.moderation.application.ModerationReviewService.State.PENDING || state == com.jiawa.lyw.moderation.application.ModerationReviewService.State.RESTRICTED;
            mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/admin/moderation/cases").param("state", state.name()).header("token", token))
                    .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isOk())
                    .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.content.items[0].attachmentCount").value(1))
                    .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.content.items[0].attachmentsAvailable").value(preview));
            mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/admin/moderation/cases/" + req.getCommandId() + "/attachments/0").header("token", token))
                    .andExpect(preview ? org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isOk() : org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isConflict());
        }
    }

    @Test void imagePostIsSubmittedForReviewWithoutPublicWrite() throws Exception {
        var submission = mock(ModerationSubmissionService.class);
        var posts = mock(PostService.class);
        var categories = mock(PostCategoryService.class);
        var service = new PostModerationService(submission, posts, categories, new ObjectMapper());
        var actor = new MemberLoginResp(); actor.setId(42L); LoginMemberContext.setMember(actor);
        var request = new PostReq(); request.setCommandId(UUID.randomUUID()); request.setTitle("测试标题");
        request.setContent("测试正文"); request.setCategoryCode("CITY_WALK");
        var image = new PostReq.PostImage(); image.setImageUrl(PostImageInputTests.png());
        request.setImages(List.of(image));
        service.submit(request);
        verify(submission).submitRequiringImageReview(any());
        verifyNoInteractions(posts);
    }

    @Test void externalImageIsRejectedBeforeReviewOrPublicWrite() {
        var submission = mock(ModerationSubmissionService.class);
        var posts = mock(PostService.class);
        var service = new PostModerationService(submission, posts, mock(PostCategoryService.class), new ObjectMapper());
        var actor = new MemberLoginResp(); actor.setId(42L); LoginMemberContext.setMember(actor);
        var request = new PostReq(); request.setCommandId(UUID.randomUUID()); request.setTitle("测试标题");
        request.setContent("测试正文"); request.setCategoryCode("CITY_WALK");
        var image = new PostReq.PostImage(); image.setImageUrl("https://example.invalid/image.png");
        request.setImages(List.of(image));
        assertThrows(IllegalArgumentException.class, () -> service.submit(request));
        verifyNoInteractions(submission, posts);
    }
}
