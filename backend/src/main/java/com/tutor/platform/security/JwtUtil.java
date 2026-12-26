package com.tutor.platform.security;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.util.Date;

/**
 * JWT 工具：签发与解析令牌，载荷携带用户ID、角色与令牌版本（ver）
 */
@Component
public class JwtUtil {

    /** 令牌版本声明名；旧 token 无此声明时按版本 0 处理，兼容升级 */
    public static final String CLAIM_TOKEN_VERSION = "ver";

    @Value("${jwt.secret}")
    private String secret;

    @Value("${jwt.expire-hours}")
    private long expireHours;

    private SecretKey key() {
        return Keys.hmacShaKeyFor(secret.getBytes(StandardCharsets.UTF_8));
    }

    public String createToken(Long uid, Integer role, int tokenVersion) {
        Date now = new Date();
        Date exp = new Date(now.getTime() + expireHours * 3600_000L);
        return Jwts.builder()
                .claim("uid", uid)
                .claim("role", role)
                .claim(CLAIM_TOKEN_VERSION, tokenVersion)
                .setIssuedAt(now)
                .setExpiration(exp)
                .signWith(key())
                .compact();
    }

    /**
     * 从已校验的 Claims 中读取令牌版本；旧 token 没有 ver 声明时按 0 处理。
     */
    public int getTokenVersion(Claims claims) {
        if (claims == null) {
            return 0;
        }
        Object raw = claims.get(CLAIM_TOKEN_VERSION);
        if (raw instanceof Number) {
            return ((Number) raw).intValue();
        }
        if (raw == null) {
            return 0;
        }
        try {
            return Integer.parseInt(raw.toString());
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    /**
     * 解析令牌，校验签名与过期时间；非法时抛异常
     */
    public Claims parseToken(String token) {
        return Jwts.parserBuilder()
                .setSigningKey(key())
                .build()
                .parseClaimsJws(token)
                .getBody();
    }
}
