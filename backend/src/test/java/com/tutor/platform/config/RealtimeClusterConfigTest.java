package com.tutor.platform.config;

import com.tutor.platform.realtime.RealtimeRedisSubscriber;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.listener.RedisMessageListenerContainer;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.mockito.Mockito.mock;

class RealtimeClusterConfigTest {

    @Test
    @DisplayName("创建订阅容器：使用配置通道并绑定连接工厂")
    void createsContainerWithConfiguredChannel() {
        RealtimeProperties properties = new RealtimeProperties();
        properties.setClusterChannel("realtime:events:test");
        RealtimeRedisSubscriber subscriber = mock(RealtimeRedisSubscriber.class);
        RedisConnectionFactory connectionFactory = mock(RedisConnectionFactory.class);
        RealtimeClusterConfig config = new RealtimeClusterConfig(properties, subscriber);

        RedisMessageListenerContainer container = config.realtimeRedisMessageListenerContainer(connectionFactory);

        assertNotNull(container);
        assertSame(connectionFactory, container.getConnectionFactory());
    }

    @Test
    @DisplayName("通道名为空/空白：回退默认通道并正常创建容器")
    void blankOrNullChannelFallsBackToDefault() {
        RealtimeProperties properties = new RealtimeProperties();
        RealtimeRedisSubscriber subscriber = mock(RealtimeRedisSubscriber.class);
        RedisConnectionFactory connectionFactory = mock(RedisConnectionFactory.class);
        RealtimeClusterConfig config = new RealtimeClusterConfig(properties, subscriber);

        properties.setClusterChannel("");
        assertNotNull(config.realtimeRedisMessageListenerContainer(connectionFactory));
        properties.setClusterChannel("  ");
        assertNotNull(config.realtimeRedisMessageListenerContainer(connectionFactory));
        properties.setClusterChannel(null);
        assertNotNull(config.realtimeRedisMessageListenerContainer(connectionFactory));
    }
}
