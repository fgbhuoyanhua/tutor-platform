package com.tutor.platform.security;

import com.tutor.platform.common.BizException;
import com.tutor.platform.common.UserContext;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.test.util.ReflectionTestUtils;

import java.nio.charset.StandardCharsets;
import java.util.Date;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 改密后旧 JWT 立即失效的真实签发/解析链路测试：
 * 用真实 JwtUtil 签发携带 ver 的 token，配合拦截器与用户状态快照，验证改密前 token 在版本自增后返回 401，
 * 重新登录签发的新版本 token 恢复正常访问；同时验证老 token 缺 ver 声明按版本 0 兼容。
 */
class JwtTokenVersionTest {

    private static final Long UID = 4L;
    private static final String SECRET = "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef";

    private JwtUtil jwtUtil;
    private UserStatusCache userStatusCache;
    private JwtInterceptor interceptor;

    @BeforeEach
    void setUp() {
        jwtUtil = new JwtUtil();
        ReflectionTestUtils.setField(jwtUtil, "secret", SECRET);
        ReflectionTestUtils.setField(jwtUtil, "expireHours", 1L);
        userStatusCache = mock(UserStatusCache.class);
        interceptor = new JwtInterceptor(jwtUtil, userStatusCache);
    }

    @AfterEach
    void tearDown() {
        UserContext.clear();
    }

    private MockHttpServletRequest protectedRequest(String token) {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/appointments");
        request.addHeader("Authorization", "Bearer " + token);
        return request;
    }

    private MockHttpServletRequest announcementRequest(String token) {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/announcements");
        request.addHeader("Authorization", "Bearer " + token);
        return request;
    }

    @Test
    @DisplayName("改密前签发的 token 改密后访问受保护接口 401，重新登录的新 token 正常放行")
    void oldTokenRejectedAndNewTokenAcceptedAfterPasswordChange() {
        // 改密前：token_version=0，签发旧 token，签发时访问放行（等价于 200）
        String oldToken = jwtUtil.createToken(UID, UserContext.ROLE_STUDENT, 0);
        when(userStatusCache.getSnapshot(UID)).thenReturn(new UserStatusCache.AuthSnapshot(1, 0));
        assertTrue(interceptor.preHandle(protectedRequest(oldToken), null, new Object()));
        assertEquals(UID, UserContext.getUid());
        UserContext.clear();

        // 改密后：token_version 自增为 1，旧 token 的 ver=0 与当前版本不一致 → 401
        when(userStatusCache.getSnapshot(UID)).thenReturn(new UserStatusCache.AuthSnapshot(1, 1));
        BizException e = assertThrows(BizException.class,
                () -> interceptor.preHandle(protectedRequest(oldToken), null, new Object()));
        assertEquals(401, e.getCode());
        assertEquals("登录状态已失效，请重新登录", e.getMessage());
        assertNull(UserContext.getUid());

        // 重新登录：用当前 token_version=1 签发新 token → 正常放行（等价于 200）
        String newToken = jwtUtil.createToken(UID, UserContext.ROLE_STUDENT, 1);
        assertTrue(interceptor.preHandle(protectedRequest(newToken), null, new Object()));
        assertEquals(UID, UserContext.getUid());
    }

    @Test
    @DisplayName("旧 token 没有 ver 声明：按版本 0 处理，升级后未改密用户仍可正常使用")
    void legacyTokenWithoutVersionClaimIsTreatedAsZero() {
        String legacyToken = Jwts.builder()
                .claim("uid", UID)
                .claim("role", UserContext.ROLE_STUDENT)
                .setIssuedAt(new Date())
                .setExpiration(new Date(System.currentTimeMillis() + 3600_000L))
                .signWith(Keys.hmacShaKeyFor(SECRET.getBytes(StandardCharsets.UTF_8)))
                .compact();
        Claims claims = jwtUtil.parseToken(legacyToken);
        assertEquals(0, jwtUtil.getTokenVersion(claims));
        assertEquals(0, jwtUtil.getTokenVersion(null));
        Claims numberClaims = Jwts.claims();
        numberClaims.put(JwtUtil.CLAIM_TOKEN_VERSION, 2L);
        assertEquals(2, jwtUtil.getTokenVersion(numberClaims));
        Claims badClaims = Jwts.claims();
        badClaims.put(JwtUtil.CLAIM_TOKEN_VERSION, "not-a-number");
        assertEquals(0, jwtUtil.getTokenVersion(badClaims));

        when(userStatusCache.getSnapshot(UID)).thenReturn(new UserStatusCache.AuthSnapshot(1, 0));
        assertTrue(interceptor.preHandle(protectedRequest(legacyToken), null, new Object()));
        assertEquals(UID, UserContext.getUid());
    }

    @Test
    @DisplayName("公开公告带旧版本 token：不阻断公开访问，也不设置登录上下文")
    void staleTokenIgnoredOnPublicAnnouncement() {
        String oldToken = jwtUtil.createToken(UID, UserContext.ROLE_STUDENT, 0);
        when(userStatusCache.getSnapshot(UID)).thenReturn(new UserStatusCache.AuthSnapshot(1, 1));

        assertTrue(interceptor.preHandle(announcementRequest(oldToken), null, new Object()));
        assertNull(UserContext.getUid());
    }
}