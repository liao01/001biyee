package com.jiawa.lyw.identity.infrastructure;

import cn.hutool.jwt.JWTUtil;
import com.jiawa.lyw.identity.domain.IdentityException;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/** 访问凭据的签发与校验不依赖 JWT 库对数字声明的内部类型（hutool 5.8.x 后期把它们包装为 NumberWithFormat）。 */
class JwtAccessTokenServiceTests {
    private static final String KEY = "unit-test-key-".repeat(3);
    private static final Instant NOW = Instant.ofEpochSecond(1_800_000_000L);
    private static final Duration TTL = Duration.ofMinutes(15);
    private final JwtAccessTokenService tokens = new JwtAccessTokenService(KEY);

    @Test void issuedTokenVerifiesToTheSameMember() {
        String token = tokens.issue(42L, NOW, NOW.plus(TTL));
        assertEquals(42L, tokens.verifyMemberId(token, NOW, TTL));
        assertEquals(42L, tokens.verifyMemberId(token, NOW.plusSeconds(TTL.toSeconds() - 1), TTL));
    }

    @Test void expiredTamperedOrForeignTokensAreRejected() {
        String token = tokens.issue(42L, NOW, NOW.plus(TTL));
        assertThrows(IdentityException.class, () -> tokens.verifyMemberId(token, NOW.plus(TTL), TTL));
        String tampered = token.substring(0, token.length() - 2) + (token.endsWith("AA") ? "BB" : "AA");
        assertThrows(IdentityException.class, () -> tokens.verifyMemberId(tampered, NOW, TTL));
        String foreign = new JwtAccessTokenService("other-test-key-".repeat(3)).issue(42L, NOW, NOW.plus(TTL));
        assertThrows(IdentityException.class, () -> tokens.verifyMemberId(foreign, NOW, TTL));
    }

    @Test void numericDatesMustBeIntegralNumbers() {
        assertThrows(IdentityException.class, () -> tokens.verifyMemberId(signed(Map.of("iat", "1800000000")), NOW, TTL));
        assertThrows(IdentityException.class, () -> tokens.verifyMemberId(signed(Map.of("iat", 1_800_000_000.5)), NOW, TTL));
        assertThrows(IdentityException.class, () -> tokens.verifyMemberId(signed(Map.of("exp", "soon")), NOW, TTL));
    }

    @Test void lifetimeLongerThanTheConfiguredMaximumIsRejected() {
        String token = tokens.issue(42L, NOW, NOW.plus(TTL).plusSeconds(1));
        assertThrows(IdentityException.class, () -> tokens.verifyMemberId(token, NOW, TTL));
    }

    private static String signed(Map<String, Object> overrides) {
        Map<String, Object> claims = new HashMap<>(Map.of(
                "sub", "42", "iat", NOW.getEpochSecond(), "nbf", NOW.getEpochSecond(),
                "exp", NOW.plus(TTL).getEpochSecond(), "jti", UUID.randomUUID().toString()));
        claims.putAll(overrides);
        if (overrides.containsKey("iat")) claims.put("nbf", overrides.get("iat"));
        return JWTUtil.createToken(claims, KEY.getBytes(StandardCharsets.UTF_8));
    }
}
