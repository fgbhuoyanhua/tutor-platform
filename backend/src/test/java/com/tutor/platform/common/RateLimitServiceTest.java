package com.tutor.platform.common;

import com.tutor.platform.config.RateLimitProperties;
import jakarta.servlet.http.HttpServletRequest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.RedisSystemException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 写接口限流核心用例：超限拒绝、Redis 故障放行、登录双维度、key TTL 与身份绑定。
 */
@ExtendWith(MockitoExtension.class)
class RateLimitServiceTest {

    @Mock
    private StringRedisTemplate redisTemplate;

    @Mock
    private ValueOperations<String, String> ops;

    @Mock
    private HttpServletRequest request;

    private RateLimitService service;

    @BeforeEach
    void setUp() {
        service = new RateLimitService(redisTemplate, new RateLimitProperties());
    }

    @Test
    @DisplayName("下单超过阈值：429，key 按 userId 绑定且带 TTL")
    void orderOverLimitRejectsWith429() {
        when(redisTemplate.opsForValue()).thenReturn(ops);
        when(ops.setIfAbsent(anyString(), eq("0"), eq(60L), eq(TimeUnit.SECONDS))).thenReturn(true);
        when(ops.increment(anyString())).thenReturn(21L);

        BizException ex = assertThrows(BizException.class,
                () -> service.checkOrder(7L, request));

        assertEquals(429, ex.getCode());
        assertEquals("请求过于频繁，请稍后再试", ex.getMessage());
        verify(ops).setIfAbsent(eq("rate:order:u:7"), eq("0"), eq(60L), eq(TimeUnit.SECONDS));
    }

    @Test
    @DisplayName("下单限流按 userId 隔离：A 超限不影响 B，两个 key 不同")
    void orderLimitIsIsolatedByUser() {
        Map<String, Long> counters = new HashMap<>();
        when(redisTemplate.opsForValue()).thenReturn(ops);
        when(ops.setIfAbsent(anyString(), eq("0"), eq(60L), eq(TimeUnit.SECONDS))).thenReturn(true);
        when(ops.increment(anyString())).thenAnswer(invocation ->
                counters.merge(invocation.getArgument(0, String.class), 1L, Long::sum));

        // 用户 A 打满 20 次，第 21 次触发 429
        for (int i = 0; i < 20; i++) {
            assertDoesNotThrow(() -> service.checkOrder(101L, request));
        }
        BizException ex = assertThrows(BizException.class, () -> service.checkOrder(101L, request));
        assertEquals(429, ex.getCode());

        // 用户 B 不受 A 的计数影响，仍然放行
        assertDoesNotThrow(() -> service.checkOrder(202L, request));
        assertEquals(21L, counters.get("rate:order:u:101"));
        assertEquals(1L, counters.get("rate:order:u:202"));

        verify(ops, times(21)).setIfAbsent(eq("rate:order:u:101"), eq("0"), eq(60L), eq(TimeUnit.SECONDS));
        verify(ops, times(1)).setIfAbsent(eq("rate:order:u:202"), eq("0"), eq(60L), eq(TimeUnit.SECONDS));
    }

    @Test
    @DisplayName("Redis 连接失败：不抛业务异常，降级放行")
    void redisConnectionFailureFallsOpen() {
        when(redisTemplate.opsForValue())
                .thenThrow(new RedisConnectionFailureException("redis down"));

        assertDoesNotThrow(() -> service.checkOrder(7L, request));
    }

    @Test
    @DisplayName("Redis 其他异常（RedisSystemException）：同样降级放行")
    void redisSystemExceptionFallsOpen() {
        // Spring Data Redis 3.5 没有 RedisException 基类；RedisSystemException 是实际存在的其他 Redis 异常。
        when(redisTemplate.opsForValue())
                .thenThrow(new RedisSystemException("redis system", new RuntimeException("boom")));

        assertDoesNotThrow(() -> service.checkOrder(7L, request));
    }

    @Test
    @DisplayName("Redis 超时：不抛业务异常，降级放行")
    void redisTimeoutFallsOpen() {
        // Spring Data Redis 3.5 没有 RedisTimeoutException，使用 QueryTimeoutException 模拟超时。
        when(redisTemplate.opsForValue()).thenThrow(new QueryTimeoutException("redis timeout"));

        assertDoesNotThrow(() -> service.checkMessage(7L, request));
    }

    @Test
    @DisplayName("登录用户名维度超限：429，key 按用户名绑定")
    void loginUsernameOverLimitRejects() {
        when(redisTemplate.opsForValue()).thenReturn(ops);
        when(request.getRemoteAddr()).thenReturn("10.0.0.1");
        when(ops.setIfAbsent(anyString(), eq("0"), eq(60L), eq(TimeUnit.SECONDS))).thenReturn(true);
        when(ops.increment(anyString())).thenAnswer(invocation ->
                invocation.getArgument(0, String.class).contains(":user:") ? 21L : 1L);

        BizException ex = assertThrows(BizException.class,
                () -> service.checkLogin("student01", request));

        assertEquals(429, ex.getCode());
        verify(ops).setIfAbsent(eq("rate:login:user:student01"), eq("0"), eq(60L), eq(TimeUnit.SECONDS));
    }

    @Test
    @DisplayName("登录 IP 维度超限：429，key 按 IP 绑定")
    void loginIpOverLimitRejects() {
        when(redisTemplate.opsForValue()).thenReturn(ops);
        when(request.getRemoteAddr()).thenReturn("10.0.0.2");
        when(ops.setIfAbsent(anyString(), eq("0"), eq(60L), eq(TimeUnit.SECONDS))).thenReturn(true);
        when(ops.increment(anyString())).thenAnswer(invocation ->
                invocation.getArgument(0, String.class).contains(":ip:") ? 21L : 1L);

        BizException ex = assertThrows(BizException.class,
                () -> service.checkLogin("student01", request));

        assertEquals(429, ex.getCode());
        verify(ops).setIfAbsent(eq("rate:login:ip:10.0.0.2"), eq("0"), eq(60L), eq(TimeUnit.SECONDS));
    }
}
