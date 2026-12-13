package com.tutor.platform.common;

import com.tutor.platform.config.RateLimitProperties;
import jakarta.servlet.http.HttpServletRequest;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.stereotype.Component;

import java.util.concurrent.TimeUnit;

/**
 * 写接口 Redis 计数器限流。
 *
 * <p>限流是保护而不是单点：Redis 不可用时直接放行，不做本地计数，
 * 避免 Redis 故障时把写接口整体拦死。计数 key 在创建时写入 TTL，
 * 不随每次请求续期，避免 Redis 中堆积永久 key。
 */
@Slf4j
@Component
public class RateLimitService {

    private static final String DEGRADED_PREFIX = "[RATE-LIMIT-DEGRADED]";
    private static final String TOO_FREQUENT_MESSAGE = "请求过于频繁，请稍后再试";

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
     * 固定窗口计数：首次请求 SET NX EX 建 key，后续 INCR；
     * 计数大于阈值时抛 429。Redis 异常只记录独立前缀日志并放行。
     */
    private void check(String scene, String subject, RateLimitProperties.Rule rule) {
        if (rule == null || rule.getLimit() <= 0 || rule.getWindow() <= 0) {
            return;
        }
        String key = "rate:" + scene + ":" + subject;
        Long count;
        try {
            ValueOperations<String, String> ops = redisTemplate.opsForValue();
            ops.setIfAbsent(key, "0", rule.getWindow(), TimeUnit.SECONDS);
            count = ops.increment(key);
        } catch (Exception e) {
            // Redis 连接失败、超时等一律降级放行；独立前缀便于和缓存降级日志区分。
            log.warn("{} Redis 不可用，降级放行 key={} error={}", DEGRADED_PREFIX, key, e.getMessage());
            return;
        }
        if (count != null && count > rule.getLimit()) {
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
