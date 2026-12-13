package com.tutor.platform.common;

import com.tutor.platform.config.RateLimitProperties;
import jakarta.servlet.http.HttpServletRequest;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Component;

import java.util.Collections;

/**
 * 写接口 Redis 计数器限流。
 *
 * <p>限流是保护而不是单点：Redis 不可用时直接放行，不做本地计数，
 * 避免 Redis 故障时把写接口整体拦死。计数与首次 TTL 由一段 Lua 脚本在 Redis 内原子完成，
 * 并发首次创建同一 key 时不会出现「INCR 读到空值」而漏计；TTL 只在计数为 1 时设置，
 * 不随每次请求续期，避免 Redis 中堆积永久 key。
 */
@Slf4j
@Component
public class RateLimitService {

    private static final String DEGRADED_PREFIX = "[RATE-LIMIT-DEGRADED]";
    private static final String BROKEN_PREFIX = "[RATE-LIMIT-BROKEN]";
    private static final String TOO_FREQUENT_MESSAGE = "请求过于频繁，请稍后再试";

    /**
     * INCR 与首次 EXPIRE 原子执行：计数为 1 时才设 TTL，后续请求只自增不续期，
     * 固定窗口不会被无限延长。
     */
    private static final RedisScript<Long> COUNT_WITH_TTL_SCRIPT = new DefaultRedisScript<>(
            "local current = redis.call('INCR', KEYS[1])\n"
                    + "if current == 1 then\n"
                    + "    redis.call('EXPIRE', KEYS[1], ARGV[1])\n"
                    + "end\n"
                    + "return current",
            Long.class);

    private final StringRedisTemplate redisTemplate;
    private final RateLimitProperties properties;

    public RateLimitService(StringRedisTemplate redisTemplate, RateLimitProperties properties) {
        this.redisTemplate = redisTemplate;
        this.properties = properties;
    }

    /** 下单入口：已登录按 userId，未登录按 IP。 */
    public void checkOrder(Long userId, HttpServletRequest request) {
        check("order", subject(userId, request), properties.getOrder());
    }

    /** 发消息入口：已登录按 userId，未登录按 IP。 */
    public void checkMessage(Long userId, HttpServletRequest request) {
        check("message", subject(userId, request), properties.getMessage());
    }

    /** 登录入口：IP + 用户名双维度，任一维度超限即拒绝。 */
    public void checkLogin(String username, HttpServletRequest request) {
        RateLimitProperties.Login login = properties.getLogin();
        if (login == null) {
            return;
        }
        check("login:ip", clientIp(request), new RateLimitProperties.Rule(
                login.getIpLimit(), login.getWindow()));
        String user = username == null ? "unknown" : username.trim();
        check("login:user", user, new RateLimitProperties.Rule(
                login.getUsernameLimit(), login.getWindow()));
    }

    /**
     * 固定窗口计数：单条 Lua 脚本完成 INCR + 首次 EXPIRE，计数大于阈值时抛 429。
     * Redis 基础设施异常按 DEGRADED 记录并放行；脚本返回 null 按 BROKEN 记录并放行。
     */
    private void check(String scene, String subject, RateLimitProperties.Rule rule) {
        if (rule == null || rule.getLimit() <= 0 || rule.getWindow() <= 0) {
            return;
        }
        String key = "rate:" + scene + ":" + subject;
        Long count;
        try {
            // INCR 与 EXPIRE 在 Redis 内原子执行：并发首次创建同一 key 不会出现 INCR 返回空值。
            count = redisTemplate.execute(COUNT_WITH_TTL_SCRIPT, Collections.singletonList(key),
                    String.valueOf(rule.getWindow()));
        } catch (Exception e) {
            // Redis 连接失败、超时等基础设施故障一律降级放行；场景与 key 一起打印，便于定位是哪个维度。
            log.warn("{} scene={} key={} Redis 不可用，降级放行 error={}",
                    DEGRADED_PREFIX, scene, key, e.getMessage());
            return;
        }
        if (count == null) {
            // 脚本未返回计数说明脚本或序列化可能有问题，限流实际未生效，必须用 error 暴露出来。
            log.error("{} scene={} key={} 返回值={} Lua 脚本未返回计数，降级放行",
                    BROKEN_PREFIX, scene, key, count);
            return;
        }
        if (count > rule.getLimit()) {
            throw new BizException(429, TOO_FREQUENT_MESSAGE);
        }
    }

    private String subject(Long userId, HttpServletRequest request) {
        return userId == null ? "ip:" + clientIp(request) : "u:" + userId;
    }

    private String clientIp(HttpServletRequest request) {
        if (request == null) {
            return "unknown";
        }
        String remoteAddr = request.getRemoteAddr();
        return remoteAddr == null || remoteAddr.isBlank() ? "unknown" : remoteAddr;
    }
}
