package com.tutor.platform.realtime;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.tutor.platform.security.UserStatusCache;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.TextWebSocketHandler;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 实时 WebSocket 端点处理器（/ws/realtime）。
 *
 * <p>握手成功（已由 {@link RealtimeHandshakeInterceptor} 完成票据与账号校验）后下发 ready；
 * 客户端每 25 秒发送 {"type":"ping"}，服务端复核账号状态与 tokenVersion 后回 pong，
 * 失效则以 close code 4001 主动断开。仅处理心跳文本，不接收任何业务指令。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class RealtimeWebSocketHandler extends TextWebSocketHandler {

    private final RealtimeSessionRegistry registry;
    private final UserStatusCache userStatusCache;
    private final ObjectMapper objectMapper;

    @Override
    public void afterConnectionEstablished(WebSocketSession session) throws Exception {
        if (session == null) {
            return;
        }
        Long uid = uidOf(session);
        if (uid == null) {
            closeQuietly(session);
            return;
        }
        registry.register(uid, session);
        Map<String, Object> ready = new LinkedHashMap<>();
        ready.put("type", "ready");
        registry.sendToSession(uid, session.getId(), ready);
        log.debug("Realtime session opened: uid={} sessionId={} activeSessions={}",
                uid, session.getId(), registry.sessionCount(uid));
    }

    @Override
    protected void handleTextMessage(WebSocketSession session, TextMessage message) throws Exception {
        Long uid = uidOf(session);
        if (uid == null || message == null) {
            return;
        }
        if (!"ping".equals(parseType(message.getPayload()))) {
            return;
        }
        if (!authStillValid(uid, tokenVersionOf(session))) {
            registry.closeWithAuthExpired(uid, session.getId());
            return;
        }
        Map<String, Object> pong = new LinkedHashMap<>();
        pong.put("type", "pong");
        pong.put("ts", System.currentTimeMillis());
        registry.sendToSession(uid, session.getId(), pong);
    }

    @Override
    public void handleTransportError(WebSocketSession session, Throwable exception) throws Exception {
        if (session == null) {
            return;
        }
        Long uid = uidOf(session);
        registry.unregister(uid, session.getId());
        // 传输异常用 debug，避免客户端网络抖动打爆日志
        log.debug("实时连接传输异常: uid={} sessionId={} error={}", uid,
                session.getId(), exception == null ? null : exception.getMessage());
        closeQuietly(session);
    }

    @Override
    public void afterConnectionClosed(WebSocketSession session, CloseStatus status) throws Exception {
        if (session != null) {
            Long uid = uidOf(session);
            registry.unregister(uid, session.getId());
            log.debug("Realtime session closed: uid={} sessionId={} activeSessions={}",
                    uid, session.getId(), registry.sessionCount(uid));
        }
    }

    private boolean authStillValid(Long uid, Integer tokenVersion) {
        if (tokenVersion == null) {
            return false;
        }
        UserStatusCache.AuthSnapshot snapshot = userStatusCache.getSnapshot(uid);
        return snapshot != null && snapshot.status() == 1 && snapshot.tokenVersion() == tokenVersion;
    }

    private String parseType(String payload) {
        if (payload.isBlank() || payload.length() > 512) {
            return null;
        }
        try {
            JsonNode node = objectMapper.readTree(payload);
            JsonNode type = node == null ? null : node.get("type");
            return type == null || !type.isTextual() ? null : type.asText();
        } catch (Exception e) {
            // 非法 JSON 静默忽略，不打印客户端原文
            return null;
        }
    }

    private Long uidOf(WebSocketSession session) {
        if (session == null || session.getAttributes() == null) {
            return null;
        }
        Object raw = session.getAttributes().get(RealtimeHandshakeInterceptor.ATTR_UID);
        return raw instanceof Number number ? number.longValue() : null;
    }

    private Integer tokenVersionOf(WebSocketSession session) {
        Object raw = session.getAttributes().get(RealtimeHandshakeInterceptor.ATTR_TOKEN_VERSION);
        return raw instanceof Number number ? number.intValue() : null;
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
