package com.tutor.platform.service;

import com.tutor.platform.vo.OrderVO;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 授课中（status=2）订单超时未确认兜底：T1 提醒学生 → T2 转管理员介入 → T3 系统自动确认完成。
 *
 * <p>与待确认订单（status=0）的 {@link OrderTimeoutService} 完全独立：
 * 不复用 remind_count、不触发候补释放、不记老师违规，仍走六状态机的 2→3 完成流转。
 */
public interface TeachingTimeoutService {

    /**
     * 执行一次授课超时扫描（可单测直接传固定时间）。
     * 按 COALESCE(start_time, create_time) 起算；T1/T2 靠 finish_remind_count 条件更新幂等，T3 靠 status=2 CAS 幂等。
     */
    ScanResult scanOnce(LocalDateTime now);

    /**
     * 管理端「授课超时待确认」列表：status=2 且 COALESCE(start_time, create_time) 已满 intervention-after，
     * 按起点升序（最早开始优先），limit 收敛到 1..500（<=0 用默认 200）。
     */
    List<OrderVO> teachingPending(int limit);

    /**
     * 管理员代确认完成（finish_source=admin）：
     * 校验存在 404、状态必须 2、开始时间已满 intervention-after，CAS 2→3 成功后加分一次、清缓存并通知双方。
     */
    void finishTeachingByAdmin(Long orderId, Long adminId);

    /** 单次扫描统计（日志与测试断言用） */
    record ScanResult(int scanned, int remindedT1, int escalatedT2, int autoFinished, int failed) {
        public static ScanResult empty() {
            return new ScanResult(0, 0, 0, 0, 0);
        }
    }
}
