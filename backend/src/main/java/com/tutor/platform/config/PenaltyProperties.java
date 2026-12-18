package com.tutor.platform.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * 违规阶梯处罚配置（application.yml 的 app.penalty.*）。
 *
 * <p>按自然月累计违规次数：达到 restrictCount 限制接单 restrictDays 天；
 * 达到 freezeCount 冻结账号 freezeDays 天；达到 banCount 永久封禁。
 */
@Data
@Component
@ConfigurationProperties(prefix = "app.penalty")
public class PenaltyProperties {

    /** 是否启用冻结到期自动解冻扫描 */
    private boolean enabled = true;

    /** 限制接单阈值（当月第 N 次违规） */
    private int restrictCount = 3;

    /** 冻结账号阈值 */
    private int freezeCount = 5;

    /** 封禁阈值 */
    private int banCount = 8;

    /** 限制接单天数 */
    private int restrictDays = 7;

    /** 冻结天数 */
    private int freezeDays = 7;

    /** 解冻扫描间隔（毫秒） */
    private long scanIntervalMs = 60_000L;
}