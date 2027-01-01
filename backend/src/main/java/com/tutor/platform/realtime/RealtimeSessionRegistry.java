package com.tutor.platform.realtime;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.PreDestroy;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.ConcurrentWebSocketSessionDecorator;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 实时会话注册表（单实例内存实现）。
 *
 * <p>同一用户支持多标签页：uid → (sessionId → session)；同一 session 的并发发送由
 * {@link ConcurrentWebSocketSessionDecorator} 串行化并限制缓冲；发送失败或连接已关闭时立即清理，
 * 不把已关闭会话留在表中。多实例部署需引入 Redis Pub/Sub，本期未实现。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class RealtimeSessionRegistry {

    /** 单条发送时间上限与缓冲上限：只推送轻量事件，超出说明连接异常，直接清理 */
    private static final int SEND_TIME_LIMIT_MS = 5000;
    private static final int SEND_BUFFER_SIZE_BYTES = 64 * 1024;
    /** 账号失效/令牌版本变化时主动关闭的 WebSocket close code */
    public static final int CLOSE_CODE_AUTH_EXPIRED = 4001;

    private final ObjectMapper objectMapper;

    private final Map<Long, Map<String, WebSocketSession>> sessions = new ConcurrentHashMap<>();

    /**
     * 注册会话，返回线程安全的装饰器（同一会话并发发送自动串行化）。
     */
    public WebSocketSession register(Long uid, WebSocketSession rawSession) {
        if (uid == null || rawSession == null) {
            return rawSession;
        }
        WebSocketSession decorated = new ConcurrentWebSocketSessionDecorator(
                rawSession, SEND_TIME_LIMIT_MS, SEND_BUFFER_SIZE_BYTES);
        // 与 unregister 使用同一 key 的 compute，避免并发注册时内层 map 刚被移除导致会话丢失
        sessions.compute(uid, (k, map) -> {
            Map<String, WebSocketSession> target = map == null ? new ConcurrentHashMap<>() : map;
            target.put(rawSession.getId(), decorated);
            return target;
        });
        return decorated;
    }

    public void unregister(Long uid, String sessionId) {
        removeQuietly(uid, sessionId);
    }

    /** 仅向指定用户的指定会话发送（用于 ready / pong 单连接响应） */
    public void sendToSession(Long uid, String sessionId, Map<String, Object> event) {
        if (uid == null || sessionId == null || event == null) {
            return;
        }
        Map<String, WebSocketSession> map = sessions.get(uid);
        WebSocketSession session = map == null ? null : map.get(sessionId);
        if (session == null) {
            return;
        }
        String json = serialize(event);
        if (json != null) {
            deliver(uid, sessionId, session, json);
        }
    }

    /** 向某用户的全部标签页推送（无连接时安全 no-op） */
    public void sendToUser(Long uid, Map<String, Object> event) {
        if (uid == null || event == null) {
            return;
        }
        Map<String, WebSocketSession> map = sessions.get(uid);
        if (map == null) {
            return;
        }
        String json = serialize(event);
        if (json == null) {
            return;
        }
        for (Map.Entry<String, WebSocketSession> entry : map.entrySet()) {
            deliver(uid, entry.getKey(), entry.getValue(), json);
        }
    }

    /** 向全部在线用户广播（公告等公共事件） */
    public void broadcast(Map<String, Object> event) {
        if (event == null) {
            return;
        }
        String json = serialize(event);
        if (json == null) {
            return;
        }
        for (Map.Entry<Long, Map<String, WebSocketSession>> userEntry : sessions.entrySet()) {
            for (Map.Entry<String, WebSocketSession> entry : userEntry.getValue().entrySet()) {
                deliver(userEntry.getKey(), entry.getKey(), entry.getValue(), json);
            }
        }
    }

    /** 账号失效（禁用/改密/重置密码）时主动以 4001 关闭指定会话并清理 */
    public void closeWithAuthExpired(Long uid, String sessionId) {
        if (uid == null || sessionId == null) {
            return;
        }
        Map<String, WebSocketSession> map = sessions.get(uid);
        WebSocketSession session = map == null ? null : map.get(sessionId);
        removeQuietly(uid, sessionId);
        if (session == null) {
            return;
        }
        try {
            if (session.isOpen()) {
                session.close(new CloseStatus(CLOSE_CODE_AUTH_EXPIRED, "auth expired"));
            }
        } catch (Exception e) {
            log.debug("关闭失效实时会话失败: uid={} sessionId={} error={}", uid, sessionId, e.getMessage());
            closeQuietly(session);
        }
    }

    public int sessionCount(Long uid) {
        Map<String, WebSocketSession> map = uid == null ? null : sessions.get(uid);
        return map == null ? 0 : map.size();
    }

    public int totalSessionCount() {
        int total = 0;
        for (Map<String, WebSocketSession> map : sessions.values()) {
            total += map.size();
        }
        return total;
    }

    public Set<Long> onlineUserIds() {
        return new HashSet<>(sessions.keySet());
    }

    @PreDestroy
    public void closeAll() {
        Map<Long, Map<String, WebSocketSession>> snapshot = new HashMap<>(sessions);
        sessions.clear();
        for (Map<String, WebSocketSession> map : snapshot.values()) {
            for (WebSocketSession session : map.values()) {
                closeQuietly(session);
            }
        }
    }

    private String serialize(Map<String, Object> event) {
        try {
            return objectMapper.writeValueAsString(event);
        } catch (Exception e) {
            log.warn("实时事件序列化失败（已忽略）: {}", e.getMessage());
            return null;
        }
    }

    private void deliver(Long uid, String sessionId, WebSocketSession session, String json) {
        if (!session.isOpen()) {
            removeQuietly(uid, sessionId);
            return;
        }
        try {
            session.sendMessage(new TextMessage(json));
        } catch (Exception e) {
            // 发送失败（连接断开/缓冲超限/并发超时）：清理该会话，不影响业务与其他标签页
            log.debug("实时事件发送失败，移除会话: uid={} sessionId={} error={}", uid, sessionId, e.getMessage());
            removeQuietly(uid, sessionId);
            closeQuietly(session);
        }
    }

    private void removeQuietly(Long uid, String sessionId) {
        if (uid == null || sessionId == null) {
            return;
        }
        sessions.computeIfPresent(uid, (k, map) -> {
            map.remove(sessionId);
            return map.isEmpty() ? null : map;
        });
    }

    private void closeQuietly(WebSocketSession session) {
        try {
            if (session.isOpen()) {
                session.close();
            }
        } catch (Exception ignored) {
            // 关闭异常无需处理
        }
    }
}
