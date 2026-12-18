package com.tutor.platform.security;

import com.tutor.platform.entity.UserEntity;
import com.tutor.platform.mapper.UserMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.util.concurrent.TimeUnit;

/**
 * 登录用户状态缓存。
 *
 * <p>JWT 一旦签发，在有效期内天然无法撤销；如果不在每个请求上确认账号状态，
 * 管理员禁用、违规冻结或永久封禁之后，旧 token 仍然能继续访问，处罚等于没生效。
 * 这里用 60 秒 TTL 的 Redis 缓存 {@code user:status:{uid}}，把「每请求查一次库」
 * 降到「每分钟查一次库」；Redis 不可用时降级为直接查库，不影响鉴权正确性。
 *
 * <p><b>任何修改 user.status 的地方都必须调用 {@link #evict(Long)}</b>：
 * 管理员禁用/启用、违规冻结、到期自动解冻、永久封禁。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class UserStatusCache {

    /** 缓存键前缀，与 CacheEvictor 的「业务:子类:参数」命名规范一致 */
    public static final String KEY_PREFIX = "user:status:";

    /** 状态缓存 TTL：60 秒，兼顾即时性与数据库压力 */
    private static final long TTL_SECONDS = 60L;

    private static final int STATUS_ENABLED = 1;

    private final StringRedisTemplate redisTemplate;
    private final UserMapper userMapper;

    /**
     * 查询用户当前状态。
     *
     * @param uid 用户 ID
     * @return 1=正常；0=禁用/冻结；null=用户不存在
     */
    public Integer getStatus(Long uid) {
        if (uid == null) {
            return null;
        }
        String key = KEY_PREFIX + uid;
        try {
            String cached = redisTemplate.opsForValue().get(key);
            if (cached != null && !cached.isEmpty()) {
                try {
                    return Integer.valueOf(cached);
                } catch (NumberFormatException e) {
                    // 脏值：删掉后按未命中处理
                    log.warn("用户状态缓存值非法，已忽略: key={} value={}", key, cached);
                    redisTemplate.delete(key);
                }
            }
        } catch (Exception e) {
            log.debug("用户状态缓存读取失败，降级查库: {}", e.getMessage());
        }

        UserEntity user = userMapper.selectById(uid);
        if (user == null) {
            return null;
        }
        // 历史数据 status 为空按正常处理，避免老账号被误判为禁用
        int status = user.getStatus() == null ? STATUS_ENABLED : user.getStatus();
        try {
            redisTemplate.opsForValue().set(key, String.valueOf(status), TTL_SECONDS, TimeUnit.SECONDS);
        } catch (Exception e) {
            log.debug("用户状态缓存写入失败，已忽略: {}", e.getMessage());
        }
        return status;
    }

    /**
     * 状态变更后立即失效缓存，保证禁用/冻结/解冻即时生效。
     *
     * @param uid 用户 ID
     */
    public void evict(Long uid) {
        if (uid == null) {
            return;
        }
        try {
            redisTemplate.delete(KEY_PREFIX + uid);
        } catch (Exception e) {
            // 删除失败也不影响主流程：最坏情况是旧状态在 TTL 内继续生效
            log.warn("用户状态缓存失效失败（最多延迟 {} 秒生效）: {}", TTL_SECONDS, e.getMessage());
        }
    }
}