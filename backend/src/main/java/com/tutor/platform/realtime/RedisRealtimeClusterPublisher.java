package com.tutor.platform.realtime;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.tutor.platform.config.RealtimeProperties;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 基于 Redis Pub/Sub 的实时事件跨实例广播发布器。
 *
 * <p>只发布「有新东西，请刷新」的轻量事件信封（不含消息正文），由各实例订阅后投递给本地会话。
 * 本实例会话由 {@link RealtimeEventPublisher} 先本地投递，信封携带 origin 实例标识，订阅端跳过自身消息避免重复。
 * Redis 发布失败只记日志并吞掉，不影响本地已投递事件、业务落库或 HTTP 返回。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class RedisRealtimeClusterPublisher implements RealtimeClusterPublisher {

    public static final String DEFAULT_CHANNEL = "realtime:events";

    private final StringRedisTemplate redisTemplate;
    private final ObjectMapper objectMapper;
    private final RealtimeProperties properties;
    private final RealtimeClusterIdentity identity;

    @Override
    public void publishToUser(Long uid, Map<String, Object> event) {
        if (uid == null || event == null) {
            return;
        }
        Map<String, Object> envelope = new LinkedHashMap<>();
        envelope.put("origin", identity.id());
        envelope.put("target", "user");
        envelope.put("uid", uid);
        envelope.put("event", event);
        publish(envelope);
    }

    @Override
    public void publishBroadcast(Map<String, Object> event) {
        if (event == null) {
            return;
        }
        Map<String, Object> envelope = new LinkedHashMap<>();
        envelope.put("origin", identity.id());
        envelope.put("target", "broadcast");
        envelope.put("event", event);
        publish(envelope);
    }

    private void publish(Map<String, Object> envelope) {
        if (!properties.isEnabled()) {
            return;
        }
        String channel = properties.getClusterChannel();
        if (channel == null || channel.isBlank()) {
            channel = DEFAULT_CHANNEL;
        }
        try {
            String payload = objectMapper.writeValueAsString(envelope);
            redisTemplate.convertAndSend(channel, payload);
        } catch (Exception e) {
            // 不打印事件内容/uid；本地投递已完成，跨实例失败仅影响其他实例的实时刷新
            log.warn("实时事件跨实例广播失败（已忽略，本实例在线连接仍可收到）: {}", e.getMessage());
        }
    }
}
