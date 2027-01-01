package com.tutor.platform.realtime;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.tutor.platform.security.UserStatusCache;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketMessage;
import org.springframework.web.socket.WebSocketSession;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class RealtimeWebSocketHandlerTest {

    private final ObjectMapper objectMapper = new ObjectMapper();
    private RealtimeSessionRegistry registry;
    private UserStatusCache userStatusCache;
    private RealtimeWebSocketHandler handler;

    @BeforeEach
    void setUp() {
        registry = new RealtimeSessionRegistry(objectMapper);
        userStatusCache = mock(UserStatusCache.class);
        handler = new RealtimeWebSocketHandler(registry, userStatusCache, objectMapper);
    }

    private WebSocketSession session(String id, Map<String, Object> attrs, List<String> sent) throws Exception {
        WebSocketSession s = mock(WebSocketSession.class);
        when(s.getId()).thenReturn(id);
        when(s.getAttributes()).thenReturn(attrs);
        when(s.isOpen()).thenReturn(true);
        doAnswer(inv -> {
            WebSocketMessage<?> msg = inv.getArgument(0);
            sent.add(String.valueOf(msg.getPayload()));
            return null;
        }).when(s).sendMessage(any(WebSocketMessage.class));
        return s;
    }

    private Map<String, Object> attrs(Object uid, Object version) {
        Map<String, Object> attrs = new HashMap<>();
        if (uid != null) attrs.put(RealtimeHandshakeInterceptor.ATTR_UID, uid);
        if (version != null) attrs.put(RealtimeHandshakeInterceptor.ATTR_TOKEN_VERSION, version);
        return attrs;
    }

    @Test
    @DisplayName("连接建立：注册会话并下发 ready")
    void establishedRegistersAndSendsReady() throws Exception {
        List<String> sent = new ArrayList<>();
        WebSocketSession s = session("s1", attrs(4L, 0), sent);

        handler.afterConnectionEstablished(s);

        assertEquals(1, registry.sessionCount(4L));
        assertEquals(List.of("{\"type\":\"ready\"}"), sent);
    }

    @Test
    @DisplayName("连接建立：缺少 uid 时直接关闭且不注册；空会话安全处理")
    void establishedWithoutUidCloses() throws Exception {
        List<String> sent = new ArrayList<>();
        WebSocketSession s = session("s1", new HashMap<>(), sent);

        handler.afterConnectionEstablished(s);

        assertEquals(0, registry.totalSessionCount());
        assertTrue(sent.isEmpty());
        verify(s).close();

        assertDoesNotThrow(() -> handler.afterConnectionEstablished(null));
    }

    @Test
    @DisplayName("心跳 ping：复核账号状态与 tokenVersion 后返回 pong 与毫秒时间戳")
    void pingRepliesPongAfterAuthCheck() throws Exception {
        List<String> sent = new ArrayList<>();
        WebSocketSession s = session("s1", attrs(4L, 2), sent);
        handler.afterConnectionEstablished(s);
        sent.clear();
        when(userStatusCache.getSnapshot(4L)).thenReturn(new UserStatusCache.AuthSnapshot(1, 2));

        long before = System.currentTimeMillis();
        handler.handleTextMessage(s, new TextMessage("{\"type\":\"ping\"}"));
        long after = System.currentTimeMillis();

        assertEquals(1, sent.size());
        JsonNode node = objectMapper.readTree(sent.get(0));
        assertEquals("pong", node.get("type").asText());
        assertTrue(node.get("ts").asLong() >= before && node.get("ts").asLong() <= after);
    }

    @Test
    @DisplayName("心跳 ping：账号被禁用/冻结时以 4001 主动关闭并清理")
    void pingClosesWhenAccountDisabled() throws Exception {
        List<String> sent = new ArrayList<>();
        WebSocketSession s = session("s1", attrs(4L, 0), sent);
        handler.afterConnectionEstablished(s);
        sent.clear();
        when(userStatusCache.getSnapshot(4L)).thenReturn(new UserStatusCache.AuthSnapshot(0, 0));

        handler.handleTextMessage(s, new TextMessage("{\"type\":\"ping\"}"));

        ArgumentCaptor<CloseStatus> captor = ArgumentCaptor.forClass(CloseStatus.class);
        verify(s).close(captor.capture());
        assertEquals(4001, captor.getValue().getCode());
        assertEquals(0, registry.sessionCount(4L));
        assertTrue(sent.isEmpty());
    }

    @Test
    @DisplayName("心跳 ping：tokenVersion 变化（改密/重置密码）以 4001 关闭")
    void pingClosesWhenTokenVersionChanged() throws Exception {
        List<String> sent = new ArrayList<>();
        WebSocketSession s = session("s1", attrs(4L, 0), sent);
        handler.afterConnectionEstablished(s);
        sent.clear();
        when(userStatusCache.getSnapshot(4L)).thenReturn(new UserStatusCache.AuthSnapshot(1, 1));

        handler.handleTextMessage(s, new TextMessage("{\"type\":\"ping\"}"));

        ArgumentCaptor<CloseStatus> captor = ArgumentCaptor.forClass(CloseStatus.class);
        verify(s).close(captor.capture());
        assertEquals(4001, captor.getValue().getCode());
        assertEquals(0, registry.sessionCount(4L));
        assertTrue(sent.isEmpty());
    }

    @Test
    @DisplayName("心跳 ping：账号不存在或会话缺少 tokenVersion 属性时以 4001 关闭")
    void pingClosesWhenAccountMissingOrVersionAbsent() throws Exception {
        List<String> sent1 = new ArrayList<>();
        WebSocketSession s1 = session("s1", attrs(4L, 0), sent1);
        handler.afterConnectionEstablished(s1);
        sent1.clear();
        when(userStatusCache.getSnapshot(4L)).thenReturn(null);
        handler.handleTextMessage(s1, new TextMessage("{\"type\":\"ping\"}"));
        verify(s1).close(any(CloseStatus.class));
        assertEquals(0, registry.sessionCount(4L));

        List<String> sent2 = new ArrayList<>();
        WebSocketSession s2 = session("s2", attrs(5L, null), sent2);
        handler.afterConnectionEstablished(s2);
        sent2.clear();
        handler.handleTextMessage(s2, new TextMessage("{\"type\":\"ping\"}"));
        verify(s2).close(any(CloseStatus.class));
        assertEquals(0, registry.sessionCount(5L));
        assertTrue(sent2.isEmpty());
    }

    @Test
    @DisplayName("心跳 ping：关闭连接抛异常时仍完成清理且不向外抛出")
    void pingCloseFailureStillCleans() throws Exception {
        List<String> sent = new ArrayList<>();
        WebSocketSession s = session("s1", attrs(4L, 0), sent);
        handler.afterConnectionEstablished(s);
        when(userStatusCache.getSnapshot(4L)).thenReturn(new UserStatusCache.AuthSnapshot(0, 0));
        doThrow(new RuntimeException("close failed")).when(s).close(any(CloseStatus.class));
        doThrow(new RuntimeException("close failed")).when(s).close();

        assertDoesNotThrow(() -> handler.handleTextMessage(s, new TextMessage("{\"type\":\"ping\"}")));
        assertEquals(0, registry.sessionCount(4L));
    }

    @Test
    @DisplayName("非 ping/非法 JSON/超长/空消息：静默忽略，不响应也不关闭")
    void nonPingAndMalformedMessagesIgnored() throws Exception {
        List<String> sent = new ArrayList<>();
        WebSocketSession s = session("s1", attrs(4L, 0), sent);
        handler.afterConnectionEstablished(s);
        sent.clear();

        handler.handleTextMessage(s, new TextMessage("{\"type\":\"hello\"}"));
        handler.handleTextMessage(s, new TextMessage("not-json"));
        handler.handleTextMessage(s, new TextMessage("null"));
        handler.handleTextMessage(s, new TextMessage("{\"type\":123}"));
        handler.handleTextMessage(s, new TextMessage(""));
        handler.handleTextMessage(s, new TextMessage("x".repeat(600)));
        handler.handleTextMessage(s, null);

        assertTrue(sent.isEmpty());
        assertEquals(1, registry.sessionCount(4L));
        verify(s, never()).close();
        verify(s, never()).close(any(CloseStatus.class));
    }

    @Test
    @DisplayName("JSON 解析返回 null（如空节点）时静默忽略")
    void nullJsonNodeIgnored() throws Exception {
        ObjectMapper nullMapper = mock(ObjectMapper.class);
        when(nullMapper.readTree(any(String.class))).thenReturn(null);
        RealtimeWebSocketHandler nullNodeHandler = new RealtimeWebSocketHandler(registry, userStatusCache, nullMapper);
        List<String> sent = new ArrayList<>();
        WebSocketSession s = session("s1", attrs(4L, 0), sent);
        nullNodeHandler.afterConnectionEstablished(s);
        sent.clear();

        nullNodeHandler.handleTextMessage(s, new TextMessage("{\"type\":\"ping\"}"));

        assertTrue(sent.isEmpty());
        verify(s, never()).close();
        verify(s, never()).close(any(CloseStatus.class));
    }

    @Test
    @DisplayName("session.attributes 为 null：视为无 uid 关闭且不抛异常")
    void nullAttributesTreatedAsNoUid() throws Exception {
        WebSocketSession s = mock(WebSocketSession.class);
        when(s.getId()).thenReturn("s-null-attrs");
        when(s.getAttributes()).thenReturn(null);
        when(s.isOpen()).thenReturn(true);

        assertDoesNotThrow(() -> handler.afterConnectionEstablished(s));
        verify(s).close();
        assertDoesNotThrow(() -> handler.handleTextMessage(s, new TextMessage("{\"type\":\"ping\"}")));
        assertEquals(0, registry.totalSessionCount());
    }

    @Test
    @DisplayName("连接关闭异常安全处理：已关闭会话不重复关闭，关闭抛异常不向外抛出")
    void closeQuietlyHandlesClosedAndThrowingSession() throws Exception {
        WebSocketSession closed = mock(WebSocketSession.class);
        when(closed.getId()).thenReturn("s-closed");
        when(closed.getAttributes()).thenReturn(new HashMap<>());
        when(closed.isOpen()).thenReturn(false);
        handler.afterConnectionEstablished(closed);
        verify(closed, never()).close();

        WebSocketSession throwing = mock(WebSocketSession.class);
        when(throwing.getId()).thenReturn("s-throwing");
        when(throwing.getAttributes()).thenReturn(new HashMap<>());
        when(throwing.isOpen()).thenReturn(true);
        doThrow(new RuntimeException("close failed")).when(throwing).close();
        assertDoesNotThrow(() -> handler.afterConnectionEstablished(throwing));
        verify(throwing).close();
    }

    @Test
    @DisplayName("缺少 uid 属性的消息直接忽略")
    void messageWithoutUidIgnored() throws Exception {
        List<String> sent = new ArrayList<>();
        WebSocketSession s = session("s1", new HashMap<>(), sent);
        assertDoesNotThrow(() -> handler.handleTextMessage(s, new TextMessage("{\"type\":\"ping\"}")));
        assertTrue(sent.isEmpty());
    }

    @Test
    @DisplayName("uid/tokenVersion 以其他 Number 类型写入属性时也能正确读取")
    void numberAttributesAccepted() throws Exception {
        List<String> sent = new ArrayList<>();
        WebSocketSession s = session("s1", attrs(4, 2L), sent);
        when(userStatusCache.getSnapshot(4L)).thenReturn(new UserStatusCache.AuthSnapshot(1, 2));

        handler.afterConnectionEstablished(s);
        sent.clear();
        handler.handleTextMessage(s, new TextMessage("{\"type\":\"ping\"}"));

        assertEquals(1, sent.size());
        assertTrue(sent.get(0).contains("\"type\":\"pong\""));
    }

    @Test
    @DisplayName("传输异常：注销会话并关闭连接；空会话/空异常安全处理")
    void transportErrorUnregistersAndCloses() throws Exception {
        List<String> sent = new ArrayList<>();
        WebSocketSession s = session("s1", attrs(4L, 0), sent);
        handler.afterConnectionEstablished(s);

        handler.handleTransportError(s, new RuntimeException("reset"));

        assertEquals(0, registry.sessionCount(4L));
        verify(s).close();
        assertDoesNotThrow(() -> handler.handleTransportError(null, null));
    }

    @Test
    @DisplayName("连接关闭：注销会话；空会话安全处理")
    void connectionClosedUnregisters() throws Exception {
        List<String> sent = new ArrayList<>();
        WebSocketSession s = session("s1", attrs(4L, 0), sent);
        handler.afterConnectionEstablished(s);

        handler.afterConnectionClosed(s, CloseStatus.NORMAL);

        assertEquals(0, registry.sessionCount(4L));
        assertDoesNotThrow(() -> handler.afterConnectionClosed(null, CloseStatus.NORMAL));
    }
}
