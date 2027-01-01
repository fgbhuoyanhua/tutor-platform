package com.tutor.platform.config;

import com.tutor.platform.realtime.RealtimeHandshakeInterceptor;
import com.tutor.platform.realtime.RealtimeWebSocketHandler;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.socket.config.annotation.EnableWebSocket;
import org.springframework.web.socket.config.annotation.WebSocketConfigurer;
import org.springframework.web.socket.config.annotation.WebSocketHandlerRegistry;

import java.util.List;

/**
 * 原生 WebSocket 端点注册：/ws/realtime。
 *
 * <p>仅使用 Spring WebSocket 原生能力，不启用 STOMP/SockJS；通过 app.realtime.enabled 可整体关闭。
 * Origin 白名单来自配置（开发为 Vite 5173，生产用环境变量），不使用通配 *。
 */
@Configuration
@EnableWebSocket
@RequiredArgsConstructor
@ConditionalOnProperty(prefix = "app.realtime", name = "enabled", havingValue = "true", matchIfMissing = true)
public class RealtimeWebSocketConfig implements WebSocketConfigurer {

    private final RealtimeWebSocketHandler realtimeWebSocketHandler;
    private final RealtimeHandshakeInterceptor realtimeHandshakeInterceptor;
    private final RealtimeProperties realtimeProperties;

    @Override
    public void registerWebSocketHandlers(WebSocketHandlerRegistry registry) {
        var registration = registry.addHandler(realtimeWebSocketHandler, "/ws/realtime")
                .addInterceptors(realtimeHandshakeInterceptor);
        List<String> origins = realtimeProperties.getAllowedOrigins();
        if (origins != null && !origins.isEmpty()) {
            registration.setAllowedOrigins(origins.toArray(new String[0]));
        }
    }
}
