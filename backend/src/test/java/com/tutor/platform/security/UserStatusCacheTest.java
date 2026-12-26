package com.tutor.platform.security;

import com.tutor.platform.entity.UserEntity;
import com.tutor.platform.mapper.UserMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * 用户状态+令牌版本缓存单元测试：新格式命中、缓存缺失回源、旧格式兼容、Redis 降级与主动失效。
 */
class UserStatusCacheTest {

    private static final Long UID = 4L;
    private static final String KEY = "user:status:4";

    private StringRedisTemplate redisTemplate;
    private ValueOperations<String, String> ops;
    private UserMapper userMapper;
    private UserStatusCache cache;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        redisTemplate = mock(StringRedisTemplate.class);
        ops = mock(ValueOperations.class);
        userMapper = mock(UserMapper.class);
        when(redisTemplate.opsForValue()).thenReturn(ops);
        cache = new UserStatusCache(redisTemplate, userMapper);
    }

    private UserEntity user(Integer status, Integer tokenVersion) {
        UserEntity u = new UserEntity();
        u.setId(UID);
        u.setStatus(status);
        u.setTokenVersion(tokenVersion);
        return u;
    }

    @Test
    @DisplayName("缓存命中 status:version：直接返回，不查数据库")
    void cacheHitParsesStatusAndVersion() {
        when(ops.get(KEY)).thenReturn("1:3");

        UserStatusCache.AuthSnapshot snapshot = cache.getSnapshot(UID);

        assertEquals(1, snapshot.status());
        assertEquals(3, snapshot.tokenVersion());
        verifyNoInteractions(userMapper);
    }

    @Test
    @DisplayName("缓存缺失：查库返回状态与版本，并写入 60 秒新格式缓存")
    void cacheMissLoadsAndCachesSnapshot() {
        when(ops.get(KEY)).thenReturn(null);
        when(userMapper.selectById(UID)).thenReturn(user(1, 2));

        UserStatusCache.AuthSnapshot snapshot = cache.getSnapshot(UID);

        assertEquals(1, snapshot.status());
        assertEquals(2, snapshot.tokenVersion());
        verify(ops).set(KEY, "1:2", 60L, TimeUnit.SECONDS);
    }

    @Test
    @DisplayName("旧版纯 status 缓存：删除旧值并回源数据库读取 token_version")
    void legacyPlainStatusCacheFallsBackToDb() {
        when(ops.get(KEY)).thenReturn("1");
        when(userMapper.selectById(UID)).thenReturn(user(1, 4));

        UserStatusCache.AuthSnapshot snapshot = cache.getSnapshot(UID);

        assertEquals(1, snapshot.status());
        assertEquals(4, snapshot.tokenVersion());
        verify(redisTemplate).delete(KEY);
        verify(userMapper).selectById(UID);
    }

    @Test
    @DisplayName("缓存值格式非法：忽略、删 key 并回源数据库")
    void malformedCacheFallsBackToDb() {
        when(ops.get(KEY)).thenReturn("bad:format");
        when(userMapper.selectById(UID)).thenReturn(user(0, 1));

        UserStatusCache.AuthSnapshot snapshot = cache.getSnapshot(UID);

        assertEquals(0, snapshot.status());
        assertEquals(1, snapshot.tokenVersion());
        verify(redisTemplate).delete(KEY);
    }

    @Test
    @DisplayName("Redis 读写异常：降级直查数据库，不影响鉴权结果")
    void redisFailureDegradesToDatabase() {
        when(ops.get(KEY)).thenThrow(new RuntimeException("redis down"));
        when(userMapper.selectById(UID)).thenReturn(user(1, 5));
        doThrow(new RuntimeException("redis down")).when(ops).set(anyString(), anyString(), anyLong(), any(TimeUnit.class));

        UserStatusCache.AuthSnapshot snapshot = cache.getSnapshot(UID);

        assertEquals(1, snapshot.status());
        assertEquals(5, snapshot.tokenVersion());
    }

    @Test
    @DisplayName("用户不存在 / 空 uid：返回 null，空 uid 不访问 Redis 与数据库")
    void missingUserAndNullUid() {
        assertNull(cache.getSnapshot(null));
        verifyNoInteractions(redisTemplate, userMapper);

        when(ops.get(KEY)).thenReturn(null);
        when(userMapper.selectById(UID)).thenReturn(null);
        assertNull(cache.getSnapshot(UID));
        assertNull(cache.getStatus(UID));
    }

    @Test
    @DisplayName("状态为空按正常处理、版本为空按 0 处理（兼容旧数据）")
    void nullFieldsUseSafeDefaults() {
        when(ops.get(KEY)).thenReturn(null);
        when(userMapper.selectById(UID)).thenReturn(user(null, null));

        UserStatusCache.AuthSnapshot snapshot = cache.getSnapshot(UID);

        assertEquals(1, snapshot.status());
        assertEquals(0, snapshot.tokenVersion());
    }

    @Test
    @DisplayName("evict 立即删除缓存；Redis 异常向上吞掉不阻断改密主流程")
    void evictDeletesKeyAndToleratesRedisFailure() {
        cache.evict(UID);
        verify(redisTemplate).delete(KEY);

        cache.evict(null);
        verify(redisTemplate, never()).delete("user:status:null");

        doThrow(new RuntimeException("redis down")).when(redisTemplate).delete(KEY);
        cache.evict(UID);
    }
}