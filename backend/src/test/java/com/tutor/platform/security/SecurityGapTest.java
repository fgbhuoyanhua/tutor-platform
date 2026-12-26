package com.tutor.platform.security;

import com.tutor.platform.entity.UserEntity;
import com.tutor.platform.mapper.UserMapper;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class SecurityGapTest {

    @Test
    @DisplayName("RoleInterceptor：非 HandlerMethod（静态资源等）直接放行")
    void roleInterceptorPassesNonHandlerMethod() {
        assertTrue(new RoleInterceptor().preHandle(null, null, "not-a-handler"));
    }

    @Test
    @DisplayName("JwtUtil：字符串版本号可解析，非法字符串按版本 0，null/数字版本保持兼容")
    void jwtUtilStringVersionBranches() {
        JwtUtil jwtUtil = new JwtUtil();
        Claims stringClaims = Jwts.claims();
        stringClaims.put(JwtUtil.CLAIM_TOKEN_VERSION, "7");
        assertEquals(7, jwtUtil.getTokenVersion(stringClaims));

        Claims invalidClaims = Jwts.claims();
        invalidClaims.put(JwtUtil.CLAIM_TOKEN_VERSION, "not-a-number");
        assertEquals(0, jwtUtil.getTokenVersion(invalidClaims));

        Claims negative = Jwts.claims();
        negative.put(JwtUtil.CLAIM_TOKEN_VERSION, -1);
        assertEquals(-1, jwtUtil.getTokenVersion(negative));

        assertEquals(0, jwtUtil.getTokenVersion(null));
        assertEquals(0, jwtUtil.getTokenVersion(Jwts.claims()));
    }

    @Test
    @DisplayName("UserStatusCache：空缓存串回源并写新缓存；getStatus 命中缓存返回状态")
    @SuppressWarnings("unchecked")
    void userStatusCacheEmptyStringAndGetStatusHit() {
        StringRedisTemplate redisTemplate = mock(StringRedisTemplate.class);
        ValueOperations<String, String> ops = mock(ValueOperations.class);
        UserMapper userMapper = mock(UserMapper.class);
        when(redisTemplate.opsForValue()).thenReturn(ops);
        UserStatusCache cache = new UserStatusCache(redisTemplate, userMapper);

        when(ops.get("user:status:4")).thenReturn("", "1:5");
        UserEntity user = new UserEntity();
        user.setId(4L);
        user.setStatus(1);
        user.setTokenVersion(3);
        when(userMapper.selectById(4L)).thenReturn(user);

        UserStatusCache.AuthSnapshot snapshot = cache.getSnapshot(4L);
        assertEquals(1, snapshot.status());
        assertEquals(3, snapshot.tokenVersion());
        verify(redisTemplate, never()).delete(anyString());
        verify(ops).set(eq("user:status:4"), eq("1:3"), eq(60L), eq(TimeUnit.SECONDS));

        assertEquals(1, cache.getStatus(4L));
        verify(userMapper).selectById(4L);
        org.mockito.Mockito.clearInvocations(userMapper);
        assertNull(cache.getStatus(null));
        verifyNoInteractions(userMapper);
    }
}