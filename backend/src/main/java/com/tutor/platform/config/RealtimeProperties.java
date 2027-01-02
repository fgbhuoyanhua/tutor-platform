package com.tutor.platform.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * 实时消息与通知（WebSocket 一期）配置：全部走 application.yml，允许整体关闭。
 */
@Data
@Component
@ConfigurationProperties(prefix = "app.realtime")
public class RealtimeProperties {

    /** 是否启用实时通道；关闭后票据接口返回 503，WebSocket 端点不注册 */
    private boolean enabled = true;

    /** 一次性连接票据有效期（秒） */
    private long ticketTtlSeconds = 60L;

    /** 允许的浏览器 Origin 白名单（开发环境为 Vite 地址，生产通过环境变量配置） */
    private List<String> allowedOrigins = new ArrayList<>();

    /** Redis Pub/Sub 跨实例广播通道名（多实例部署时所有实例需配置为同一通道；Redis Pub/Sub 不按 db 隔离） */
    private String clusterChannel = "realtime:events";
}
