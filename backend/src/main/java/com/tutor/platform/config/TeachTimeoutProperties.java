package com.tutor.platform.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.time.Duration;

/**
 * 授课中订单超时未确认的兜底阈值（application.yml 的 order.teach-timeout.*）。
 *
 * <p>与老师接单前超时（order.timeout T1-T4）完全独立：
 * T1 提醒学生 → T2 通知学生已转管理员介入 → T3 系统自动确认完成（2→3）。
 * 时间都从 appointment.start_time 起算（历史缺失时回退 create_time）。
 * 测试时可用命令行参数把阈值改成秒级，如 --order.teach-timeout.remind-after=15s。
 */
@Data
@Component
@ConfigurationProperties(prefix = "order.teach-timeout")
public class TeachTimeoutProperties {

    /** 是否启用授课超时定时扫描（测试/临时排查可关） */
    private boolean enabled = true;

    /** 扫描间隔（毫秒），默认 5 分钟 */
    private long scanIntervalMs = 300_000L;

    /** 单次扫描最多处理的授课中订单数 */
    private int batchSize = 200;

    /** T1：开始授课满此时长仍未确认 → 提醒学生确认完成 */
    private Duration remindAfter = Duration.ofDays(3);

    /** T2：开始授课满此时长仍未确认 → 通知学生已转管理员跟进，并进入管理端列表 */
    private Duration interventionAfter = Duration.ofDays(7);

    /** T3：开始授课满此时长仍未确认 → 系统自动确认完成（2→3） */
    private Duration autoFinishAfter = Duration.ofDays(14);
}
