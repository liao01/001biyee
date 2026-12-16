package com.jiawa.lyw.Util;

import cn.hutool.core.bean.BeanUtil;
import cn.hutool.json.JSONUtil;
import com.jiawa.lyw.resp.MemberLoginResp;
import com.jiawa.lyw.resp.UserLoginResp;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** 登录凭据经 hutool 签发、校验、解析后，会员与管理员身份必须原样还原（升级 hutool 时的防回流测试）。 */
class JwtUtilRoundTripTests {

    private static final long SNOWFLAKE_ID = 1878123456789012345L;

    @BeforeAll
    static void configureKey() {
        new JwtUtil("test-only-signing-key-0123456789abcdef");
    }

    @Test void memberTokenRoundTripsIdAndName() {
        var member = new MemberLoginResp();
        member.setId(SNOWFLAKE_ID);
        member.setName("测试会员");
        String token = JwtUtil.createLoginToken(BeanUtil.beanToMap(member));

        assertTrue(JwtUtil.validate(token));
        var parsed = JSONUtil.toBean(JwtUtil.getJSONObject(token), MemberLoginResp.class);
        assertEquals(SNOWFLAKE_ID, parsed.getId());
        assertEquals("测试会员", parsed.getName());
    }

    @Test void adminTokenRoundTripsId() {
        var user = new UserLoginResp();
        user.setId(SNOWFLAKE_ID);
        user.setLoginName("admin-test");
        String token = JwtUtil.createLoginToken(BeanUtil.beanToMap(user));

        assertTrue(JwtUtil.validate(token));
        var parsed = JSONUtil.toBean(JwtUtil.getJSONObject(token), UserLoginResp.class);
        assertEquals(SNOWFLAKE_ID, parsed.getId());
        assertEquals("admin-test", parsed.getLoginName());
    }

    @Test void expiredTokenIsRejected() {
        String token = JwtUtil.createToken(Map.of("id", SNOWFLAKE_ID), -5);
        assertFalse(JwtUtil.validate(token));
    }

    @Test void tamperedTokenIsRejected() {
        String token = JwtUtil.createLoginToken(Map.of("id", SNOWFLAKE_ID));
        String[] parts = token.split("\\.");
        String forged = parts[0] + "." + JwtUtil.createLoginToken(Map.of("id", 1L)).split("\\.")[1] + "." + parts[2];
        assertFalse(JwtUtil.validate(forged));
    }
}
