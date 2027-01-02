package com.tutor.platform.config;

import com.tutor.platform.realtime.RealtimeRedisSubscriber;
import com.tutor.platform.realtime.RedisRealtimeClusterPublisher;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.listener.ChannelTopic;
import org.springframework.data.redis.listener.RedisMessageListenerContainer;

/**
 * 实时消息跨实例广播（Redis Pub/Sub）订阅容器。
 *
 * <p>通道由 app.realtime.clusterChannel 配置（默认 realtime:events）；app.realtime.enabled=false 时不启动订阅容器。
 * 容器由 Spring 管理生命周期，Redis 短暂不可用时按恢复间隔重试，不影响应用主流程与其他接口。
 */
@Configuration
@RequiredArgsConstructor
@ConditionalOnProperty(prefix = "app.realtime", name = "enabled", havingValue = "true", matchIfMissing = true)
public class RealtimeClusterConfig {

    private static final long RECOVERY_INTERVAL_MS = 5000L;

    private final RealtimeProperties properties;
    private final RealtimeRedisSubscriber subscriber;

    @Bean
    public RedisMessageListenerContainer realtimeRedisMessageListenerContainer(RedisConnectionFactory connectionFactory) {
        RedisMessageListenerContainer container = new RedisMessageListenerContainer();
        container.setConnectionFactory(connectionFactory);
        container.setRecoveryInterval(RECOVERY_INTERVAL_MS);
        String channel = properties.getClusterChannel();
        if (channel == null || channel.isBlank()) {
            channel = RedisRealtimeClusterPublisher.DEFAULT_CHANNEL;
        }
        container.addMessageListener(subscriber, new ChannelTopic(channel));
        return container;
    }
}
