package com.tutor.platform.controller;

import com.tutor.platform.common.BizException;
import com.tutor.platform.common.FailLimiter;
import com.tutor.platform.common.RateLimitService;
import com.tutor.platform.config.RateLimitProperties;
import com.tutor.platform.dto.LoginDTO;
import com.tutor.platform.mapper.SubjectMapper;
import com.tutor.platform.mapper.TutorMapper;
import com.tutor.platform.mapper.UserMapper;
import com.tutor.platform.security.JwtUtil;
import com.tutor.platform.security.UserStatusCache;
import com.tutor.platform.service.impl.AuthServiceImpl;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 登录接口的两层保护顺序回归：
 * 新 RateLimitService 的 20 次阈值不能盖住 FailLimiter 的 5 次失败锁定。
 *
 * <p>第 5 次失败应返回账号已锁定（FailLimiter 的语义），第 6-20 次仍是锁定提示，
 * 第 21 次才由 RateLimitService 返回“请求过于频繁”。两者都可能映射为 429，
 * 因此这里必须同时断言 message，不能只看状态码。
 */
class AuthLoginRateLimitOrderTest {

    private AuthController controller;
    private Map<String, Long> counters;

    @BeforeEach
    void setUp() {
        StringRedisTemplate redisTemplate = mock(StringRedisTemplate.class);
        @SuppressWarnings("unchecked")
        ValueOperations<String, String> ops = mock(ValueOperations.class);
        UserMapper userMapper = mock(UserMapper.class);

        counters = new HashMap<>();
        when(redisTemplate.opsForValue()).thenReturn(ops);
        // 限流走 Lua 脚本：这里按脚本语义模拟 INCR，返回自增后的计数
        when(redisTemplate.execute(any(RedisScript.class), anyList(), any())).thenAnswer(invocation -> {
            List<?> keys = invocation.getArgument(1, List.class);
            String key = String.valueOf(keys.get(0));
            return counters.merge(key, 1L, Long::sum);
        });
        when(ops.increment(anyString())).thenAnswer(invocation ->
                counters.merge(invocation.getArgument(0, String.class), 1L, Long::sum));
        when(ops.get(anyString())).thenAnswer(invocation -> {
            Long value = counters.get(invocation.getArgument(0, String.class));
            return value == null ? null : String.valueOf(value);
        });
        when(redisTemplate.expire(anyString(), anyLong(), any(TimeUnit.class))).thenReturn(true);
        when(redisTemplate.delete(anyString())).thenReturn(true);
        when(userMapper.selectOne(any())).thenReturn(null);

        FailLimiter failLimiter = new FailLimiter(redisTemplate);
        AuthServiceImpl authService = new AuthServiceImpl(userMapper, mock(TutorMapper.class), mock(SubjectMapper.class), redisTemplate, mock(JwtUtil.class), failLimiter, mock(UserStatusCache.class));
        ReflectionTestUtils.setField(authService, "maxFail", 5);
        ReflectionTestUtils.setField(authService, "lockMinutes", 15L);

        RateLimitProperties properties = new RateLimitProperties();
        RateLimitService rateLimitService = new RateLimitService(redisTemplate, properties);
        controller = new AuthController(authService, rateLimitService);
    }

    @Test
    @DisplayName("登录第 5 次锁定、6-20 次仍锁定、第 21 次才限流，message 必须区分")
    void failLockKeepsPriorityOverRateLimit() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setRemoteAddr("10.0.0.9");
        LoginDTO dto = new LoginDTO();
        dto.setUsername("student01");
        dto.setPassword("wrong-password");

        for (int i = 1; i <= 4; i++) {
            assertThrows(BizException.class, () -> controller.login(dto, request));
        }

        BizException fifth = assertThrows(BizException.class, () -> controller.login(dto, request));
        assertTrue(fifth.getMessage().contains("账号已锁定"), "第 5 次应进入 FailLimiter 锁定提示");
        assertFalse(fifth.getMessage().contains("请求过于频繁"), "第 5 次不应变成限流提示");

        for (int i = 6; i <= 20; i++) {
            BizException locked = assertThrows(BizException.class, () -> controller.login(dto, request));
            assertEquals(429, locked.getCode());
            assertTrue(locked.getMessage().contains("登录失败次数过多"), "第 " + i + " 次仍是 FailLimiter 锁定");
            assertFalse(locked.getMessage().contains("请求过于频繁"), "第 " + i + " 次不应变成限流提示");
        }

        BizException twentyFirst = assertThrows(BizException.class, () -> controller.login(dto, request));
        assertEquals(429, twentyFirst.getCode());
        assertEquals("请求过于频繁，请稍后再试", twentyFirst.getMessage());
        assertNotEquals(fifth.getMessage(), twentyFirst.getMessage(),
                "第 5 次锁定和第 21 次限流必须是两种不同响应");
        assertEquals(21L, counters.get("rate:login:ip:10.0.0.9"));
        assertEquals(20L, counters.get("rate:login:user:student01"));
    }
}
