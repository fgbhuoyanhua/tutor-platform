package com.tutor.platform.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * 预约订单表
 */
@Data
@TableName("appointment")
public class AppointmentEntity {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 唯一订单编号 */
    private String orderNo;

    private Long studentId;

    private Long tutorId;

    private Long subjectId;

    private LocalDate appointDate;

    /** 时间段，如 09:00-11:00 */
    private String timeSlot;

    private BigDecimal totalPrice;

    /** 0待确认 1已预约 2授课中 3已完成 4已取消 5已拒绝 */
    private Integer status;

    /** 0未支付 1已支付 */
    private Integer payStatus;

    private LocalDateTime createTime;

    /** 已提醒次数：0未提醒 1已过T1 2已过T2 3已过T3（管理员再催继续累加） */
    private Integer remindCount;

    /** 最近一次提醒时间 */
    private LocalDateTime lastRemindTime;

    /** 取消来源：student 学生取消 / timeout 系统超时自动关闭 / admin 管理员代取消 */
    private String cancelReason;

    /** 取消说明（管理员代取消的理由 / 系统固定文案） */
    private String cancelNote;

    /** 老师实际开始授课时间（1→2 写入；历史 status=2 迁移用 create_time 兜底回填） */
    private LocalDateTime startTime;

    /** 确认完成/自动完成/代确认完成时间 */
    private LocalDateTime finishTime;

    /** 完成来源：student 学生确认 / timeout 系统超时自动确认 / admin 管理员代确认 */
    private String finishSource;

    /** 授课超时提醒阶段计数：0未提醒 1已提醒学生 2已转管理员 3系统自动完成（独立于 remindCount） */
    private Integer finishRemindCount;

    /** 最近一次授课超时提醒时间 */
    private LocalDateTime finishLastRemindTime;
}
