package com.jiawa.lyw.interceptor;

import com.jiawa.lyw.Util.JwtUtil;
import com.jiawa.lyw.context.LoginMemberContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.SetOperations;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/** 会员接口只接受会员令牌：管理端令牌带 scope 声明，不能冒充会员。 */
class LoginTokenScopeTests {
    WebLoginInterceptor memberAuth;
    StringRedisTemplate redis;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setup() {
        new JwtUtil("isolated-token-scope-test-signing-key-32-bytes");
        redis = mock(StringRedisTemplate.class);
        when(redis.opsForSet()).thenReturn(mock(SetOperations.class));
        memberAuth = new WebLoginInterceptor();
        ReflectionTestUtils.setField(memberAuth, "stringRedisTemplate", redis);
    }

    @AfterEach
    void clear() {
        LoginMemberContext.removeMember();
    }

    private MockHttpServletResponse call(String token, boolean expected) throws Exception {
        var request = new MockHttpServletRequest("GET", "/web/member/info");
        request.addHeader("token", token);
        var response = new MockHttpServletResponse();
        assertEquals(expected, memberAuth.preHandle(request, response, new Object()));
        return response;
    }

    @Test
    void memberTokenIsAccepted() throws Exception {
        call(JwtUtil.createLoginToken(Map.of("id", 9L, "name", "测试会员")), true);
        assertEquals(9L, LoginMemberContext.getId());
    }

    @Test
    void adminTokenIsRejectedOnMemberRoutes() throws Exception {
        var response = call(JwtUtil.createAdminLoginToken(Map.of("id", 7L, "loginName", "admin")), false);
        assertEquals(401, response.getStatus());
        verifyNoInteractions(redis);
    }

    @Test
    void adminScopeIsOnlyTheExplicitClaim() {
        assertTrue(JwtUtil.isAdminScope(JwtUtil.getJSONObject(JwtUtil.createAdminLoginToken(Map.of("id", 1L)))));
        assertFalse(JwtUtil.isAdminScope(JwtUtil.getJSONObject(JwtUtil.createLoginToken(Map.of("id", 1L)))));
        assertFalse(JwtUtil.isAdminScope(JwtUtil.getJSONObject(JwtUtil.createLoginToken(Map.of("id", 1L, "scope", "ADMIN ")))));
    }
}
