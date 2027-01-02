package com.tutor.platform.realtime;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.tutor.platform.config.RealtimeProperties;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class RedisRealtimeClusterPublisherTest {

    private StringRedisTemplate redisTemplate;
    private ObjectMapper objectMapper;
    private RealtimeProperties properties;
    private RealtimeClusterIdentity identity;
    private RedisRealtimeClusterPublisher publisher;

    @BeforeEach
    void setUp() {
        redisTemplate = mock(StringRedisTemplate.class);
        objectMapper = new ObjectMapper();
        properties = new RealtimeProperties();
        properties.setClusterChannel("realtime:events:test");
        identity = mock(RealtimeClusterIdentity.class);
        when(identity.id()).thenReturn("inst-1");
        publisher = new RedisRealtimeClusterPublisher(redisTemplate, objectMapper, properties, identity);
    }

    private Map<String, Object> sampleEvent(String type) {
        Map<String, Object> event = new LinkedHashMap<>();
        event.put("type", type);
        event.put("occurredAt", "2027-01-02T21:10:00");
        return event;
    }

    @Test
    @DisplayName("publishToUser：向配置通道发布带 origin/target/uid/event 的轻量信封")
    void publishToUserEnvelope() throws Exception {
        Map<String, Object> event = sampleEvent("message");
        event.put("category", "private");
        event.put("messageId", 123L);

        publisher.publishToUser(5L, event);

        ArgumentCaptor<String> payloadCaptor = ArgumentCaptor.forClass(String.class);
        verify(redisTemplate).convertAndSend(eq("realtime:events:test"), payloadCaptor.capture());
        JsonNode node = objectMapper.readTree(payloadCaptor.getValue());
        assertEquals("inst-1", node.get("origin").asText());
        assertEquals("user", node.get("target").asText());
        assertEquals(5L, node.get("uid").asLong());
        assertEquals("message", node.get("event").get("type").asText());
        assertEquals("private", node.get("event").get("category").asText());
        assertEquals(123L, node.get("event").get("messageId").asLong());
    }

    @Test
    @DisplayName("publishBroadcast：向配置通道发布 target=broadcast 信封，不含 uid")
    void publishBroadcastEnvelope() throws Exception {
        Map<String, Object> event = sampleEvent("announcement");
        event.put("announcementId", 3L);

        publisher.publishBroadcast(event);

        ArgumentCaptor<String> payloadCaptor = ArgumentCaptor.forClass(String.class);
        verify(redisTemplate).convertAndSend(eq("realtime:events:test"), payloadCaptor.capture());
        JsonNode node = objectMapper.readTree(payloadCaptor.getValue());
        assertEquals("inst-1", node.get("origin").asText());
        assertEquals("broadcast", node.get("target").asText());
        assertFalse(node.has("uid"));
        assertEquals("announcement", node.get("event").get("type").asText());
        assertEquals(3L, node.get("event").get("announcementId").asLong());
    }

    @Test
    @DisplayName("空参数：不序列化不发布")
    void nullArgumentsIgnored() {
        publisher.publishToUser(null, sampleEvent("message"));
        publisher.publishToUser(5L, null);
        publisher.publishBroadcast(null);
        verifyNoInteractions(redisTemplate);
    }

    @Test
    @DisplayName("通道关闭：不发布到 Redis")
    void disabledPublishesNothing() {
        properties.setEnabled(false);
        publisher.publishToUser(5L, sampleEvent("message"));
        publisher.publishBroadcast(sampleEvent("announcement"));
        verifyNoInteractions(redisTemplate);
    }

    @Test
    @DisplayName("通道名为空/空白时回退默认通道 realtime:events")
    void blankChannelFallsBackToDefault() {
        properties.setClusterChannel("   ");
        publisher.publishToUser(5L, sampleEvent("message"));
        properties.setClusterChannel(null);
        publisher.publishBroadcast(sampleEvent("announcement"));

        verify(redisTemplate, org.mockito.Mockito.times(2))
                .convertAndSend(eq(RedisRealtimeClusterPublisher.DEFAULT_CHANNEL), anyString());
    }

    @Test
    @DisplayName("序列化异常被吞掉：不发布且不抛异常")
    void serializationFailureSwallowed() throws Exception {
        ObjectMapper badMapper = mock(ObjectMapper.class);
        when(badMapper.writeValueAsString(any())).thenThrow(new RuntimeException("serialize failed"));
        RedisRealtimeClusterPublisher bad = new RedisRealtimeClusterPublisher(redisTemplate, badMapper, properties, identity);

        assertDoesNotThrow(() -> bad.publishToUser(5L, sampleEvent("message")));
        assertDoesNotThrow(() -> bad.publishBroadcast(sampleEvent("announcement")));
        verifyNoInteractions(redisTemplate);
    }

    @Test
    @DisplayName("Redis 发布异常被吞掉：不影响调用方")
    void redisFailureSwallowed() {
        when(redisTemplate.convertAndSend(anyString(), anyString())).thenThrow(new RuntimeException("redis down"));

        assertDoesNotThrow(() -> publisher.publishToUser(5L, sampleEvent("message")));
        assertDoesNotThrow(() -> publisher.publishBroadcast(sampleEvent("announcement")));
    }
}
