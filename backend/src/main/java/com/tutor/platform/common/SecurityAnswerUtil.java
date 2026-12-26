package com.tutor.platform.common;

import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

import java.util.Locale;

/**
 * 密保答案工具：统一规范化（去首尾空格 + 忽略英文大小写）后用 BCrypt 哈希存储与校验。
 * 密保答案永不明文落库，也不在接口中返回。
 */
public final class SecurityAnswerUtil {

    private static final BCryptPasswordEncoder ENCODER = new BCryptPasswordEncoder();

    private SecurityAnswerUtil() {
    }

    public static String normalize(String raw) {
        return raw == null ? "" : raw.trim().toLowerCase(Locale.ROOT);
    }

    public static String encode(String raw) {
        return ENCODER.encode(normalize(raw));
    }

    public static boolean matches(String raw, String encoded) {
        if (encoded == null || encoded.isBlank()) {
            return false;
        }
        return ENCODER.matches(normalize(raw), encoded);
    }
}