package com.tutor.platform.realtime;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.redis.connection.Message;

import java.nio.charset.StandardCharsets;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class RealtimeRedisSubscriberTest {

    private RealtimeSessionRegistry registry;
    private ObjectMapper objectMapper;
    private RealtimeClusterIdentity identity;
    private RealtimeRedisSubscriber subscriber;

    @BeforeEach
    void setUp() {
        registry = mock(RealtimeSessionRegistry.class);
        objectMapper = new ObjectMapper();
        identity = new RealtimeClusterIdentity();
        subscriber = new RealtimeRedisSubscriber(registry, objectMapper, identity);
    }

    private Message messageOf(String payload) {
        Message message = mock(Message.class);
        when(message.getBody()).thenReturn(payload.getBytes(StandardCharsets.UTF_8));
        return message;
    }

    @Test
    @DisplayName("其他实例的 user 信封：投递给本地指定用户会话")
    @SuppressWarnings("unchecked")
    void otherInstanceUserEventDelivered() {
        String payload = "{\"origin\":\"other-inst\",\"target\":\"user\",\"uid\":5,"
                + "\"event\":{\"type\":\"message\",\"category\":\"private\",\"messageId\":123,\"fromId\":4}}";
        subscriber.onMessage(messageOf(payload), null);

        ArgumentCaptor<Map<String, Object>> captor = ArgumentCaptor.forClass(Map.class);
        verify(registry).sendToUser(eq(5L), captor.capture());
        Map<String, Object> event = captor.getValue();
        assertEquals("message", event.get("type"));
        assertEquals("private", event.get("category"));
        assertEquals(123, ((Number) event.get("messageId")).intValue());
        verify(registry, org.mockito.Mockito.never()).broadcast(anyMap());
    }

    @Test
    @DisplayName("其他实例的 broadcast 信封：投递给本地全部在线用户")
    @SuppressWarnings("unchecked")
    void otherInstanceBroadcastDelivered() {
        String payload = "{\"origin\":\"other-inst\",\"target\":\"broadcast\","
                + "\"event\":{\"type\":\"announcement\",\"announcementId\":3}}";
        subscriber.onMessage(messageOf(payload), null);

        ArgumentCaptor<Map<String, Object>> captor = ArgumentCaptor.forClass(Map.class);
        verify(registry).broadcast(captor.capture());
        assertEquals("announcement", captor.getValue().get("type"));
        assertEquals(3, ((Number) captor.getValue().get("announcementId")).intValue());
        verify(registry, org.mockito.Mockito.never()).sendToUser(anyLong(), anyMap());
    }

    @Test
    @DisplayName("本实例 origin 的信封：跳过避免重复投递")
    void ownOriginSkipped() {
        String payload = "{\"origin\":\"" + identity.id() + "\",\"target\":\"user\",\"uid\":5,"
                + "\"event\":{\"type\":\"message\",\"category\":\"private\"}}";
        subscriber.onMessage(messageOf(payload), null);
        verifyNoInteractions(registry);
    }

    @Test
    @DisplayName("非法/超长/未知目标/缺失字段消息：静默忽略，不投递不抛异常")
    void invalidMessagesIgnored() {
        Message nullMessage = mock(Message.class);
        when(nullMessage.getBody()).thenReturn(null);
        subscriber.onMessage(null, null);
        subscriber.onMessage(nullMessage, null);
        subscriber.onMessage(messageOf(""), null);
        subscriber.onMessage(messageOf("x".repeat(8193)), null);
        subscriber.onMessage(messageOf("not-json"), null);
        subscriber.onMessage(messageOf("[1,2,3]"), null);
        subscriber.onMessage(messageOf("{\"origin\":\"other\",\"target\":\"user\",\"uid\":5}"), null);
        subscriber.onMessage(messageOf("{\"origin\":\"other\",\"target\":\"user\",\"uid\":5,\"event\":\"bad\"}"), null);
        subscriber.onMessage(messageOf("{\"origin\":\"other\",\"target\":\"unknown\",\"uid\":5,\"event\":{\"type\":\"x\"}}"), null);
        subscriber.onMessage(messageOf("{\"origin\":\"other\",\"target\":\"user\",\"event\":{\"type\":\"x\"}}"), null);
        subscriber.onMessage(messageOf("{\"origin\":\"other\",\"target\":\"user\",\"uid\":\"5\",\"event\":{\"type\":\"x\"}}"), null);
        subscriber.onMessage(messageOf("{\"origin\":\"other\",\"target\":\"user\",\"uid\":0,\"event\":{\"type\":\"x\"}}"), null);
        subscriber.onMessage(messageOf("{\"origin\":\"other\",\"target\":\"user\",\"uid\":-1,\"event\":{\"type\":\"x\"}}"), null);
        verifyNoInteractions(registry);
    }

    @Test
    @DisplayName("投递异常被吞掉：不影响订阅线程")
    void deliveryFailureSwallowed() {
        doThrow(new RuntimeException("send failed")).when(registry).sendToUser(anyLong(), anyMap());
        doThrow(new RuntimeException("broadcast failed")).when(registry).broadcast(anyMap());

        assertDoesNotThrow(() -> subscriber.onMessage(messageOf(
                "{\"origin\":\"other\",\"target\":\"user\",\"uid\":5,\"event\":{\"type\":\"message\"}}"), null));
        assertDoesNotThrow(() -> subscriber.onMessage(messageOf(
                "{\"origin\":\"other\",\"target\":\"broadcast\",\"event\":{\"type\":\"announcement\"}}"), null));
    }

    @Test
    @DisplayName("实例标识：非空且不同实例不同")
    void identityIsUnique() {
        RealtimeClusterIdentity another = new RealtimeClusterIdentity();
        assertTrue(identity.id() != null && !identity.id().isBlank());
        assertNotEquals(identity.id(), another.id());
    }
}
