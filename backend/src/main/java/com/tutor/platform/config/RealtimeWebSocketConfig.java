package com.tutor.platform.config;

import com.tutor.platform.realtime.RealtimeHandshakeInterceptor;
import com.tutor.platform.realtime.RealtimeWebSocketHandler;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.handler.SimpleUrlHandlerMapping;
import org.springframework.web.socket.server.support.WebSocketHttpRequestHandler;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 原生 WebSocket 端点注册：/ws/realtime。
 *
 * <p>仅使用 Spring WebSocket 原生能力，不启用 STOMP/SockJS；通过 app.realtime.enabled 可整体关闭。
 * Origin 白名单统一由 {@link RealtimeHandshakeInterceptor} 按 app.realtime.allowed-origins 精确校验
 * （支持解析微信小程序/开发者工具逗号拼接的 Origin，忽略 undefined/null/空段；不使用通配 *）。
 *
 * <p>不使用 WebSocketConfigurer 默认注册：其内置 OriginHandshakeInterceptor 只做精确字符串匹配，
 * 无法解析逗号拼接 Origin，会在自定义拦截器放行后再次 403。
 */
@Configuration
@RequiredArgsConstructor
@ConditionalOnProperty(prefix = "app.realtime", name = "enabled", havingValue = "true", matchIfMissing = true)
public class RealtimeWebSocketConfig {

    private final RealtimeWebSocketHandler realtimeWebSocketHandler;
    private final RealtimeHandshakeInterceptor realtimeHandshakeInterceptor;

    @Bean
    public WebSocketHttpRequestHandler realtimeWebSocketHttpRequestHandler() {
        WebSocketHttpRequestHandler handler = new WebSocketHttpRequestHandler(realtimeWebSocketHandler);
        handler.setHandshakeInterceptors(List.of(realtimeHandshakeInterceptor));
        return handler;
    }

    @Bean
    public SimpleUrlHandlerMapping realtimeWebSocketHandlerMapping(
            WebSocketHttpRequestHandler realtimeWebSocketHttpRequestHandler) {
        Map<String, Object> urlMap = new LinkedHashMap<>();
        urlMap.put("/ws/realtime", realtimeWebSocketHttpRequestHandler);
        SimpleUrlHandlerMapping mapping = new SimpleUrlHandlerMapping();
        mapping.setOrder(1);
        mapping.setUrlMap(urlMap);
        return mapping;
    }
}
