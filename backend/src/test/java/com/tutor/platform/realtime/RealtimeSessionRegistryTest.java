package com.tutor.platform.realtime;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.WebSocketMessage;
import org.springframework.web.socket.WebSocketSession;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class RealtimeSessionRegistryTest {

    private final ObjectMapper objectMapper = new ObjectMapper();

    private WebSocketSession session(String id, List<String> sent) throws Exception {
        WebSocketSession s = mock(WebSocketSession.class);
        when(s.getId()).thenReturn(id);
        when(s.isOpen()).thenReturn(true);
        doAnswer(inv -> {
            WebSocketMessage<?> msg = inv.getArgument(0);
            sent.add(String.valueOf(msg.getPayload()));
            return null;
        }).when(s).sendMessage(any(WebSocketMessage.class));
        return s;
    }

    private Map<String, Object> event(String type) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("type", type);
        return m;
    }

    @Test
    @DisplayName("单用户单连接：注册后推送 JSON，事件内容原样送达")
    void registerAndSendToUser() throws Exception {
        RealtimeSessionRegistry registry = new RealtimeSessionRegistry(objectMapper);
        List<String> sent = new ArrayList<>();
        WebSocketSession s1 = session("s1", sent);

        registry.register(1L, s1);
        assertEquals(1, registry.sessionCount(1L));
        assertEquals(1, registry.totalSessionCount());
        assertEquals(Set.of(1L), registry.onlineUserIds());

        registry.sendToUser(1L, event("message"));
        assertEquals(List.of("{\"type\":\"message\"}"), sent);
    }

    @Test
    @DisplayName("同用户多标签页：全部收到；注销其中一个不影响另一个")
    void multiTabDeliveryAndUnregisterIsolation() throws Exception {
        RealtimeSessionRegistry registry = new RealtimeSessionRegistry(objectMapper);
        List<String> sent1 = new ArrayList<>();
        List<String> sent2 = new ArrayList<>();
        registry.register(1L, session("s1", sent1));
        registry.register(1L, session("s2", sent2));
        assertEquals(2, registry.sessionCount(1L));

        registry.sendToUser(1L, event("first"));
        assertEquals(1, sent1.size());
        assertEquals(1, sent2.size());

        registry.unregister(1L, "s1");
        assertEquals(1, registry.sessionCount(1L));
        registry.sendToUser(1L, event("second"));
        assertEquals(1, sent1.size(), "已注销的标签页不再收到事件");
        assertEquals(2, sent2.size());
    }

    @Test
    @DisplayName("无连接/空参数：安全 no-op，不抛异常")
    void noopForUnknownUsersAndNullArguments() {
        RealtimeSessionRegistry registry = new RealtimeSessionRegistry(objectMapper);
        assertDoesNotThrow(() -> {
            registry.sendToUser(99L, event("x"));
            registry.sendToUser(null, event("x"));
            registry.sendToUser(1L, null);
            registry.sendToSession(null, "s", event("x"));
            registry.sendToSession(1L, null, event("x"));
            registry.sendToSession(1L, "s", null);
            registry.sendToSession(1L, "missing", event("x"));
            registry.broadcast(null);
            registry.unregister(null, "s");
            registry.unregister(1L, null);
            registry.unregister(99L, "s");
            registry.closeWithAuthExpired(null, "s");
            registry.closeWithAuthExpired(1L, null);
            registry.closeWithAuthExpired(1L, "missing");
        });
        assertEquals(0, registry.totalSessionCount());
        assertEquals(0, registry.sessionCount(null));
        assertEquals(0, registry.sessionCount(99L));
        WebSocketSession raw = mock(WebSocketSession.class);
        assertSame(raw, registry.register(null, raw));
        assertSame(null, registry.register(1L, null));
        assertEquals(0, registry.totalSessionCount());
    }

    @Test
    @DisplayName("已关闭会话：发送时直接清理，不调用 sendMessage")
    void closedSessionIsRemovedOnSend() throws Exception {
        RealtimeSessionRegistry registry = new RealtimeSessionRegistry(objectMapper);
        List<String> sent = new ArrayList<>();
        WebSocketSession s1 = session("s1", sent);
        registry.register(1L, s1);
        when(s1.isOpen()).thenReturn(false);

        registry.sendToUser(1L, event("x"));

        assertTrue(sent.isEmpty());
        assertEquals(0, registry.sessionCount(1L));
        verify(s1, never()).sendMessage(any());
    }

    @Test
    @DisplayName("发送失败：清理该会话并关闭，其他会话仍正常收到")
    void sendFailureRemovesAndClosesSession() throws Exception {
        RealtimeSessionRegistry registry = new RealtimeSessionRegistry(objectMapper);
        List<String> sent1 = new ArrayList<>();
        List<String> sent2 = new ArrayList<>();
        WebSocketSession s1 = session("s1", sent1);
        WebSocketSession s2 = session("s2", sent2);
        doThrow(new RuntimeException("broken pipe")).when(s1).sendMessage(any(WebSocketMessage.class));
        registry.register(1L, s1);
        registry.register(1L, s2);

        registry.sendToUser(1L, event("x"));

        assertEquals(1, registry.sessionCount(1L));
        assertEquals(1, sent2.size());
        verify(s1).close();
    }

    @Test
    @DisplayName("sendToSession 只发给指定会话（ready/pong 用）")
    void sendToSessionTargetsSingleSession() throws Exception {
        RealtimeSessionRegistry registry = new RealtimeSessionRegistry(objectMapper);
        List<String> sent1 = new ArrayList<>();
        List<String> sent2 = new ArrayList<>();
        registry.register(1L, session("s1", sent1));
        registry.register(1L, session("s2", sent2));

        registry.sendToSession(1L, "s2", event("ready"));

        assertTrue(sent1.isEmpty());
        assertEquals(List.of("{\"type\":\"ready\"}"), sent2);
    }

    @Test
    @DisplayName("广播：覆盖所有用户与全部标签页")
    void broadcastReachesAllUsersAndTabs() throws Exception {
        RealtimeSessionRegistry registry = new RealtimeSessionRegistry(objectMapper);
        List<String> sent = Collections.synchronizedList(new ArrayList<>());
        registry.register(1L, session("s1", sent));
        registry.register(1L, session("s2", sent));
        registry.register(2L, session("s3", sent));

        registry.broadcast(event("announcement"));

        assertEquals(3, sent.size());
        assertEquals(2, registry.onlineUserIds().size());
        assertEquals(3, registry.totalSessionCount());
    }

    @Test
    @DisplayName("账号失效关闭：close code 4001 并清理；关闭异常不抛出")
    void closeWithAuthExpiredClosesAndCleans() throws Exception {
        RealtimeSessionRegistry registry = new RealtimeSessionRegistry(objectMapper);
        List<String> sent = new ArrayList<>();
        WebSocketSession s1 = session("s1", sent);
        registry.register(4L, s1);

        registry.closeWithAuthExpired(4L, "s1");

        ArgumentCaptor<CloseStatus> statusCaptor = ArgumentCaptor.forClass(CloseStatus.class);
        verify(s1).close(statusCaptor.capture());
        assertEquals(RealtimeSessionRegistry.CLOSE_CODE_AUTH_EXPIRED, statusCaptor.getValue().getCode());
        assertEquals(4001, statusCaptor.getValue().getCode());
        assertEquals(0, registry.sessionCount(4L));

        // 再次关闭同一会话：无残留，安全 no-op
        assertDoesNotThrow(() -> registry.closeWithAuthExpired(4L, "s1"));

        // 关闭抛异常：仍清理会话且不向调用方抛出
        WebSocketSession s2 = session("s2", new ArrayList<>());
        registry.register(5L, s2);
        doThrow(new RuntimeException("close failed")).when(s2).close(any(CloseStatus.class));
        doThrow(new RuntimeException("close failed")).when(s2).close();
        assertDoesNotThrow(() -> registry.closeWithAuthExpired(5L, "s2"));
        assertEquals(0, registry.sessionCount(5L));

        // 会话已关闭：不再调用 close(CloseStatus)，但仍清理注册表
        WebSocketSession s3 = session("s3", new ArrayList<>());
        registry.register(6L, s3);
        when(s3.isOpen()).thenReturn(false);
        registry.closeWithAuthExpired(6L, "s3");
        verify(s3, never()).close(any(CloseStatus.class));
        assertEquals(0, registry.sessionCount(6L));
    }

    @Test
    @DisplayName("序列化失败：吞掉异常，不发送也不抛出")
    void serializationFailureIsIgnored() throws Exception {
        ObjectMapper badMapper = mock(ObjectMapper.class);
        when(badMapper.writeValueAsString(any())).thenThrow(new RuntimeException("json error"));
        RealtimeSessionRegistry registry = new RealtimeSessionRegistry(badMapper);
        List<String> sent = new ArrayList<>();
        registry.register(1L, session("s1", sent));

        assertDoesNotThrow(() -> {
            registry.sendToUser(1L, event("x"));
            registry.broadcast(event("y"));
            registry.sendToSession(1L, "s1", event("z"));
        });
        assertTrue(sent.isEmpty());
    }

    @Test
    @DisplayName("并发注册/注销安全，最终无残留；closeAll 关闭全部会话")
    void concurrentRegisterUnregisterAndCloseAll() throws Exception {
        RealtimeSessionRegistry registry = new RealtimeSessionRegistry(objectMapper);
        int threads = 8;
        int perThread = 25;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch latch = new CountDownLatch(1);
        AtomicInteger failures = new AtomicInteger();
        List<WebSocketSession> active = Collections.synchronizedList(new ArrayList<>());
        for (int t = 0; t < threads; t++) {
            final int thread = t;
            pool.submit(() -> {
                try {
                    latch.await();
                    for (int i = 0; i < perThread; i++) {
                        String id = "s-" + thread + "-" + i;
                        WebSocketSession s = session(id, new ArrayList<>());
                        long uid = i % 3 + 1;
                        registry.register(uid, s);
                        if (i % 2 == 0) {
                            registry.unregister(uid, id);
                        } else {
                            active.add(s);
                        }
                    }
                } catch (Exception e) {
                    failures.incrementAndGet();
                }
            });
        }
        latch.countDown();
        pool.shutdown();
        assertTrue(pool.awaitTermination(10, TimeUnit.SECONDS));
        assertEquals(0, failures.get());
        assertEquals(threads * (perThread / 2), registry.totalSessionCount());

        registry.closeAll();
        assertEquals(0, registry.totalSessionCount());
        for (WebSocketSession s : active) {
            verify(s, times(1)).close();
        }
    }

    @Test
    @DisplayName("closeAll 吞掉关闭异常、跳过已关闭会话并清空注册表")
    void closeAllSwallowsCloseErrors() throws Exception {
        RealtimeSessionRegistry registry = new RealtimeSessionRegistry(objectMapper);
        WebSocketSession s1 = session("s1", new ArrayList<>());
        doThrow(new RuntimeException("boom")).when(s1).close();
        registry.register(1L, s1);
        WebSocketSession closed = session("s2", new ArrayList<>());
        when(closed.isOpen()).thenReturn(false);
        registry.register(2L, closed);
        assertDoesNotThrow(registry::closeAll);
        assertEquals(0, registry.totalSessionCount());
        assertEquals(0, registry.sessionCount(1L));
        verify(closed, never()).close();
    }
}
