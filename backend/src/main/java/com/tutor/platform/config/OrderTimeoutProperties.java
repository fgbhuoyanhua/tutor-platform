package com.tutor.platform.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.time.Duration;

/**
 * 老师超时未确认的分级阈值（application.yml 的 order.timeout.*）。
 *
 * <p>T1 首次提醒 / T2 二次提醒 / T3 管理员待介入 + 通知学生 / T4 自动关闭。
 * 测试时可用命令行参数把四个阈值改成秒级，无需真等 24 小时：
 * {@code --order.timeout.t1=10s --order.timeout.t2=20s ...}
 */
@Data
@Component
@ConfigurationProperties(prefix = "order.timeout")
public class OrderTimeoutProperties {

    /** 是否启用定时扫描（测试/临时排查可关） */
    private boolean enabled = true;

    /** 扫描间隔（毫秒），默认 5 分钟；测试改成 2000 快速跑链路 */
    private long scanIntervalMs = 300_000L;

    /** 单次扫描最多处理多少条待确认订单 */
    private int batchSize = 200;

    /** T1：首次提醒老师 */
    private Duration t1 = Duration.ofMinutes(30);

    /** T2：二次提醒老师 */
    private Duration t2 = Duration.ofHours(2);

    /** T3：进入管理员待介入队列 + 提醒学生 */
    private Duration t3 = Duration.ofHours(6);

    /** T4：系统自动关闭（复用 0→4，cancel_reason=timeout） */
    private Duration t4 = Duration.ofHours(24);
}
