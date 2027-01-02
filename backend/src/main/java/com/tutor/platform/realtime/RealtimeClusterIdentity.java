package com.tutor.platform.realtime;

import org.springframework.stereotype.Component;

import java.util.UUID;

/**
 * 实时通道当前实例标识：用于 Redis Pub/Sub 跨实例广播时跳过本实例已本地投递的事件，避免重复推送。
 */
@Component
public class RealtimeClusterIdentity {

    private final String id = UUID.randomUUID().toString();

    public String id() {
        return id;
    }
}
