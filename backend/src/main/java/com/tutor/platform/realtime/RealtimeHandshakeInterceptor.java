package com.tutor.platform.realtime;

import com.tutor.platform.config.RealtimeProperties;
import com.tutor.platform.security.UserStatusCache;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.WebSocketHandler;
import org.springframework.web.socket.server.HandshakeInterceptor;
import org.springframework.web.util.UriComponentsBuilder;

import java.net.URI;
import java.util.List;
import java.util.Map;

/**
 * WebSocket 握手鉴权拦截器：唯一入口是「HTTP 登录后签发的一次性票据」。
 *
 * <p>校验顺序：通道开关 → Origin 白名单 → 票据存在且原子消费成功 → 账号当前状态与 tokenVersion 复核。
 * 任一环节失败直接拒绝升级（401/403/503），不向客户端发送任何业务事件；日志不打印票据或 JWT。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class RealtimeHandshakeInterceptor implements HandshakeInterceptor {

    public static final String ATTR_UID = "realtimeUid";
    public static final String ATTR_TOKEN_VERSION = "realtimeTokenVersion";

    private final RealtimeTicketService ticketService;
    private final UserStatusCache userStatusCache;
    private final RealtimeProperties properties;

    @Override
    public boolean beforeHandshake(ServerHttpRequest request, ServerHttpResponse response,
                                   WebSocketHandler wsHandler, Map<String, Object> attributes) {
        if (!properties.isEnabled()) {
            response.setStatusCode(HttpStatus.SERVICE_UNAVAILABLE);
            return false;
        }
        if (!originAllowed(request)) {
            response.setStatusCode(HttpStatus.FORBIDDEN);
            return false;
        }
        String ticket = extractTicket(request);
        if (ticket == null || ticket.isBlank()) {
            response.setStatusCode(HttpStatus.UNAUTHORIZED);
            return false;
        }
        try {
            RealtimeTicketService.TicketPayload payload = ticketService.consume(ticket);
            if (payload == null || payload.uid() == null) {
                response.setStatusCode(HttpStatus.UNAUTHORIZED);
                return false;
            }
            UserStatusCache.AuthSnapshot snapshot = userStatusCache.getSnapshot(payload.uid());
            if (snapshot == null) {
                response.setStatusCode(HttpStatus.UNAUTHORIZED);
                return false;
            }
            if (snapshot.status() != 1) {
                response.setStatusCode(HttpStatus.FORBIDDEN);
                return false;
            }
            if (snapshot.tokenVersion() != payload.tokenVersion()) {
                response.setStatusCode(HttpStatus.UNAUTHORIZED);
                return false;
            }
            attributes.put(ATTR_UID, payload.uid());
            attributes.put(ATTR_TOKEN_VERSION, payload.tokenVersion());
            return true;
        } catch (Exception e) {
            // 校验链路任何异常一律拒绝升级（fail closed）
            log.warn("实时连接握手校验异常，已拒绝: {}", e.getMessage());
            response.setStatusCode(HttpStatus.UNAUTHORIZED);
            return false;
        }
    }

    @Override
    public void afterHandshake(ServerHttpRequest request, ServerHttpResponse response,
                               WebSocketHandler wsHandler, Exception exception) {
        // 无额外清理
    }

    private boolean originAllowed(ServerHttpRequest request) {
        String origin = request.getHeaders().getOrigin();
        if (origin == null || origin.isBlank()) {
            // 非浏览器客户端（测试/运维脚本）不带 Origin，仍受一次性票据与账号状态校验约束
            return true;
        }
        List<String> allowed = properties.getAllowedOrigins();
        return allowed != null && allowed.contains(origin);
    }

    private String extractTicket(ServerHttpRequest request) {
        try {
            URI uri = request.getURI();
            if (uri == null || uri.getRawQuery() == null || uri.getRawQuery().isEmpty()) {
                return null;
            }
            return UriComponentsBuilder.fromUri(uri).build().getQueryParams().getFirst("ticket");
        } catch (Exception e) {
            return null;
        }
    }
}
