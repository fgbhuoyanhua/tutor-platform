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
}
