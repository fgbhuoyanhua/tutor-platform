package com.tutor.platform.common;

import com.tutor.platform.config.RateLimitProperties;
import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import jakarta.servlet.http.HttpServletRequest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.slf4j.LoggerFactory;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.RedisSystemException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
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
    private HttpServletRequest request;

    private RateLimitService service;

    private Logger rateLimitLogger;

    private ListAppender<ILoggingEvent> logAppender;

    @BeforeEach
    void setUp() {
        service = new RateLimitService(redisTemplate, new RateLimitProperties());
        rateLimitLogger = (Logger) LoggerFactory.getLogger(RateLimitService.class);
        logAppender = new ListAppender<>();
        logAppender.start();
        rateLimitLogger.addAppender(logAppender);
    }

    @AfterEach
    void tearDown() {
        if (rateLimitLogger != null && logAppender != null) {
            rateLimitLogger.detachAppender(logAppender);
        }
    }

    @Test
    @DisplayName("下单超过阈值：429，key 按 userId 绑定且带窗口秒数")
    void orderOverLimitRejectsWith429() {
        when(redisTemplate.execute(anyRedisScript(), anyList(), any())).thenReturn(21L);

        BizException ex = assertThrows(BizException.class,
                () -> service.checkOrder(7L, request));

        assertEquals(429, ex.getCode());
        assertEquals("请求过于频繁，请稍后再试", ex.getMessage());
        verify(redisTemplate).execute(anyRedisScript(), eq(List.of("rate:order:u:7")), eq("60"));
    }

    @Test
    @DisplayName("下单限流按 userId 隔离：A 超限不影响 B，两个 key 不同")
    void orderLimitIsIsolatedByUser() {
        Map<String, Long> counters = new HashMap<>();
        when(redisTemplate.execute(anyRedisScript(), anyList(), any())).thenAnswer(invocation -> {
            List<String> keys = invocation.getArgument(1);
            return counters.merge(keys.get(0), 1L, Long::sum);
        });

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

        verify(redisTemplate, times(21)).execute(anyRedisScript(), eq(List.of("rate:order:u:101")), eq("60"));
        verify(redisTemplate, times(1)).execute(anyRedisScript(), eq(List.of("rate:order:u:202")), eq("60"));
    }

    @Test
    @DisplayName("Redis 连接失败：不抛业务异常，降级放行")
    void redisConnectionFailureFallsOpen() {
        when(redisTemplate.execute(anyRedisScript(), anyList(), any()))
                .thenThrow(new RedisConnectionFailureException("redis down"));

        assertDoesNotThrow(() -> service.checkOrder(7L, request));
    }

    @Test
    @DisplayName("Redis 其他异常（RedisSystemException）：同样降级放行")
    void redisSystemExceptionFallsOpen() {
        // Spring Data Redis 3.5 没有 RedisException 基类；RedisSystemException 是实际存在的其他 Redis 异常。
        when(redisTemplate.execute(anyRedisScript(), anyList(), any()))
                .thenThrow(new RedisSystemException("redis system", new RuntimeException("boom")));

        assertDoesNotThrow(() -> service.checkOrder(7L, request));
    }

    @Test
    @DisplayName("Redis 超时：不抛业务异常，降级放行")
    void redisTimeoutFallsOpen() {
        // Spring Data Redis 3.5 没有 RedisTimeoutException，使用 QueryTimeoutException 模拟超时。
        when(redisTemplate.execute(anyRedisScript(), anyList(), any()))
                .thenThrow(new QueryTimeoutException("redis timeout"));

        assertDoesNotThrow(() -> service.checkMessage(7L, request));
    }

    @Test
    @DisplayName("Redis 连接失败：WARN + [RATE-LIMIT-DEGRADED]，带 scene 和 key，降级放行")
    void redisConnectionFailureLogsDegradedWithScene() {
        when(redisTemplate.execute(anyRedisScript(), anyList(), any()))
                .thenThrow(new RedisConnectionFailureException("redis down"));

        assertDoesNotThrow(() -> service.checkOrder(7L, request));

        assertEquals(1, logAppender.list.size(), "一次 Redis 故障应只产生一条降级日志");
        ILoggingEvent event = logAppender.list.get(0);
        assertEquals(Level.WARN, event.getLevel());
        String message = event.getFormattedMessage();
        assertTrue(message.contains("[RATE-LIMIT-DEGRADED]"), message);
        assertTrue(message.contains("scene=order"), message);
        assertTrue(message.contains("key=rate:order:u:7"), message);
        assertTrue(message.contains("Redis 不可用，降级放行"), message);
        assertTrue(message.contains("error=redis down"), message);
    }

    @Test
    @DisplayName("Lua 脚本返回 null：ERROR + [RATE-LIMIT-BROKEN]，带 scene/key/返回值，降级放行")
    void nullScriptResultLogsBrokenWithSceneAndKey() {
        when(redisTemplate.execute(anyRedisScript(), anyList(), any())).thenReturn(null);

        assertDoesNotThrow(() -> service.checkOrder(7L, request));

        assertEquals(1, logAppender.list.size(), "脚本返回 null 应只产生一条 BROKEN 日志");
        ILoggingEvent event = logAppender.list.get(0);
        assertEquals(Level.ERROR, event.getLevel());
        String message = event.getFormattedMessage();
        assertTrue(message.contains("[RATE-LIMIT-BROKEN]"), message);
        assertTrue(message.contains("scene=order"), message);
        assertTrue(message.contains("key=rate:order:u:7"), message);
        assertTrue(message.contains("返回值=null"), message);
        assertTrue(message.contains("Lua 脚本未返回计数，降级放行"), message);
    }

    @Test
    @DisplayName("登录双维度：只有 IP 维度降级时只记录 login:ip，用户名维度仍正常计数")
    void loginIpDegradedKeepsUsernameCounting() {
        when(request.getRemoteAddr()).thenReturn("10.0.0.9");
        AtomicLong usernameCounter = new AtomicLong();
        when(redisTemplate.execute(anyRedisScript(), anyList(), any())).thenAnswer(invocation -> {
            List<String> keys = invocation.getArgument(1);
            if (keys.get(0).startsWith("rate:login:ip:")) {
                throw new RedisConnectionFailureException("ip dimension down");
            }
            return usernameCounter.incrementAndGet();
        });

        for (int i = 0; i < 3; i++) {
            assertDoesNotThrow(() -> service.checkLogin("student01", request));
        }

        assertEquals(3L, usernameCounter.get(), "IP 维度降级不应影响用户名维度计数");
        verify(redisTemplate, times(3)).execute(anyRedisScript(), eq(List.of("rate:login:ip:10.0.0.9")), eq("60"));
        verify(redisTemplate, times(3)).execute(anyRedisScript(), eq(List.of("rate:login:user:student01")), eq("60"));

        assertEquals(3, logAppender.list.size(), "每次 IP 维度降级都应记录一条日志");
        for (ILoggingEvent event : logAppender.list) {
            assertEquals(Level.WARN, event.getLevel());
            String message = event.getFormattedMessage();
            assertTrue(message.contains("[RATE-LIMIT-DEGRADED]"), message);
            assertTrue(message.contains("scene=login:ip"), message);
            assertTrue(message.contains("key=rate:login:ip:10.0.0.9"), message);
            assertFalse(message.contains("scene=login:user"), "用户名维度没有降级，不应出现在 DEGRADED 日志里");
        }
    }

    @Test
    @DisplayName("登录用户名维度超限：429，key 按用户名绑定")
    void loginUsernameOverLimitRejects() {
        when(request.getRemoteAddr()).thenReturn("10.0.0.1");
        when(redisTemplate.execute(anyRedisScript(), anyList(), any())).thenAnswer(invocation -> {
            List<String> keys = invocation.getArgument(1);
            return keys.get(0).contains(":user:") ? 21L : 1L;
        });

        BizException ex = assertThrows(BizException.class,
                () -> service.checkLogin("student01", request));

        assertEquals(429, ex.getCode());
        verify(redisTemplate).execute(anyRedisScript(), eq(List.of("rate:login:user:student01")), eq("60"));
    }

    @Test
    @DisplayName("登录 IP 维度超限：429，key 按 IP 绑定")
    void loginIpOverLimitRejects() {
        when(request.getRemoteAddr()).thenReturn("10.0.0.2");
        when(redisTemplate.execute(anyRedisScript(), anyList(), any())).thenAnswer(invocation -> {
            List<String> keys = invocation.getArgument(1);
            return keys.get(0).contains(":ip:") ? 21L : 1L;
        });

        BizException ex = assertThrows(BizException.class,
                () -> service.checkLogin("student01", request));

        assertEquals(429, ex.getCode());
        verify(redisTemplate).execute(anyRedisScript(), eq(List.of("rate:login:ip:10.0.0.2")), eq("60"));
    }

    @Test
    @DisplayName("并发首次创建不漏计：30 个并发请求最终计数 30，第 21 次起 429")
    void concurrentFirstCreateDoesNotLoseCount() throws InterruptedException {
        AtomicLong counter = new AtomicLong();
        when(redisTemplate.execute(anyRedisScript(), anyList(), any()))
                .thenAnswer(invocation -> counter.incrementAndGet());

        int total = 30;
        ExecutorService pool = Executors.newFixedThreadPool(total);
        CountDownLatch ready = new CountDownLatch(total);
        CountDownLatch start = new CountDownLatch(1);
        CountDownLatch done = new CountDownLatch(total);
        AtomicInteger allowed = new AtomicInteger();
        AtomicInteger limited = new AtomicInteger();
        AtomicInteger unexpected = new AtomicInteger();

        for (int i = 0; i < total; i++) {
            pool.execute(() -> {
                ready.countDown();
                try {
                    start.await();
                    service.checkOrder(101L, request);
                    allowed.incrementAndGet();
                } catch (BizException ex) {
                    if (ex.getCode() == 429) {
                        limited.incrementAndGet();
                    } else {
                        unexpected.incrementAndGet();
                    }
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                } finally {
                    done.countDown();
                }
            });
        }

        assertTrue(ready.await(5, TimeUnit.SECONDS));
        start.countDown();
        assertTrue(done.await(10, TimeUnit.SECONDS));
        pool.shutdownNow();

        assertEquals(30L, counter.get(), "30 次并发请求都应被计数，首次创建竞态不能漏计");
        assertEquals(20, allowed.get(), "阈值 20 以内的请求应全部放行");
        assertEquals(10, limited.get(), "第 21 至 30 次应全部返回 429");
        assertEquals(0, unexpected.get(), "不应出现其他业务异常");
    }

    @Test
    @DisplayName("限流脚本返回 null：不抛业务异常，降级放行")
    void nullScriptResultFallsOpen() {
        when(redisTemplate.execute(anyRedisScript(), anyList(), any())).thenReturn(null);

        assertDoesNotThrow(() -> service.checkOrder(7L, request));
    }

    @Test
    @DisplayName("脚本只在首次计数时设 TTL，并携带窗口秒数作为 ARGV")
    void scriptSetsTtlOnlyOnFirstCount() {
        when(redisTemplate.execute(anyRedisScript(), anyList(), any())).thenReturn(1L);

        service.checkOrder(7L, request);

        ArgumentCaptor<RedisScript<Long>> scriptCaptor = ArgumentCaptor.forClass(RedisScript.class);
        verify(redisTemplate).execute(scriptCaptor.capture(), eq(List.of("rate:order:u:7")), eq("60"));

        String lua = scriptCaptor.getValue().getScriptAsString();
        assertTrue(lua.contains("redis.call('INCR', KEYS[1])"), "脚本必须用 INCR 原子自增");
        assertTrue(lua.contains("if current == 1 then"), "TTL 只能在首次计数时设置");
        assertTrue(lua.contains("redis.call('EXPIRE', KEYS[1], ARGV[1])"), "TTL 秒数由 ARGV 传入");
    }

    /** 统一匹配任意限流脚本，避免每个用例重复写泛型强转。 */
    @SuppressWarnings("unchecked")
    private static RedisScript<Long> anyRedisScript() {
        return any(RedisScript.class);
    }
}
