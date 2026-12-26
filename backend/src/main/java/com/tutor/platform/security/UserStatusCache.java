package com.tutor.platform.security;

import com.tutor.platform.entity.UserEntity;
import com.tutor.platform.mapper.UserMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.util.concurrent.TimeUnit;

/**
 * 登录用户状态与令牌版本缓存。
 *
 * <p>JWT 一旦签发，在有效期内天然无法撤销；每个请求必须确认账号当前仍然可用、
 * 且 token 中的版本号与用户当前 token_version 一致，否则管理员禁用、违规冻结、
 * 改密/密保找回/管理员重置密码之后，旧 token 仍能继续访问。
 * 这里用 60 秒 TTL 的 Redis 缓存 {@code user:status:{uid}}（值格式 {@code status:tokenVersion}），
 * 把「每请求查一次库」降到「每分钟查一次库」；Redis 不可用时降级为直接查库，不影响鉴权正确性。
 *
 * <p><b>任何修改 user.status 或 user.token_version 的地方都必须调用 {@link #evict(Long)}</b>：
 * 管理员禁用/启用、违规冻结、到期自动解冻、永久封禁，以及改密/找回/管理员重置密码。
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

    /** 账号状态 + 令牌版本快照（status 1=正常，0=禁用/冻结；tokenVersion 默认 0） */
    public record AuthSnapshot(int status, int tokenVersion) {
    }

    /**
     * 查询用户当前状态与令牌版本。
     *
     * @param uid 用户 ID
     * @return 快照；null 表示用户不存在
     */
    public AuthSnapshot getSnapshot(Long uid) {
        if (uid == null) {
            return null;
        }
        String key = KEY_PREFIX + uid;
        try {
            String cached = redisTemplate.opsForValue().get(key);
            if (cached != null && !cached.isEmpty()) {
                int sep = cached.indexOf(':');
                if (sep > 0) {
                    try {
                        int cachedStatus = Integer.parseInt(cached.substring(0, sep));
                        int cachedVersion = Integer.parseInt(cached.substring(sep + 1));
                        return new AuthSnapshot(cachedStatus, cachedVersion);
                    } catch (NumberFormatException e) {
                        log.warn("用户状态缓存值非法，已忽略: key={} value={}", key, cached);
                        redisTemplate.delete(key);
                    }
                } else {
                    // 兼容旧版只缓存纯 status 的值：删掉后回源数据库，避免漏掉最新 token_version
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
        // 历史数据 status/token_version 为空按正常/版本 0 处理，避免老账号被误判
        int status = user.getStatus() == null ? STATUS_ENABLED : user.getStatus();
        int version = user.getTokenVersion() == null ? 0 : user.getTokenVersion();
        try {
            redisTemplate.opsForValue().set(key, status + ":" + version, TTL_SECONDS, TimeUnit.SECONDS);
        } catch (Exception e) {
            log.debug("用户状态缓存写入失败，已忽略: {}", e.getMessage());
        }
        return new AuthSnapshot(status, version);
    }

    /**
     * 查询用户当前状态（兼容保留）。
     *
     * @param uid 用户 ID
     * @return 1=正常；0=禁用/冻结；null=用户不存在
     */
    public Integer getStatus(Long uid) {
        AuthSnapshot snapshot = getSnapshot(uid);
        return snapshot == null ? null : snapshot.status();
    }

    /**
     * 状态或令牌版本变更后立即失效缓存，保证禁用/冻结/改密即时生效。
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
            // 删除失败也不影响主流程：Redis 不可用时下一请求会降级直查数据库
            log.warn("用户状态缓存失效失败: {}", e.getMessage());
        }
    }
}