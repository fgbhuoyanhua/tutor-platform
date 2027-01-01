package com.tutor.platform.realtime;

import com.tutor.platform.common.BizException;
import com.tutor.platform.config.RealtimeProperties;
import com.tutor.platform.security.UserStatusCache;
import com.tutor.platform.vo.RealtimeTicketVO;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Service;

import java.security.SecureRandom;
import java.util.Base64;
import java.util.Collections;
import java.util.concurrent.TimeUnit;

/**
 * WebSocket 一次性连接票据服务。
 *
 * <p>票据为 256 bit 随机串（SecureRandom），只存 Redis，TTL 默认 60 秒，绑定签发时的 uid 与 tokenVersion，
 * 通过 Lua 脚本原子 GET+DEL 消费，保证同一票据只能成功握手一次。Redis 不可用时票据签发失败（503）、消费按无效票据拒绝（fail closed），
 * 绝不降级成免鉴权连接。任何日志都不打印完整票据。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class RealtimeTicketService {

    public static final String KEY_PREFIX = "realtime:ticket:";

    /** 32 字节 = 256 bit 随机熵 */
    private static final int TICKET_BYTES = 32;
    private static final int TICKET_MAX_LENGTH = 128;
    private static final SecureRandom RANDOM = new SecureRandom();

    /**
     * 原子消费票据：GET + DEL 在 Redis 内一次性完成，兼容不支持 GETDEL 的旧版 Redis（本机 3.0.x）。
     */
    private static final RedisScript<String> CONSUME_SCRIPT = new DefaultRedisScript<>(
            "local value = redis.call('GET', KEYS[1])\n"
                    + "if value then\n"
                    + "    redis.call('DEL', KEYS[1])\n"
                    + "end\n"
                    + "return value",
            String.class);

    private final StringRedisTemplate redisTemplate;
    private final RealtimeProperties properties;
    private final UserStatusCache userStatusCache;

    /** 票据载荷：绑定的用户与签发时的令牌版本 */
    public record TicketPayload(Long uid, int tokenVersion) {
    }

    /**
     * 为当前登录用户签发一次性票据。
     *
     * @param uid 当前登录用户 ID
     * @return 票据与有效期（秒）
     */
    public RealtimeTicketVO issue(Long uid) {
        if (!properties.isEnabled()) {
            throw new BizException(503, "实时消息通道未启用");
        }
        if (uid == null) {
            throw new BizException(401, "未登录或登录已过期");
        }
        UserStatusCache.AuthSnapshot snapshot = userStatusCache.getSnapshot(uid);
        if (snapshot == null) {
            throw new BizException(401, "账号不存在或登录状态无效，请重新登录");
        }
        if (snapshot.status() != 1) {
            throw new BizException(403, "账号已被禁用或冻结，请联系管理员");
        }
        byte[] bytes = new byte[TICKET_BYTES];
        RANDOM.nextBytes(bytes);
        String ticket = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        long ttl = Math.max(1L, properties.getTicketTtlSeconds());
        try {
            redisTemplate.opsForValue().set(KEY_PREFIX + ticket,
                    uid + ":" + snapshot.tokenVersion(), ttl, TimeUnit.SECONDS);
        } catch (Exception e) {
            // 只记录异常信息，不打印票据
            log.warn("实时连接票据写入 Redis 失败: {}", e.getMessage());
            throw new BizException(503, "实时消息通道暂不可用，请稍后重试");
        }
        return new RealtimeTicketVO(ticket, ttl);
    }

    /**
     * 原子消费票据（GETDEL），无论成功与否票据都立即失效。
     *
     * @param ticket 握手 query 中的票据
     * @return 票据载荷；null 表示无效/已用过/过期/Redis 异常（fail closed）
     */
    public TicketPayload consume(String ticket) {
        if (!properties.isEnabled() || ticket == null || ticket.isBlank() || ticket.length() > TICKET_MAX_LENGTH) {
            return null;
        }
        String value;
        try {
            value = redisTemplate.execute(CONSUME_SCRIPT, Collections.singletonList(KEY_PREFIX + ticket));
        } catch (Exception e) {
            // Redis 异常时按无效票据拒绝，不能降级放行
            log.warn("实时连接票据消费失败（Redis 异常，按无效票据拒绝）: {}", e.getMessage());
            return null;
        }
        if (value == null) {
            return null;
        }
        int sep = value.indexOf(':');
        if (sep <= 0) {
            return null;
        }
        try {
            Long uid = Long.valueOf(value.substring(0, sep));
            int version = Integer.parseInt(value.substring(sep + 1));
            return new TicketPayload(uid, version);
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
