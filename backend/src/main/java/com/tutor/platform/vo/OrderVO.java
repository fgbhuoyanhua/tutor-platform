package com.tutor.platform.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * 预约订单视图对象
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class OrderVO {

    private Long id;

    private String orderNo;

    private Long studentId;

    private String studentName;

    private Long tutorId;

    private String tutorName;

    /** 家教信息表主键（tutor.id），学生「再次预约」跳转下单用 */
    private Long tutorInfoId;

    private Long subjectId;

    private String subjectName;

    private LocalDate appointDate;

    private String timeSlot;

    private BigDecimal totalPrice;

    /** 0待确认 1已预约 2授课中 3已完成 4已取消 5已拒绝 */
    private Integer status;

    /** 状态中文名（由后端统一给出，避免前端各自维护映射表） */
    private String statusName;

    private LocalDateTime createTime;

    /** 已提醒次数（0未提醒，1已过T1，2已过T2，3已过T3，管理员再催继续累加） */
    private Integer remindCount;

    /** 最近一次提醒时间 */
    private LocalDateTime lastRemindTime;

    /** 老师实际开始授课时间（start_time） */
    private LocalDateTime startTime;

    /** 确认完成/自动完成时间（finish_time，历史已完成单可能为 null） */
    private LocalDateTime finishTime;

    /** 完成来源：student / timeout / admin */
    private String finishSource;

    /** 完成来源中文（学生确认 / 系统超时自动确认 / 管理员代确认），null 或未知为 null */
    private String finishSourceLabel;

    /** 授课超时确认提醒阶段计数：0未提醒 1已提醒学生 2已转管理员 3系统自动完成 */
    private Integer finishRemindCount;

    /** 最近一次授课超时提醒时间 */
    private LocalDateTime finishLastRemindTime;

    /** 取消来源：student / timeout / admin（仅 status=4 有值） */
    private String cancelReason;

    /** 取消来源中文（学生取消 / 系统超时自动关闭 / 管理员代取消） */
    private String cancelReasonLabel;

    /** 取消说明/理由 */
    private String cancelNote;
    /** 老师拒绝预约的原因（status=5） */
    private String rejectReason;

    /** 最新调课申请信息（无申请时均为 null） */
    private Long rescheduleId;
    private Integer rescheduleStatus;
    private String rescheduleStatusLabel;
    private LocalDate rescheduleOldDate;
    private String rescheduleOldSlot;
    private LocalDate rescheduleNewDate;
    private String rescheduleNewSlot;
    private LocalDateTime rescheduleApplyTime;
    private LocalDateTime rescheduleHandleTime;
    private String rescheduleRejectReason;
}
