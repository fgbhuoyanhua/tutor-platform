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
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.resource.ResourceHttpRequestHandler;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class JwtInterceptorGapTest {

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
        when(jwtUtil.getTokenVersion(any(Claims.class))).thenReturn(0);
    }

    @AfterEach
    void tearDown() {
        UserContext.clear();
    }

    private MockHttpServletRequest request(String method, String uri) {
        return new MockHttpServletRequest(method, uri);
    }

    private MockHttpServletRequest bearerGet(String uri) {
        MockHttpServletRequest request = request("GET", uri);
        request.addHeader("Authorization", "Bearer " + TOKEN);
        return request;
    }

    private Claims claims(Long uid, Integer role) {
        Claims claims = Jwts.claims();
        if (uid != null) {
            claims.put("uid", uid);
        }
        if (role != null) {
            claims.put("role", role);
        }
        return claims;
    }

    private void stubValidSession() {
        when(jwtUtil.parseToken(TOKEN)).thenReturn(claims(UID, UserContext.ROLE_STUDENT));
        when(userStatusCache.getSnapshot(UID)).thenReturn(new UserStatusCache.AuthSnapshot(1, 0));
    }

    @Test
    @DisplayName("OPTIONS 预检直接放行，不解析 token")
    void optionsRequestPasses() {
        assertTrue(interceptor.preHandle(request("OPTIONS", "/api/appointments"), null, new Object()));
        verifyNoInteractions(jwtUtil, userStatusCache);
    }

    @Test
    @DisplayName("missesAllHandlers：HandlerMethod/静态资源/普通对象三分支")
    void handlerTypeBranches() {
        assertTrue(interceptor.preHandle(request("GET", "/api/unknown"),
                null, new ResourceHttpRequestHandler()));

        BizException handlerMethod = assertThrows(BizException.class,
                () -> interceptor.preHandle(request("GET", "/api/appointments"),
                        null, mock(HandlerMethod.class)));
        assertEquals(401, handlerMethod.getCode());

        BizException otherObject = assertThrows(BizException.class,
                () -> interceptor.preHandle(request("GET", "/api/appointments"), null, new Object()));
        assertEquals(401, otherObject.getCode());
        verifyNoInteractions(jwtUtil, userStatusCache);
    }

    @Test
    @DisplayName("公开 GET 白名单：家教列表/评价/公告/管理员联系方式放行且不解析 token")
    void publicGetWhitelistPasses() {
        List<String> uris = List.of(
                "/api/tutors",
                "/api/tutors/",
                "/api/tutors/9",
                "/api/evaluations/tutor/",
                "/api/evaluations/tutor/9",
                "/api/announcements",
                "/api/announcements/9",
                "/api/messages/admin-contact");
        for (String uri : uris) {
            assertTrue(interceptor.preHandle(request("GET", uri), null, new Object()), uri);
        }
        verifyNoInteractions(jwtUtil, userStatusCache);
    }

    @Test
    @DisplayName("公开拦截器排除老师私有接口；非 GET 同路径不按公开放行")
    void privateTutorAndNonGetEndpointsRejected() {
        for (String uri : List.of("/api/tutors/income", "/api/tutors/my-students",
                "/api/tutors/dashboard", "/api/tutors/mine")) {
            BizException e = assertThrows(BizException.class,
                    () -> interceptor.preHandle(request("GET", uri), null, new Object()), uri);
            assertEquals(401, e.getCode());
        }
        for (String uri : List.of("/api/tutors", "/api/evaluations/tutor/9", "/api/announcements")) {
            BizException e = assertThrows(BizException.class,
                    () -> interceptor.preHandle(request("POST", uri), null, new Object()), uri);
            assertEquals(401, e.getCode());
        }
        verifyNoInteractions(jwtUtil, userStatusCache);
    }

    @Test
    @DisplayName("公告公开接口：无头/非 Bearer/坏 token/无 uid/无快照/禁用均静默不写上下文")
    void announcementOptionalContextSilentBranches() {
        assertTrue(interceptor.preHandle(request("GET", "/api/announcements"), null, new Object()));

        MockHttpServletRequest basic = request("GET", "/api/announcements/1");
        basic.addHeader("Authorization", "Basic abc");
        assertTrue(interceptor.preHandle(basic, null, new Object()));

        MockHttpServletRequest bad = bearerGet("/api/announcements");
        when(jwtUtil.parseToken(TOKEN)).thenThrow(new RuntimeException("bad jwt"));
        assertTrue(interceptor.preHandle(bad, null, new Object()));
        assertNull(UserContext.getUid());

        org.mockito.Mockito.reset(jwtUtil, userStatusCache);
        when(jwtUtil.getTokenVersion(any(Claims.class))).thenReturn(0);
        when(jwtUtil.parseToken(TOKEN)).thenReturn(claims(null, UserContext.ROLE_STUDENT));
        assertTrue(interceptor.preHandle(bearerGet("/api/announcements"), null, new Object()));
        verifyNoInteractions(userStatusCache);
        assertNull(UserContext.getUid());

        when(jwtUtil.parseToken(TOKEN)).thenReturn(claims(UID, UserContext.ROLE_STUDENT));
        when(userStatusCache.getSnapshot(UID)).thenReturn(null);
        assertTrue(interceptor.preHandle(bearerGet("/api/announcements"), null, new Object()));
        assertNull(UserContext.getUid());

        when(userStatusCache.getSnapshot(UID)).thenReturn(new UserStatusCache.AuthSnapshot(0, 0));
        assertTrue(interceptor.preHandle(bearerGet("/api/announcements"), null, new Object()));
        assertNull(UserContext.getUid());
    }

    @Test
    @DisplayName("公告公开接口带有效 token：写入用户上下文用于已读统计")
    void announcementWithValidTokenSetsContext() {
        stubValidSession();
        assertTrue(interceptor.preHandle(bearerGet("/api/announcements"), null, new Object()));
        assertEquals(UID, UserContext.getUid());
        assertEquals(Integer.valueOf(UserContext.ROLE_STUDENT), UserContext.getRole());
        verify(userStatusCache).getSnapshot(UID);
    }

    @Test
    @DisplayName("受保护接口：缺头/非 Bearer/缺空格/解析异常分别按拦截或解析异常处理")
    void protectedHeaderFormatAndParseError() {
        BizException missing = assertThrows(BizException.class,
                () -> interceptor.preHandle(request("GET", "/api/appointments"), null, new Object()));
        assertEquals("未登录或登录已过期", missing.getMessage());

        MockHttpServletRequest nonBearer = request("GET", "/api/appointments");
        nonBearer.addHeader("Authorization", "Basic abc");
        BizException e1 = assertThrows(BizException.class,
                () -> interceptor.preHandle(nonBearer, null, new Object()));
        assertEquals(401, e1.getCode());

        MockHttpServletRequest noSpace = request("GET", "/api/appointments");
        noSpace.addHeader("Authorization", "Bearer");
        BizException e2 = assertThrows(BizException.class,
                () -> interceptor.preHandle(noSpace, null, new Object()));
        assertEquals(401, e2.getCode());

        MockHttpServletRequest badToken = request("GET", "/api/appointments");
        badToken.addHeader("Authorization", "Bearer " + TOKEN);
        when(jwtUtil.parseToken(TOKEN)).thenThrow(new IllegalArgumentException("malformed"));
        IllegalArgumentException parseError = assertThrows(IllegalArgumentException.class,
                () -> interceptor.preHandle(badToken, null, new Object()));
        assertEquals("malformed", parseError.getMessage());
        assertNull(UserContext.getUid());
    }

    @Test
    @DisplayName("下载类 GET 接口支持 ?token=；缺省/空串拒绝，普通接口/非 GET 不回退")
    void downloadQueryTokenBranches() {
        stubValidSession();
        for (String uri : List.of("/api/users/avatar/1", "/api/tutor-cert/file/2",
                "/api/complaints/evidence/3")) {
            MockHttpServletRequest request = request("GET", uri);
            request.addParameter("token", TOKEN);
            assertTrue(interceptor.preHandle(request, null, new Object()), uri);
            assertEquals(UID, UserContext.getUid());
            UserContext.clear();
        }

        BizException noToken = assertThrows(BizException.class,
                () -> interceptor.preHandle(request("GET", "/api/users/avatar/1"), null, new Object()));
        assertEquals(401, noToken.getCode());

        MockHttpServletRequest emptyToken = request("GET", "/api/users/avatar/1");
        emptyToken.addParameter("token", "");
        BizException empty = assertThrows(BizException.class,
                () -> interceptor.preHandle(emptyToken, null, new Object()));
        assertEquals(401, empty.getCode());

        MockHttpServletRequest normal = request("GET", "/api/appointments");
        normal.addParameter("token", TOKEN);
        BizException normalRejected = assertThrows(BizException.class,
                () -> interceptor.preHandle(normal, null, new Object()));
        assertEquals(401, normalRejected.getCode());

        MockHttpServletRequest post = request("POST", "/api/complaints/evidence/1");
        post.addParameter("token", TOKEN);
        BizException postRejected = assertThrows(BizException.class,
                () -> interceptor.preHandle(post, null, new Object()));
        assertEquals(401, postRejected.getCode());

        MockHttpServletRequest both = request("GET", "/api/users/avatar/1");
        both.addHeader("Authorization", "Bearer " + TOKEN);
        both.addParameter("token", "ignored-query-token");
        org.mockito.Mockito.clearInvocations(jwtUtil);
        assertTrue(interceptor.preHandle(both, null, new Object()));
        verify(jwtUtil).parseToken(TOKEN);
    }

    @Test
    @DisplayName("afterCompletion 清理用户上下文")
    void afterCompletionClearsContext() {
        UserContext.set(UID, UserContext.ROLE_STUDENT);
        interceptor.afterCompletion(request("GET", "/api/appointments"), null, new Object(), null);
        assertNull(UserContext.getUid());
        assertNull(UserContext.getRole());
    }
}