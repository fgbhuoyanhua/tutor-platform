package com.tutor.platform.service;

import com.tutor.platform.vo.OrderVO;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 老师超时未确认：分级提醒 → 管理员介入 → 自动关闭。
 *
 * <p>扫描逻辑抽成 {@link #scanOnce(LocalDateTime)}，@Scheduled 只负责调用它，
 * 单测可直接传固定时间触发，不需要等真实时钟。
 */
public interface OrderTimeoutService {

    /**
     * 执行一次扫描（可手动触发）。按订单创建时间判断当前应处于哪个阶段：
     * T1 首次提醒老师、T2 二次提醒、T3 通知学生并进入待介入、T4 自动关闭。
     */
    ScanResult scanOnce(LocalDateTime now);

    /** 管理端「待介入订单」：status=0 且已超过 T3 */
    List<OrderVO> pendingIntervention(int limit);

    /** 管理员再催一次：提醒老师并累加提醒次数 */
    void remindByAdmin(Long orderId, Long adminId);

    /** 管理员代取消：填写理由，复用 0→4，cancel_reason=admin */
    void cancelByAdmin(Long orderId, String reason, Long adminId);

    /** 管理员记一次违规警告：tutor_violation(type=2 超时未确认) */
    void recordViolationByAdmin(Long orderId, Long adminId);

    /** 单次扫描统计（日志与测试断言用） */
    record ScanResult(int scanned, int remindedT1, int remindedT2, int remindedT3,
                      int canceled, int failed) {
        public static ScanResult empty() {
            return new ScanResult(0, 0, 0, 0, 0, 0);
        }
    }
}
