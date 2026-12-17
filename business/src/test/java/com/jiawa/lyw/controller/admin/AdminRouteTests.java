package com.jiawa.lyw.controller.admin;

import com.jiawa.lyw.Util.JwtUtil;
import com.jiawa.lyw.config.SpringMvcConfig;
import com.jiawa.lyw.interceptor.AdminLoginInterceptor;
import com.jiawa.lyw.interceptor.LogInterceptor;
import com.jiawa.lyw.interceptor.WebLoginInterceptor;
import com.jiawa.lyw.service.AdminService;
import com.jiawa.lyw.service.KaptchaService;
import com.jiawa.lyw.service.MapService;
import com.jiawa.lyw.service.MemberService;
import com.jiawa.lyw.service.PostService;
import com.jiawa.lyw.service.ReportService;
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

import java.util.List;
import java.util.Map;

import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ExtendWith(SpringExtension.class)
@WebAppConfiguration
@ContextConfiguration(classes = AdminRouteTests.Config.class)
class AdminRouteTests {
    @Configuration @EnableWebMvc
    @Import({SpringMvcConfig.class, AdminLoginInterceptor.class, AdminController.class,
            LocationAdminController.class, AdminReportController.class})
    static class Config { }

    @Autowired WebApplicationContext context;
    @MockitoBean LogInterceptor log;
    @MockitoBean WebLoginInterceptor memberAuth;
    @MockitoBean AdminService accounts;
    @MockitoBean KaptchaService captcha;
    @MockitoBean MapService locations;
    @MockitoBean ReportService reports;
    @MockitoBean MemberService members;
    @MockitoBean PostService posts;
    MockMvc mvc;

    @BeforeEach void setup() throws Exception {
        new JwtUtil("isolated-admin-route-test-signing-key-32-bytes");
        when(log.preHandle(any(), any(), any())).thenReturn(true);
        mvc = MockMvcBuilders.webAppContextSetup(context).build();
    }

    @Test void anonymousManagementRequestsStopBeforeBusinessServices() throws Exception {
        for (String path : List.of("member/query", "location/findLocationAll", "location/searchPage", "report/dau")) {
            mvc.perform(get("/admin/" + path)).andExpect(status().isUnauthorized());
        }
        for (String path : List.of("member/register", "member/delete", "member/forget", "location/del", "location/save")) {
            mvc.perform(post("/admin/" + path)).andExpect(status().isUnauthorized());
        }
        verifyNoInteractions(accounts, locations, reports, members, posts, captcha);
    }

    @Test void loginReachesValidationAndAdminCanViewReport() throws Exception {
        mvc.perform(post("/admin/member/login").contentType("application/json").content("{}"))
                .andExpect(status().isBadRequest());
        var token = JwtUtil.createAdminLoginToken(Map.of("id", 7L, "LoginName", "测试管理员"));
        mvc.perform(get("/admin/report/dau").header("token", token)).andExpect(status().isOk());
        verify(reports).getDau();
    }

    @Test void memberTokensCannotReachManagementRoutes() throws Exception {
        var member = JwtUtil.createLoginToken(Map.of("id", 9L, "name", "测试会员"));
        var forgedScope = JwtUtil.createLoginToken(Map.of("id", 9L, "scope", "member"));
        for (String token : List.of(member, forgedScope)) {
            for (String path : List.of("member/query", "location/searchPage", "report/dau")) {
                mvc.perform(get("/admin/" + path).header("token", token)).andExpect(status().isUnauthorized());
            }
            for (String path : List.of("member/register", "member/delete", "location/save")) {
                mvc.perform(post("/admin/" + path).header("token", token)).andExpect(status().isUnauthorized());
            }
        }
        verifyNoInteractions(accounts, locations, reports, members, posts, captcha);
    }
}
