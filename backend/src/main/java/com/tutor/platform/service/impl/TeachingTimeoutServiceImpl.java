package com.tutor.platform.service.impl;

import com.tutor.platform.common.BizException;
import com.tutor.platform.common.CacheEvictor;
import com.tutor.platform.config.TeachTimeoutProperties;
import com.tutor.platform.domain.OrderDomain;
import com.tutor.platform.entity.AppointmentEntity;
import com.tutor.platform.entity.SubjectEntity;
import com.tutor.platform.entity.UserEntity;
import com.tutor.platform.mapper.AppointmentMapper;
import com.tutor.platform.mapper.SubjectMapper;
import com.tutor.platform.mapper.UserMapper;
import com.tutor.platform.service.GovernanceService;
import com.tutor.platform.service.MessageService;
import com.tutor.platform.service.TeachingTimeoutService;
import com.tutor.platform.vo.OrderVO;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * 授课中超时兜底实现。
 *
 * <p>幂等设计：
 * <ul>
 *   <li>T1/T2：{@code finish_remind_count} 条件更新（{@code WHERE status=2 AND finish_remind_count < stage}）返回 1 才发消息，
 *       多实例/重复扫描同一阶段只会成功一次；绝不用待确认的 remind_count。</li>
 *   <li>T3：{@code status=2→3} 条件 CAS 返回 1 才视为本次完成，随后加分一次、清看板缓存、通知双方；
 *       CAS 返回 0（学生/管理员已先完成）直接跳过，不加分不发消息。</li>
 *   <li>消息发送与缓存清理失败只记日志，不回滚已落库的完成状态与信用分。</li>
 * </ul>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class TeachingTimeoutServiceImpl implements TeachingTimeoutService {

    private final AppointmentMapper appointmentMapper;
    private final UserMapper userMapper;
    private final SubjectMapper subjectMapper;
    private final MessageService messageService;
    private final GovernanceService governanceService;
    private final CacheEvictor cacheEvictor;
    private final TeachTimeoutProperties props;

    /** 定时入口：enabled=false 直接返回；任何异常不外抛，防止调度线程终止。 */
    @Scheduled(fixedDelayString = "${order.teach-timeout.scan-interval-ms:300000}")
    public void scheduledScan() {
        if (!props.isEnabled()) {
            return;
        }
        try {
            scanOnce(LocalDateTime.now());
        } catch (Exception e) {
            log.error("[授课超时] 定时扫描异常（已吞掉避免调度终止）: {}", e.getMessage(), e);
        }
    }

    @Override
    public ScanResult scanOnce(LocalDateTime now) {
        if (!props.isEnabled()) {
            return ScanResult.empty();
        }
        LocalDateTime at = now == null ? LocalDateTime.now() : now;
        List<AppointmentEntity> orders;
        try {
            // 候选查询门槛取最小阈值 remind-after（否则只查满 auto-finish-after 的单会导致 T1/T2 永远扫不到）；
            // 具体进入 T1/T2/T3 哪一档仍由 nextStage 严格按各自阈值判断
            orders = appointmentMapper.selectTeachingTimeoutBefore(
                    at.minus(props.getRemindAfter()), props.getBatchSize());
        } catch (Exception e) {
            log.error("[授课超时] 查询授课中订单失败: {}", e.getMessage(), e);
            return new ScanResult(0, 0, 0, 0, 1);
        }
        if (orders == null || orders.isEmpty()) {
            return ScanResult.empty();
        }

        int t1 = 0, t2 = 0, t3 = 0, failed = 0;
        for (AppointmentEntity order : orders) {
            if (order == null) {
                failed++;
                continue;
            }
            try {
                int stage = nextStage(order, at);
                if (stage == 0) {
                    continue;
                }
                if (stage == 3) {
                    if (appointmentMapper.finishTeachingIfTimeout(order.getId(), at) != 1) {
                        // 学生/管理员刚刚已完成（或状态已变），不加分不发消息，下轮自然不再扫到
                        continue;
                    }
                    t3++;
                    safeFinishCreditAndCache(order);
                    safeSend(order.getStudentId(), "订单号：" + order.getOrderNo()
                            + " 已开始授课超过 " + durationText(props.getAutoFinishAfter())
                            + "仍未确认完成，系统已超时自动确认完成授课。您可以前往“我的订单”评价老师或查看课时账单。");
                    safeSend(order.getTutorId(), "订单号：" + order.getOrderNo()
                            + " 因学生长期未确认完成（超过 " + durationText(props.getAutoFinishAfter())
                            + "），系统已自动确认完成授课，课时收入与完成统计已更新，感谢你的授课。");
                    log.info("[授课超时] T3自动完成 orderId={} orderNo={}", order.getId(), order.getOrderNo());
                    continue;
                }

                if (appointmentMapper.markFinishRemindIfLower(order.getId(), stage, at) != 1) {
                    continue;
                }
                String startText = String.valueOf(effectiveStart(order));
                if (stage == 1) {
                    t1++;
                    safeSend(order.getStudentId(), "授课完成确认提醒：订单号：" + order.getOrderNo()
                            + "（开始时间：" + startText + "）已开始授课超过 " + durationText(props.getRemindAfter())
                            + "，已超过确认时限，请尽快在“我的订单”确认完成；若课程未完成或有异议，请暂勿确认并联系管理员。");
                    log.info("[授课超时] T1提醒学生 orderId={} orderNo={}", order.getId(), order.getOrderNo());
                } else {
                    t2++;
                    safeSend(order.getStudentId(), "授课超时介入通知：订单号：" + order.getOrderNo()
                            + "（开始时间：" + startText + "）已长时间未确认完成（超过 " + durationText(props.getInterventionAfter())
                            + "），现已转管理员跟进处理。请留意平台通知，有异议可联系管理员。");
                    log.info("[授课超时] T2转管理员介入 orderId={} orderNo={}", order.getId(), order.getOrderNo());
                }
            } catch (Exception e) {
                failed++;
                log.error("[授课超时] 处理订单 {} 失败: {}", order.getId(), e.getMessage(), e);
            }
        }
        if (t1 + t2 + t3 + failed > 0) {
            log.info("[授课超时] 扫描完成 scanned={} T1={} T2={} autoFinished={} failed={}",
                    orders.size(), t1, t2, t3, failed);
        }
        return new ScanResult(orders.size(), t1, t2, t3, failed);
    }

    /**
     * 计算本次应执行的阶段：1 提醒学生，2 转管理员，3 自动完成，0 不处理。
     * 只推进到「当前时间已到（恰好等于阈值视为已满）、且 finish_remind_count 还没达到」的最高阶段；
     * 正常 5 分钟扫描下会 0→1→2→3 逐级触发。
     */
    private int nextStage(AppointmentEntity order, LocalDateTime now) {
        if (order.getStatus() == null || order.getStatus() != OrderDomain.TEACHING) {
            return 0;
        }
        LocalDateTime start = effectiveStart(order);
        if (start == null) {
            return 0;
        }
        int reminded = order.getFinishRemindCount() == null ? 0 : order.getFinishRemindCount();
        if (!now.isBefore(start.plus(props.getAutoFinishAfter())) && reminded < 3) {
            return 3;
        }
        if (!now.isBefore(start.plus(props.getInterventionAfter())) && reminded < 2) {
            return 2;
        }
        if (!now.isBefore(start.plus(props.getRemindAfter())) && reminded < 1) {
            return 1;
        }
        return 0;
    }

    private LocalDateTime effectiveStart(AppointmentEntity order) {
        return order.getStartTime() != null ? order.getStartTime() : order.getCreateTime();
    }

    // ==================== 管理员授课超时待确认与代确认 ====================

    @Override
    public List<OrderVO> teachingPending(int limit) {
        int lim = limit <= 0 ? 200 : Math.min(limit, 500);
        LocalDateTime deadline = LocalDateTime.now().minus(props.getInterventionAfter());
        List<AppointmentEntity> orders = appointmentMapper.selectTeachingTimeoutBefore(deadline, lim);
        List<OrderVO> result = new ArrayList<>();
        if (orders == null) {
            return result;
        }
        for (AppointmentEntity o : orders) {
            if (o != null) {
                result.add(toVO(o));
            }
        }
        return result;
    }

    @Override
    public void finishTeachingByAdmin(Long orderId, Long adminId) {
        finishTeachingByAdmin(orderId, adminId, LocalDateTime.now());
    }

    /** 可传固定时钟的重载，便于精确测试「恰好满 intervention-after 允许、早 1 秒拒绝」的边界。 */
    void finishTeachingByAdmin(Long orderId, Long adminId, LocalDateTime now) {
        AppointmentEntity order = orderId == null ? null : appointmentMapper.selectById(orderId);
        if (order == null) {
            throw new BizException(404, "订单不存在");
        }
        if (order.getStatus() == null || order.getStatus() != OrderDomain.TEACHING) {
            if (order.getStatus() != null && order.getStatus() == OrderDomain.FINISHED) {
                throw new BizException(400, "该订单已完成，不可重复代确认");
            }
            throw new BizException(400, "仅授课中的订单可由管理员代确认完成");
        }
        LocalDateTime start = effectiveStart(order);
        if (start == null) {
            throw new BizException(400, "订单缺少开始授课时间，暂无法确认介入时限");
        }
        if (now.isBefore(start.plus(props.getInterventionAfter()))) {
            throw new BizException(400, "该订单开始授课未满 " + durationText(props.getInterventionAfter())
                    + "，尚未达到管理员介入时限，请学生先确认或到期后处理");
        }
        if (appointmentMapper.finishTeachingIfAdmin(orderId, now) != 1) {
            throw new BizException(400, "订单状态已变化，无法重复代确认");
        }
        safeFinishCreditAndCache(order);
        safeSend(order.getStudentId(), "订单号：" + order.getOrderNo()
                + " 已由管理员代确认完成授课，可前往“我的订单”评价老师或查看课时账单；如有异议可发起申诉或联系管理员。");
        safeSend(order.getTutorId(), "订单号：" + order.getOrderNo()
                + " 已由管理员代确认完成授课，课时收入与完成统计已更新，感谢你的授课。");
        log.info("[授课超时] 管理员 {} 代确认完成授课 orderId={} orderNo={}", adminId, orderId, order.getOrderNo());
    }

    private void safeFinishCreditAndCache(AppointmentEntity order) {
        try {
            governanceService.onOrderFinished(order.getTutorId());
        } catch (Exception e) {
            log.error("[授课超时] 信用分累加异常（不影响已完成的订单状态）orderId={}: {}", order.getId(), e.getMessage(), e);
        }
        // CacheEvictor 内部已 try-catch 降级，这里再兜底一层防 mock/扩展异常阻断通知
        try {
            cacheEvictor.evictDashboard(order.getTutorId());
        } catch (Exception e) {
            log.warn("[授课超时] 看板缓存清理异常（不影响主流程）: {}", e.getMessage());
        }
    }

    private String durationText(Duration d) {
        long seconds = Math.max(d.getSeconds(), 1);
        if (seconds % 86400 == 0) {
            return (seconds / 86400) + " 天";
        }
        if (seconds % 3600 == 0) {
            return (seconds / 3600) + " 小时";
        }
        if (seconds % 60 == 0) {
            return (seconds / 60) + " 分钟";
        }
        return seconds + " 秒";
    }

    private void safeSend(Long toId, String content) {
        try {
            messageService.send(0L, toId, 3, content);
        } catch (Exception e) {
            log.warn("[授课超时] 站内消息发送失败（不影响状态流转/信用分）: {}", e.getMessage());
        }
    }

    private OrderVO toVO(AppointmentEntity o) {
        UserEntity stu = o.getStudentId() == null ? null : userMapper.selectById(o.getStudentId());
        UserEntity tut = o.getTutorId() == null ? null : userMapper.selectById(o.getTutorId());
        SubjectEntity s = o.getSubjectId() == null ? null : subjectMapper.selectById(o.getSubjectId());
        return OrderVO.builder()
                .id(o.getId())
                .orderNo(o.getOrderNo())
                .studentId(o.getStudentId())
                .studentName(stu == null ? null : stu.getRealName())
                .tutorId(o.getTutorId())
                .tutorName(tut == null ? null : tut.getRealName())
                .subjectId(o.getSubjectId())
                .subjectName(s == null ? null : s.getName())
                .appointDate(o.getAppointDate())
                .timeSlot(o.getTimeSlot())
                .totalPrice(o.getTotalPrice())
                .status(o.getStatus())
                .statusName(o.getStatus() == null ? null : OrderDomain.statusText(o.getStatus()))
                .createTime(o.getCreateTime())
                .remindCount(o.getRemindCount())
                .lastRemindTime(o.getLastRemindTime())
                .startTime(o.getStartTime())
                .finishTime(o.getFinishTime())
                .finishSource(o.getFinishSource())
                .finishSourceLabel(OrderDomain.finishSourceText(o.getFinishSource()))
                .finishRemindCount(o.getFinishRemindCount())
                .finishLastRemindTime(o.getFinishLastRemindTime())
                .cancelReason(o.getCancelReason())
                .cancelReasonLabel(OrderDomain.cancelReasonText(o.getCancelReason()))
                .cancelNote(o.getCancelNote())
                .build();
    }
}
