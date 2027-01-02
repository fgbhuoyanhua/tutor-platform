package com.tutor.platform.realtime;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.connection.Message;
import org.springframework.data.redis.connection.MessageListener;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.util.Map;

/**
 * Redis Pub/Sub 订阅端：接收其他实例发布的实时事件信封并投递给本实例的在线会话。
 *
 * <p>跳过 origin 等于本实例标识的消息（本实例已在发布时本地投递，避免重复）；
 * 非法/超长/未知目标消息静默忽略，投递异常吞掉并记日志，不影响订阅线程与业务。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class RealtimeRedisSubscriber implements MessageListener {

    /** 单条跨实例消息体上限：只允许轻量事件信封 */
    private static final int MAX_PAYLOAD_BYTES = 8192;

    private final RealtimeSessionRegistry registry;
    private final ObjectMapper objectMapper;
    private final RealtimeClusterIdentity identity;

    @Override
    public void onMessage(Message message, byte[] pattern) {
        try {
            if (message == null || message.getBody() == null) {
                return;
            }
            byte[] body = message.getBody();
            if (body.length == 0 || body.length > MAX_PAYLOAD_BYTES) {
                return;
            }
            String payload = new String(body, StandardCharsets.UTF_8);
            JsonNode node = objectMapper.readTree(payload);
            if (node == null || !node.isObject()) {
                return;
            }
            String origin = node.path("origin").asText("");
            if (identity.id().equals(origin)) {
                // 本实例已本地投递，跳过自身消息避免重复
                return;
            }
            String target = node.path("target").asText("");
            JsonNode eventNode = node.get("event");
            if (eventNode == null || !eventNode.isObject()) {
                return;
            }
            Map<String, Object> event = objectMapper.convertValue(eventNode, new TypeReference<Map<String, Object>>() {
            });
            if ("user".equals(target)) {
                JsonNode uidNode = node.get("uid");
                if (uidNode == null || !uidNode.isIntegralNumber()) {
                    return;
                }
                long uid = uidNode.asLong();
                if (uid <= 0) {
                    return;
                }
                registry.sendToUser(uid, event);
            } else if ("broadcast".equals(target)) {
                registry.broadcast(event);
            }
        } catch (Exception e) {
            // 不打印消息体，避免泄露事件内容
            log.warn("实时事件跨实例消息处理失败（已忽略）: {}", e.getMessage());
        }
    }
}
