package com.tutor.platform.realtime;

import com.tutor.platform.config.RealtimeProperties;
import com.tutor.platform.security.UserStatusCache;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServletServerHttpRequest;
import org.springframework.http.server.ServletServerHttpResponse;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.web.socket.WebSocketHandler;

import java.net.URI;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class RealtimeHandshakeInterceptorTest {

    private RealtimeTicketService ticketService;
    private UserStatusCache userStatusCache;
    private RealtimeProperties properties;
    private RealtimeHandshakeInterceptor interceptor;
    private WebSocketHandler wsHandler;

    @BeforeEach
    void setUp() {
        ticketService = mock(RealtimeTicketService.class);
        userStatusCache = mock(UserStatusCache.class);
        properties = new RealtimeProperties();
        properties.setAllowedOrigins(List.of("http://localhost:5173", "http://127.0.0.1:5173"));
        interceptor = new RealtimeHandshakeInterceptor(ticketService, userStatusCache, properties);
        wsHandler = mock(WebSocketHandler.class);
    }

    private record Result(boolean passed, int status, Map<String, Object> attributes) {
    }

    private Result handshake(String query, String origin) {
        MockHttpServletRequest servletRequest = new MockHttpServletRequest("GET", "/ws/realtime");
        if (query != null) {
            servletRequest.setQueryString(query);
        }
        if (origin != null) {
            servletRequest.addHeader("Origin", origin);
        }
        MockHttpServletResponse servletResponse = new MockHttpServletResponse();
        Map<String, Object> attributes = new HashMap<>();
        boolean passed = interceptor.beforeHandshake(new ServletServerHttpRequest(servletRequest),
                new ServletServerHttpResponse(servletResponse), wsHandler, attributes);
        return new Result(passed, servletResponse.getStatus(), attributes);
    }

    private void stubValidTicket(String ticket, long uid, int version) {
        when(ticketService.consume(ticket)).thenReturn(new RealtimeTicketService.TicketPayload(uid, version));
        when(userStatusCache.getSnapshot(uid)).thenReturn(new UserStatusCache.AuthSnapshot(1, version));
    }

    @Test
    @DisplayName("通道关闭：503 拒绝，不消费票据")
    void disabledReturns503() {
        properties.setEnabled(false);
        Result r = handshake("ticket=t1", "http://localhost:5173");
        assertFalse(r.passed());
        assertEquals(503, r.status());
        verifyNoInteractions(ticketService, userStatusCache);
    }

    @Test
    @DisplayName("Origin 不在白名单：403 拒绝且不消费票据")
    void originNotAllowedRejected() {
        Result r = handshake("ticket=t1", "http://evil.example");
        assertFalse(r.passed());
        assertEquals(403, r.status());
        verifyNoInteractions(ticketService, userStatusCache);
    }

    @Test
    @DisplayName("无票据/空票据/query 无 ticket：401 拒绝")
    void missingTicketRejected() {
        assertEquals(401, handshake(null, "http://localhost:5173").status());
        assertEquals(401, handshake("", "http://localhost:5173").status());
        assertEquals(401, handshake("foo=bar", "http://localhost:5173").status());
        assertEquals(401, handshake("ticket=", "http://localhost:5173").status());
        verifyNoInteractions(ticketService, userStatusCache);
    }

    @Test
    @DisplayName("坏票/重放票（消费返回 null）：401 拒绝")
    void invalidOrReplayedTicketRejected() {
        when(ticketService.consume("bad")).thenReturn(null);
        Result r = handshake("ticket=bad", "http://localhost:5173");
        assertFalse(r.passed());
        assertEquals(401, r.status());
        verifyNoInteractions(userStatusCache);
    }

    @Test
    @DisplayName("票据载荷 uid 为空：401 拒绝")
    void nullUidInPayloadRejected() {
        when(ticketService.consume("t1")).thenReturn(new RealtimeTicketService.TicketPayload(null, 0));
        Result r = handshake("ticket=t1", "http://localhost:5173");
        assertFalse(r.passed());
        assertEquals(401, r.status());
        verifyNoInteractions(userStatusCache);
    }

    @Test
    @DisplayName("账号不存在：401 拒绝")
    void missingAccountRejected() {
        when(ticketService.consume("t1")).thenReturn(new RealtimeTicketService.TicketPayload(4L, 0));
        when(userStatusCache.getSnapshot(4L)).thenReturn(null);
        Result r = handshake("ticket=t1", "http://localhost:5173");
        assertFalse(r.passed());
        assertEquals(401, r.status());
    }

    @Test
    @DisplayName("账号已禁用/冻结：403 拒绝")
    void disabledAccountRejected() {
        when(ticketService.consume("t1")).thenReturn(new RealtimeTicketService.TicketPayload(4L, 0));
        when(userStatusCache.getSnapshot(4L)).thenReturn(new UserStatusCache.AuthSnapshot(0, 0));
        Result r = handshake("ticket=t1", "http://localhost:5173");
        assertFalse(r.passed());
        assertEquals(403, r.status());
    }

    @Test
    @DisplayName("tokenVersion 变化（改密/重置密码）：401 拒绝")
    void tokenVersionMismatchRejected() {
        when(ticketService.consume("t1")).thenReturn(new RealtimeTicketService.TicketPayload(4L, 0));
        when(userStatusCache.getSnapshot(4L)).thenReturn(new UserStatusCache.AuthSnapshot(1, 1));
        Result r = handshake("ticket=t1", "http://localhost:5173");
        assertFalse(r.passed());
        assertEquals(401, r.status());
    }

    @Test
    @DisplayName("消费或状态查询异常：fail closed 401 拒绝")
    void exceptionDuringValidationRejected() {
        when(ticketService.consume("t1")).thenThrow(new RuntimeException("redis down"));
        Result r1 = handshake("ticket=t1", "http://localhost:5173");
        assertFalse(r1.passed());
        assertEquals(401, r1.status());

        when(ticketService.consume("t2")).thenReturn(new RealtimeTicketService.TicketPayload(4L, 0));
        when(userStatusCache.getSnapshot(4L)).thenThrow(new RuntimeException("db down"));
        Result r2 = handshake("ticket=t2", "http://localhost:5173");
        assertFalse(r2.passed());
        assertEquals(401, r2.status());
    }

    @Test
    @DisplayName("URI 解析异常：按无票据 401 拒绝")
    void malformedUriRejected() {
        ServerHttpRequest request = mock(ServerHttpRequest.class);
        when(request.getHeaders()).thenReturn(new HttpHeaders());
        when(request.getURI()).thenThrow(new RuntimeException("bad uri"));
        ServletServerHttpResponse response = new ServletServerHttpResponse(new MockHttpServletResponse());
        Map<String, Object> attributes = new HashMap<>();
        boolean passed = interceptor.beforeHandshake(request, response, wsHandler, attributes);
        assertFalse(passed);
        assertEquals(401, ((MockHttpServletResponse) response.getServletResponse()).getStatus());
        assertTrue(attributes.isEmpty());
    }

    @Test
    @DisplayName("有效票据 + 白名单 Origin：通过并写入 uid/tokenVersion attributes")
    void validTicketWithAllowedOriginPasses() {
        stubValidTicket("t1", 4L, 3);
        Result r = handshake("ticket=t1", "http://localhost:5173");
        assertTrue(r.passed());
        assertEquals(200, r.status());
        assertEquals(4L, r.attributes().get(RealtimeHandshakeInterceptor.ATTR_UID));
        assertEquals(3, r.attributes().get(RealtimeHandshakeInterceptor.ATTR_TOKEN_VERSION));
    }

    @Test
    @DisplayName("有效票据 + 无 Origin（非浏览器测试客户端）或空白 Origin：通过")
    void validTicketWithoutOriginPasses() {
        stubValidTicket("t1", 4L, 0);
        Result noOrigin = handshake("ticket=t1", null);
        assertTrue(noOrigin.passed());
        assertEquals(4L, noOrigin.attributes().get(RealtimeHandshakeInterceptor.ATTR_UID));

        Result blankOrigin = handshake("ticket=t1", "");
        assertTrue(blankOrigin.passed());
        assertNull(blankOrigin.attributes().get("unexpected"));
    }

    @Test
    @DisplayName("Origin 白名单为空/null：带 Origin 的握手一律 403 拒绝")
    void emptyAllowedOriginsRejectsOrigin() {
        properties.setAllowedOrigins(null);
        Result r1 = handshake("ticket=t1", "http://localhost:5173");
        assertFalse(r1.passed());
        assertEquals(403, r1.status());
        properties.setAllowedOrigins(List.of());
        Result r2 = handshake("ticket=t1", "http://localhost:5173");
        assertFalse(r2.passed());
        assertEquals(403, r2.status());
        verifyNoInteractions(ticketService);
    }

    @Test
    @DisplayName("URI 为 null 或 query 为空串：按无票据 401 拒绝")
    void nullUriOrEmptyQueryRejected() {
        ServerHttpRequest nullUri = mock(ServerHttpRequest.class);
        when(nullUri.getHeaders()).thenReturn(new HttpHeaders());
        when(nullUri.getURI()).thenReturn(null);
        ServletServerHttpResponse response1 = new ServletServerHttpResponse(new MockHttpServletResponse());
        assertFalse(interceptor.beforeHandshake(nullUri, response1, wsHandler, new HashMap<>()));
        assertEquals(401, ((MockHttpServletResponse) response1.getServletResponse()).getStatus());

        ServerHttpRequest emptyQuery = mock(ServerHttpRequest.class);
        when(emptyQuery.getHeaders()).thenReturn(new HttpHeaders());
        when(emptyQuery.getURI()).thenReturn(URI.create("http://localhost/ws/realtime?"));
        ServletServerHttpResponse response2 = new ServletServerHttpResponse(new MockHttpServletResponse());
        assertFalse(interceptor.beforeHandshake(emptyQuery, response2, wsHandler, new HashMap<>()));
        assertEquals(401, ((MockHttpServletResponse) response2.getServletResponse()).getStatus());
        verifyNoInteractions(ticketService);
    }

    @Test
    @DisplayName("afterHandshake 无额外副作用")
    void afterHandshakeNoop() {
        interceptor.afterHandshake(null, null, wsHandler, null);
        interceptor.afterHandshake(null, null, wsHandler, new RuntimeException("x"));
        verifyNoInteractions(ticketService, userStatusCache);
    }

    @Test
    @DisplayName("票据 query 需为 ticket 参数，其他参数名不识别")
    void wrongQueryParamRejected() {
        ServerHttpRequest request = mock(ServerHttpRequest.class);
        HttpHeaders headers = new HttpHeaders();
        when(request.getHeaders()).thenReturn(headers);
        when(request.getURI()).thenReturn(URI.create("http://localhost/ws/realtime?other=t1"));
        ServletServerHttpResponse response = new ServletServerHttpResponse(new MockHttpServletResponse());
        assertFalse(interceptor.beforeHandshake(request, response, wsHandler, new HashMap<>()));
        verifyNoInteractions(ticketService);
    }

    @Test
    @DisplayName("微信开发者工具实测来源 http://127.0.0.1:8080 在白名单内：通过")
    void wechatDevToolsOriginAllowed() {
        properties.setAllowedOrigins(List.of("http://localhost:5173", "http://127.0.0.1:5173", "http://127.0.0.1:8080"));
        stubValidTicket("t1", 4L, 0);
        Result r = handshake("ticket=t1", "http://127.0.0.1:8080");
        assertTrue(r.passed());
        assertEquals(200, r.status());
        assertEquals(4L, r.attributes().get(RealtimeHandshakeInterceptor.ATTR_UID));
    }

    @Test
    @DisplayName("逗号拼接 Origin（含 undefined/null/空段/空白）：存在允许来源即通过")
    void commaJoinedOriginWithAllowedSegmentPasses() {
        properties.setAllowedOrigins(List.of("http://localhost:5173", "http://127.0.0.1:8080"));
        stubValidTicket("t1", 4L, 1);
        Result r1 = handshake("ticket=t1", "http://127.0.0.1:8080,undefined");
        assertTrue(r1.passed());
        Result r2 = handshake("ticket=t1", "undefined, http://localhost:5173 ");
        assertTrue(r2.passed());
        Result r3 = handshake("ticket=t1", "null,, http://127.0.0.1:8080 ,");
        assertTrue(r3.passed());
    }

    @Test
    @DisplayName("逗号拼接但无允许来源（仅 undefined/null/空段或非白名单）：403 拒绝且不消费票据")
    void commaJoinedOriginWithoutAllowedSegmentRejected() {
        properties.setAllowedOrigins(List.of("http://localhost:5173", "http://127.0.0.1:8080"));
        assertEquals(403, handshake("ticket=t1", "undefined").status());
        assertEquals(403, handshake("ticket=t1", "null").status());
        assertEquals(403, handshake("ticket=t1", " , undefined , null ").status());
        assertEquals(403, handshake("ticket=t1", "http://evil.example,undefined").status());
        assertEquals(403, handshake("ticket=t1", "http://127.0.0.1:8080.evil.example,http://localhost:5173.evil").status());
        verifyNoInteractions(ticketService, userStatusCache);
    }

    @Test
    @DisplayName("超长含换行 Origin 仍 403 拒绝（日志安全截断）")
    void longOriginRejectedSafely() {
        properties.setAllowedOrigins(List.of("http://localhost:5173"));
        String longOrigin = "http://evil.example/" + "a".repeat(250) + "\r\nX-Injected: 1";
        Result r = handshake("ticket=t1", longOrigin);
        assertFalse(r.passed());
        assertEquals(403, r.status());
        verifyNoInteractions(ticketService, userStatusCache);
    }
}
