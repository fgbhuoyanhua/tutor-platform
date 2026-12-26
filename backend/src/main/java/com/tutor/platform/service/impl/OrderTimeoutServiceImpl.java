package com.tutor.platform.service.impl;

import com.tutor.platform.common.BizException;
import com.tutor.platform.common.CacheEvictor;
import com.tutor.platform.config.OrderTimeoutProperties;
import com.tutor.platform.domain.OrderDomain;
import com.tutor.platform.entity.AppointmentEntity;
import com.tutor.platform.entity.SubjectEntity;
import com.tutor.platform.entity.UserEntity;
import com.tutor.platform.mapper.AppointmentMapper;
import com.tutor.platform.mapper.SubjectMapper;
import com.tutor.platform.mapper.UserMapper;
import com.tutor.platform.service.GovernanceService;
import com.tutor.platform.service.MessageService;
import com.tutor.platform.service.OrderTimeoutService;
import com.tutor.platform.service.WaitlistService;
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
 * 超时未确认扫描实现。
 *
 * <p>幂等关键：提醒阶段用 {@code UPDATE ... WHERE remind_count < #{stage}} 条件更新，
 * 只有真正把 remind_count 推进到该阶段的线程/实例才发送消息；重复扫描影响行数为 0，不会重复轰炸。
 * T4 自动关闭同样用 {@code WHERE status = 0} 条件更新，状态一旦变化就不会再次关闭。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class OrderTimeoutServiceImpl implements OrderTimeoutService {

    private static final String TIMEOUT_NOTE = "老师超时未确认，系统自动关闭";

    private final AppointmentMapper appointmentMapper;
    private final UserMapper userMapper;
    private final SubjectMapper subjectMapper;
    private final MessageService messageService;
    private final GovernanceService governanceService;
    private final CacheEvictor cacheEvictor;
    private final OrderTimeoutProperties props;
    private final WaitlistService waitlistService;

    /**
     * 定时入口：只负责调用可测试的 scanOnce，异常不外抛，避免调度线程被终止。
     */
    @Scheduled(fixedDelayString = "${order.timeout.scan-interval-ms:300000}")
    public void scheduledScan() {
        if (!props.isEnabled()) {
            return;
        }
        try {
            scanOnce(LocalDateTime.now());
        } catch (Exception e) {
            log.error("[订单超时] 扫描失败: {}", e.getMessage(), e);
        }
    }

    @Override
    public ScanResult scanOnce(LocalDateTime now) {
        LocalDateTime at = now == null ? LocalDateTime.now() : now;
        List<AppointmentEntity> orders;
        try {
            orders = appointmentMapper.selectPendingBefore(at.minus(props.getT1()), props.getBatchSize());
        } catch (Exception e) {
            log.error("[订单超时] 查询待确认订单失败: {}", e.getMessage(), e);
            return new ScanResult(0, 0, 0, 0, 0, 1);
        }
        if (orders == null || orders.isEmpty()) {
            return ScanResult.empty();
        }

        int t1 = 0, t2 = 0, t3 = 0, canceled = 0, failed = 0;
        for (AppointmentEntity order : orders) {
            try {
                int stage = nextStage(order, at);
                if (stage == 0) {
                    continue;
                }
                if (stage == 4) {
                    if (appointmentMapper.cancelIfPending(order.getId(), OrderDomain.CANCEL_TIMEOUT, TIMEOUT_NOTE) == 1) {
                        canceled++;
                        safeSend(order.getStudentId(), "订单 " + order.getOrderNo()
                                + " 因老师超时未确认已被系统自动关闭，时段已释放，可重新预约其他老师");
                        safeSend(order.getTutorId(), "订单 " + order.getOrderNo()
                                + " 因超时未确认已被系统自动关闭，该时段已释放");
                        cacheEvictor.evictDashboard(order.getTutorId());
                        try {
                            waitlistService.onSlotReleased(order.getTutorId(), order.getAppointDate(), order.getTimeSlot());
                        } catch (Exception e) {
                            log.warn("[候补队列] 超时关闭后释放时段通知失败: {}", e.getMessage());
                        }
                        log.info("[订单超时] 自动关闭 orderId={} orderNo={}（T4）", order.getId(), order.getOrderNo());
                    }
                    continue;
                }
                // 条件更新成功才发消息：同一阶段只会成功一次
                if (appointmentMapper.markRemindIfLower(order.getId(), stage, at) != 1) {
                    continue;
                }
                if (stage == 1) {
                    t1++;
                    safeSend(order.getTutorId(), "提醒：订单 " + order.getOrderNo() + "（"
                            + order.getAppointDate() + " " + order.getTimeSlot()
                            + "）已等待超过 " + minutesText(props.getT1())
                            + "未确认，请尽快接单或拒绝，超时将自动关闭");
                } else if (stage == 2) {
                    t2++;
                    safeSend(order.getTutorId(), "二次提醒：订单 " + order.getOrderNo() + "（"
                            + order.getAppointDate() + " " + order.getTimeSlot()
                            + "）已等待超过 " + minutesText(props.getT2())
                            + "，请立即处理，否则平台将介入");
                } else if (stage == 3) {
                    t3++;
                    safeSend(order.getStudentId(), "老师未在 " + minutesText(props.getT3())
                            + " 内响应您的预约（订单 " + order.getOrderNo() + "），平台已介入处理，"
                            + "您可继续等待或联系管理员");
                    log.info("[订单超时] 进入待介入 orderId={} orderNo={}（T3）", order.getId(), order.getOrderNo());
                }
            } catch (Exception e) {
                failed++;
                log.error("[订单超时] 处理订单 {} 失败: {}", order.getId(), e.getMessage(), e);
            }
        }
        if (t1 + t2 + t3 + canceled + failed > 0) {
            log.info("[订单超时] 扫描完成 scanned={} T1={} T2={} T3={} canceled={} failed={}",
                    orders.size(), t1, t2, t3, canceled, failed);
        }
        return new ScanResult(orders.size(), t1, t2, t3, canceled, failed);
    }

    /**
     * 返回本次应执行的阶段：1/2/3 提醒，4 关闭，0 不处理。
     * 只推进到「当前时间已到、且 remind_count 还没到」的最高阶段；正常 5 分钟扫描下会逐级触发。
     */
    private int nextStage(AppointmentEntity order, LocalDateTime now) {
        if (order.getStatus() == null || order.getStatus() != OrderDomain.PENDING || order.getCreateTime() == null) {
            return 0;
        }
        int reminded = order.getRemindCount() == null ? 0 : order.getRemindCount();
        if (due(order, now, props.getT4())) {
            return 4;
        }
        if (due(order, now, props.getT3()) && reminded < 3) {
            return 3;
        }
        if (due(order, now, props.getT2()) && reminded < 2) {
            return 2;
        }
        if (due(order, now, props.getT1()) && reminded < 1) {
            return 1;
        }
        return 0;
    }

    private boolean due(AppointmentEntity order, LocalDateTime now, Duration threshold) {
        return !now.isBefore(order.getCreateTime().plus(threshold));
    }

    private String minutesText(Duration d) {
        long seconds = Math.max(d.getSeconds(), 1);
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
            log.warn("[订单超时] 站内消息发送失败（不影响状态流转）: {}", e.getMessage());
        }
    }

    // ==================== 管理员待介入 ====================

    @Override
    public List<OrderVO> pendingIntervention(int limit) {
        int lim = limit <= 0 ? 200 : Math.min(limit, 500);
        LocalDateTime deadline = LocalDateTime.now().minus(props.getT3());
        List<AppointmentEntity> orders = appointmentMapper.selectPendingBefore(deadline, lim);
        List<OrderVO> result = new ArrayList<>();
        if (orders == null) {
            return result;
        }
        for (AppointmentEntity o : orders) {
            result.add(toVO(o));
        }
        return result;
    }

    @Override
    public void remindByAdmin(Long orderId, Long adminId) {
        AppointmentEntity order = requireIntervention(orderId);
        LocalDateTime now = LocalDateTime.now();
        if (appointmentMapper.markAdminRemind(orderId, now) != 1) {
            throw new BizException(400, "订单状态已变化，无法再次提醒");
        }
        safeSend(order.getTutorId(), "管理员再次提醒：订单 " + order.getOrderNo() + "（"
                + order.getAppointDate() + " " + order.getTimeSlot()
                + "）仍未确认，请立即处理，否则平台将代取消并记录违规");
    }

    @Override
    public void cancelByAdmin(Long orderId, String reason, Long adminId) {
        if (reason == null || reason.trim().isEmpty()) {
            throw new BizException(400, "请填写代取消理由");
        }
        String note = reason.trim();
        if (note.length() > 200) {
            throw new BizException(400, "代取消理由不能超过200字");
        }
        AppointmentEntity order = requireIntervention(orderId);
        if (appointmentMapper.cancelIfPending(orderId, OrderDomain.CANCEL_ADMIN, note) != 1) {
            throw new BizException(400, "订单状态已变化，无法代取消");
        }
        safeSend(order.getStudentId(), "管理员已代取消订单 " + order.getOrderNo()
                + "，理由：" + note + "。该时段已释放");
        safeSend(order.getTutorId(), "管理员已代取消订单 " + order.getOrderNo()
                + "，理由：" + note);
        cacheEvictor.evictDashboard(order.getTutorId());
        try {
            waitlistService.onSlotReleased(order.getTutorId(), order.getAppointDate(), order.getTimeSlot());
        } catch (Exception e) {
            log.warn("[候补队列] 管理员代取消后释放时段通知失败: {}", e.getMessage());
        }
        log.info("[订单超时] 管理员 {} 代取消 orderId={} reason={}", adminId, orderId, note);
    }

    @Override
    public void recordViolationByAdmin(Long orderId, Long adminId) {
        AppointmentEntity order = requireIntervention(orderId);
        String reason = "超时未确认（订单 " + order.getOrderNo() + "，超过 "
                + minutesText(props.getT3()) + "未处理）";
        // type=2 超时未确认；deduct=0 表示只警告不扣分
        governanceService.recordViolation(order.getTutorId(), 2, "appointment", orderId, 0, reason, adminId);
        log.info("[订单超时] 管理员 {} 对 orderId={} 记违规警告", adminId, orderId);
    }

    private AppointmentEntity requireIntervention(Long orderId) {
        AppointmentEntity order = orderId == null ? null : appointmentMapper.selectById(orderId);
        if (order == null) {
            throw new BizException(404, "订单不存在");
        }
        if (order.getStatus() == null || order.getStatus() != OrderDomain.PENDING) {
            throw new BizException(400, "该订单已不在待确认状态");
        }
        LocalDateTime deadline = LocalDateTime.now().minus(props.getT3());
        if (order.getCreateTime() != null && order.getCreateTime().isAfter(deadline)) {
            throw new BizException(400, "该订单尚未超过 T3 阈值，暂不需要人工介入");
        }
        return order;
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
