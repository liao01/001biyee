package com.jiawa.lyw.moderation.api;

import com.jiawa.lyw.Util.JwtUtil;
import com.jiawa.lyw.interceptor.AdminLoginInterceptor;
import com.jiawa.lyw.moderation.application.ModerationReviewService;
import com.jiawa.lyw.moderation.infrastructure.ModerationStore;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.Map;
import java.util.UUID;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class ModerationAdminControllerTests {
    @Test
    void historyReportsImageCountWithoutOfferingPrivatePreview() {
        var candidate = new com.jiawa.lyw.moderation.application.ContentRiskService.Candidate(UUID.randomUUID(), 7, com.jiawa.lyw.moderation.application.ContentRiskService.Kind.POST, "测试", "正文");
        var entry = new ModerationReviewService.Case(candidate, "123", 0, "{}", ModerationReviewService.State.APPROVED);
        var assessment = new com.jiawa.lyw.moderation.application.ContentRiskService.Assessment(candidate, com.jiawa.lyw.moderation.application.ContentRiskService.Risk.UNKNOWN, "review", "");
        var view = ModerationAdminController.CaseView.from(new com.jiawa.lyw.moderation.application.ModerationSubmissionService.Submission(entry, assessment, java.time.Instant.now()), 1);
        org.junit.jupiter.api.Assertions.assertEquals(1, view.attachmentCount());
        org.junit.jupiter.api.Assertions.assertFalse(view.attachmentsAvailable());
    }
    @Test
    void pendingProjectionNeverReturnsPrivateImagePayload() throws Exception {
        new JwtUtil("moderation-test-signing-secret-at-least-32-bytes");
        var store = mock(ModerationStore.class);
        var review = mock(ModerationReviewService.class);
        @SuppressWarnings("unchecked") var targets = (org.springframework.beans.factory.ObjectProvider<com.jiawa.lyw.moderation.application.ModerationTarget>) mock(org.springframework.beans.factory.ObjectProvider.class);
        var target = mock(com.jiawa.lyw.moderation.application.ModerationTarget.class);
        var candidate = new com.jiawa.lyw.moderation.application.ContentRiskService.Candidate(UUID.randomUUID(), 7, com.jiawa.lyw.moderation.application.ContentRiskService.Kind.POST, "测试", "正文");
        var entry = new ModerationReviewService.Case(candidate, "123", 0, "{\"imageUrl\":\"data:image/png;base64,PRIVATE\"}", ModerationReviewService.State.PENDING);
        var item = new com.jiawa.lyw.moderation.application.ModerationSubmissionService.Submission(entry, new com.jiawa.lyw.moderation.application.ContentRiskService.Assessment(candidate, com.jiawa.lyw.moderation.application.ContentRiskService.Risk.UNKNOWN, "review", ""), java.time.Instant.now());
        when(targets.orderedStream()).thenAnswer(invocation -> java.util.stream.Stream.of(target));
        when(target.kind()).thenReturn(candidate.kind());
        when(target.attachmentCount(entry)).thenReturn(1);
        when(store.page(org.mockito.ArgumentMatchers.eq(ModerationReviewService.State.PENDING), org.mockito.ArgumentMatchers.eq(50), org.mockito.ArgumentMatchers.isNull(), org.mockito.ArgumentMatchers.any())).thenAnswer(invocation -> {
            @SuppressWarnings("unchecked") var projection = (java.util.function.Function<com.jiawa.lyw.moderation.application.ModerationSubmissionService.Submission, Object>) invocation.getArgument(3);
            return new ModerationStore.Page<>(java.util.List.of(projection.apply(item)), null);
        });
        var mvc = MockMvcBuilders.standaloneSetup(new ModerationAdminController(store, review, targets)).addInterceptors(new AdminLoginInterceptor()).build();
        mvc.perform(get("/admin/moderation/cases")).andExpect(status().isUnauthorized());
        verifyNoInteractions(store);
        var token = JwtUtil.createLoginToken(Map.of("id", 7L, "LoginName", "审核测试员"));
        mvc.perform(get("/admin/moderation/cases").header("token", token)).andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.content.items[0].attachmentCount").value(1))
                .andExpect(jsonPath("$.content.items[0].attachmentsAvailable").value(true))
                .andExpect(content().string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("data:image"))))
                .andExpect(content().string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("PRIVATE"))));
    }
    @Test
    void attachmentsRequireAdminAndCannotBeCached() throws Exception {
        new JwtUtil("moderation-test-signing-secret-at-least-32-bytes");
        var store = mock(ModerationStore.class);
        var review = mock(ModerationReviewService.class);
        @SuppressWarnings("unchecked") var targets = (org.springframework.beans.factory.ObjectProvider<com.jiawa.lyw.moderation.application.ModerationTarget>) mock(org.springframework.beans.factory.ObjectProvider.class);
        var target = mock(com.jiawa.lyw.moderation.application.ModerationTarget.class);
        var id = UUID.randomUUID();
        var candidate = new com.jiawa.lyw.moderation.application.ContentRiskService.Candidate(id, 7, com.jiawa.lyw.moderation.application.ContentRiskService.Kind.POST, "test", "test");
        var entry = new ModerationReviewService.Case(candidate, "123", 0, "{}", ModerationReviewService.State.PENDING);
        var assessment = new com.jiawa.lyw.moderation.application.ContentRiskService.Assessment(candidate, com.jiawa.lyw.moderation.application.ContentRiskService.Risk.UNKNOWN, "review", "");
        when(store.find(id)).thenReturn(java.util.Optional.of(new com.jiawa.lyw.moderation.application.ModerationSubmissionService.Submission(entry, assessment, java.time.Instant.now())));
        when(targets.orderedStream()).thenAnswer(invocation -> java.util.stream.Stream.of(target));
        when(target.kind()).thenReturn(candidate.kind());
        when(target.attachment(entry, 0)).thenReturn(new com.jiawa.lyw.moderation.application.ModerationTarget.Attachment("image/png", new byte[]{1, 2}));
        var mvc = MockMvcBuilders.standaloneSetup(new ModerationAdminController(store, review, targets)).addInterceptors(new AdminLoginInterceptor()).build();
        String url = "/admin/moderation/cases/" + id + "/attachments/0";
        mvc.perform(get(url)).andExpect(status().isUnauthorized());
        verifyNoInteractions(store);
        var token = JwtUtil.createLoginToken(Map.of("id", 7L, "LoginName", "审核测试员"));
        mvc.perform(get(url).header("token", token)).andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andExpect(content().bytes(new byte[]{1, 2}));
    }
    @Test
    void reviewOptionsRequireAnAdministratorAndAreNotCached() throws Exception {
        new JwtUtil("moderation-test-signing-secret-at-least-32-bytes");
        var store = mock(ModerationStore.class);
        var review = mock(ModerationReviewService.class);
        var targets = mock(org.springframework.beans.factory.ObjectProvider.class);
        var mvc = MockMvcBuilders.standaloneSetup(new ModerationAdminController(store, review, targets))
                .addInterceptors(new AdminLoginInterceptor()).build();

        mvc.perform(get("/admin/moderation/options")).andExpect(status().isUnauthorized());
        verifyNoInteractions(store, review);
        var token = JwtUtil.createLoginToken(Map.of("id", 7L, "LoginName", "审核测试员"));
        mvc.perform(get("/admin/moderation/options").header("token", token))
                .andExpect(status().isOk()).andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.content.actions[0].code").value("APPROVE"))
                .andExpect(jsonPath("$.content.allowedActions.RESTRICTED").value(org.hamcrest.Matchers.containsInAnyOrder("APPROVE", "DELETE")))
                .andExpect(jsonPath("$.content.allowedActions.DELETED").isEmpty())
                .andExpect(jsonPath("$.content.allowedActions.APPROVED").value(org.hamcrest.Matchers.containsInAnyOrder("RESTRICT", "DELETE")))
                .andExpect(jsonPath("$.content.allowedActions.PENDING").value(org.hamcrest.Matchers.containsInAnyOrder("APPROVE", "RESTRICT", "DELETE")))
                .andExpect(jsonPath("$.content.allowedActions.PASSED").value(org.hamcrest.Matchers.containsInAnyOrder("RESTRICT", "DELETE")));
    }
}
