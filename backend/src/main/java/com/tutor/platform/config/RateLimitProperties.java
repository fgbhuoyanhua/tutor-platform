package com.tutor.platform.config;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * 写接口限流配置：阈值和窗口全部走 application.yml，不在代码里硬编码。
 * window 单位为秒。
 */
@Data
@Component
@ConfigurationProperties(prefix = "app.rate-limit")
public class RateLimitProperties {

    private Rule order = new Rule(20, 60);
    private Rule message = new Rule(30, 60);
    private Login login = new Login();

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class Rule {
        private int limit;
        private long window;
    }

    @Data
    public static class Login {
        private int ipLimit = 20;
        private int usernameLimit = 20;
        private long window = 60;
    }
}
