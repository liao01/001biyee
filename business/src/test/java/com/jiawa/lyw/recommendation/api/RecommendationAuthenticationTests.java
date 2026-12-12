package com.jiawa.lyw.recommendation.api;

import com.jiawa.lyw.config.SpringMvcConfig;
import com.jiawa.lyw.identity.application.CurrentMemberProvider;
import com.jiawa.lyw.identity.domain.IdentityException;
import com.jiawa.lyw.interceptor.AdminLoginInterceptor;
import com.jiawa.lyw.interceptor.LogInterceptor;
import com.jiawa.lyw.interceptor.WebLoginInterceptor;
import com.jiawa.lyw.recommendation.application.PreferenceService;
import com.jiawa.lyw.recommendation.application.RecommendationService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.junit.jupiter.SpringExtension;
import org.springframework.test.context.web.WebAppConfiguration;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ExtendWith(SpringExtension.class)
@WebAppConfiguration
@ContextConfiguration(classes = RecommendationAuthenticationTests.Config.class)
class RecommendationAuthenticationTests {
    @Autowired WebApplicationContext context;
    @MockitoBean CurrentMemberProvider member;
    @MockitoBean PreferenceService preferences;
    @MockitoBean RecommendationService recommendations;
    @MockitoBean LogInterceptor log;
    @MockitoBean AdminLoginInterceptor admin;
    MockMvc mvc;

    @BeforeEach void setup() throws Exception {
        mvc = MockMvcBuilders.webAppContextSetup(context).build();
        when(log.preHandle(any(),any(),any())).thenReturn(true);
        when(member.memberId()).thenThrow(new IdentityException("unauthenticated"));
    }

    @Test void anonymousRequestsCannotReadOrWritePreferencesOrRecommendations() throws Exception {
        mvc.perform(get("/web/recommendations/preferences")).andExpect(status().isUnauthorized());
        mvc.perform(put("/web/recommendations/preferences").contentType("application/json").content("{}"))
                .andExpect(status().isUnauthorized());
        mvc.perform(get("/web/recommendations")).andExpect(status().isUnauthorized());
        verifyNoInteractions(preferences, recommendations);
    }

    @Configuration @EnableWebMvc
    @Import({PreferenceController.class, RecommendationController.class, PreferenceExceptionHandler.class,
            SpringMvcConfig.class, WebLoginInterceptor.class})
    static class Config { }
}
