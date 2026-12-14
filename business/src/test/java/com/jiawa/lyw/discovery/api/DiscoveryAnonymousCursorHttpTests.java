package com.jiawa.lyw.discovery.api;

import com.fasterxml.jackson.databind.json.JsonMapper;
import com.jiawa.lyw.config.SpringMvcConfig;
import com.jiawa.lyw.discovery.application.DiscoveryIndex;
import com.jiawa.lyw.discovery.application.DiscoverySearch;
import com.jiawa.lyw.discovery.application.DiscoveryVisibility;
import com.jiawa.lyw.identity.application.CurrentMemberProvider;
import com.jiawa.lyw.identity.domain.IdentityException;
import com.jiawa.lyw.interceptor.AdminLoginInterceptor;
import com.jiawa.lyw.interceptor.LogInterceptor;
import com.jiawa.lyw.interceptor.WebLoginInterceptor;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.junit.jupiter.SpringExtension;
import org.springframework.test.context.web.WebAppConfiguration;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;

import java.util.List;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ExtendWith(SpringExtension.class)
@WebAppConfiguration
@ContextConfiguration(classes = DiscoveryAnonymousCursorHttpTests.Config.class)
class DiscoveryAnonymousCursorHttpTests {
    @Autowired WebApplicationContext context;
    @Autowired DiscoverySearch search;
    @MockitoBean DiscoveryIndex index;
    @MockitoBean DiscoveryVisibility visibility;
    @MockitoBean CurrentMemberProvider currentMember;
    @MockitoBean LogInterceptor log;
    @MockitoBean AdminLoginInterceptor admin;
    MockMvc mvc;

    @BeforeEach void setUp() throws Exception {
        mvc = MockMvcBuilders.webAppContextSetup(context).build();
        when(log.preHandle(any(), any(), any())).thenReturn(true);
        when(currentMember.memberId()).thenThrow(new IdentityException("unauthenticated"));
        when(index.openSnapshot()).thenReturn("snapshot");
        when(index.search(anyString(), anyString(), anyString(), isNull(), anyInt()))
                .thenReturn(new DiscoveryIndex.CandidatePage(List.of(), List.of("itinerary", "1")));
        when(visibility.currentItineraries(anyList())).thenReturn(List.of());
    }

    @Test void anonymousCallerCanCloseValidCapabilityButCannotForgeOne() throws Exception {
        String cursor = search.search("itinerary", "", null, 20).nextCursor();
        mvc.perform(delete("/web/discovery/cursor").contentType("application/json")
                .content("{\"cursor\":\"forged\"}")).andExpect(status().isBadRequest());
        verify(index, never()).closeSnapshot(anyString());
        mvc.perform(delete("/web/discovery/cursor").contentType("application/json")
                .content("{\"cursor\":\"" + cursor + "\"}")).andExpect(status().isNoContent());
        verify(index).closeSnapshot("snapshot");
        mvc.perform(get("/web/private-test")).andExpect(status().isUnauthorized());
    }

    @Configuration @EnableWebMvc
    @Import({DiscoveryController.class, SpringMvcConfig.class, WebLoginInterceptor.class, PrivateController.class})
    static class Config {
        @Bean DiscoverySearch search(DiscoveryIndex index, DiscoveryVisibility visibility) {
            return new DiscoverySearch(index, visibility, null, JsonMapper.builder().build());
        }
    }
    @RestController static class PrivateController {
        @GetMapping("/web/private-test") String privateEndpoint() { return "private"; }
    }
}
