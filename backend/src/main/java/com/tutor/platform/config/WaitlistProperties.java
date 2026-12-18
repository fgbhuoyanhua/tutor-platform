package com.tutor.platform.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/** 候补队列配置（application.yml 的 app.waitlist.*） */
@Data
@Component
@ConfigurationProperties(prefix = "app.waitlist")
public class WaitlistProperties {

    /** 是否启用过期扫描 */
    private boolean enabled = true;

    /** 被通知后多久内必须下单（分钟） */
    private int expireMinutes = 30;

    /** 过期扫描间隔（毫秒） */
    private long scanIntervalMs = 60_000L;
}