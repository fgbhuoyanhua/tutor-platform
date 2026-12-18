package com.tutor.platform.security;

import com.tutor.platform.common.BizException;
import com.tutor.platform.common.UserContext;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * JWT 拦截器的账号状态校验回归：
 * token 本身有效但账号被禁用/冻结/封禁（user.status=0）时必须拒绝，
 * 解冻/启用（status=1）后同一个 token 立即恢复可用；公开接口与无 token 行为不变。
 */
class JwtInterceptorTest {

    private static final Long UID = 4L;
    private static final String TOKEN = "valid.jwt.token";

    private JwtUtil jwtUtil;
    private UserStatusCache userStatusCache;
    private JwtInterceptor interceptor;

    @BeforeEach
    void setUp() {
        jwtUtil = mock(JwtUtil.class);
        userStatusCache = mock(UserStatusCache.class);
        interceptor = new JwtInterceptor(jwtUtil, userStatusCache);
    }

    @AfterEach
    void tearDown() {
        UserContext.clear();
    }

    private MockHttpServletRequest request(String method, String uri) {
        return new MockHttpServletRequest(method, uri);
    }

    private MockHttpServletRequest authenticated(String uri) {
        MockHttpServletRequest request = request("GET", uri);
        request.addHeader("Authorization", "Bearer " + TOKEN);
        return request;
    }

    private Claims claims() {
        Claims claims = Jwts.claims();
        claims.put("uid", UID);
        claims.put("role", UserContext.ROLE_STUDENT);
        return claims;
    }

    @Test
    @DisplayName("账号被禁用/冻结（status=0）：旧 token 调受保护接口 → 403，不进业务")
    void disabledAccountIsRejected() {
        when(jwtUtil.parseToken(TOKEN)).thenReturn(claims());
        when(userStatusCache.getStatus(UID)).thenReturn(0);

        BizException e = assertThrows(BizException.class,
                () -> interceptor.preHandle(authenticated("/api/appointments"), null, new Object()));

        assertEquals(403, e.getCode());
        assertEquals("账号已被禁用或冻结，请联系管理员", e.getMessage());
        assertNull(UserContext.getUid());
    }

    @Test
    @DisplayName("账号不存在：token 里的用户已删除 → 401，提示重新登录")
    void missingUserIsRejected() {
        when(jwtUtil.parseToken(TOKEN)).thenReturn(claims());
        when(userStatusCache.getStatus(UID)).thenReturn(null);

        BizException e = assertThrows(BizException.class,
                () -> interceptor.preHandle(authenticated("/api/appointments"), null, new Object()));

        assertEquals(401, e.getCode());
        assertEquals("账号不存在或登录状态无效，请重新登录", e.getMessage());
    }

    @Test
    @DisplayName("账号正常（status=1）：放行并写入用户上下文")
    void enabledAccountPasses() {
        when(jwtUtil.parseToken(TOKEN)).thenReturn(claims());
        when(userStatusCache.getStatus(UID)).thenReturn(1);

        boolean passed = interceptor.preHandle(authenticated("/api/appointments"), null, new Object());

        assertTrue(passed);
        assertEquals(UID, UserContext.getUid());
        assertEquals(Integer.valueOf(UserContext.ROLE_STUDENT), UserContext.getRole());
    }

    @Test
    @DisplayName("公开接口（老师列表）：不解析 token、不查状态，行为与原来一致")
    void publicEndpointSkipsStatusCheck() {
        boolean passed = interceptor.preHandle(request("GET", "/api/tutors"), null, new Object());

        assertTrue(passed);
        verifyNoInteractions(jwtUtil, userStatusCache);
    }

    @Test
    @DisplayName("无 token 访问受保护接口：仍是 401，不查状态缓存")
    void missingTokenStill401() {
        BizException e = assertThrows(BizException.class,
                () -> interceptor.preHandle(request("GET", "/api/appointments"), null, new Object()));

        assertEquals(401, e.getCode());
        assertEquals("未登录或登录已过期", e.getMessage());
        verify(userStatusCache, never()).getStatus(org.mockito.ArgumentMatchers.anyLong());
    }
}