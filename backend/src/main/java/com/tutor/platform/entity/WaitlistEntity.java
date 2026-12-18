package com.tutor.platform.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * 时段候补队列。
 *
 * <p>tutorId 存老师 user.id（与 appointment.tutor_id 同口径）；数据库生成列
 * active_flag 不映射进实体（与 AppointmentEntity 的 active_flag 处理方式一致）。
 */
@Data
@TableName("slot_waitlist")
public class WaitlistEntity {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long studentId;

    private Long tutorId;

    private LocalDate appointDate;

    private String timeSlot;

    /** 0等待中 1已通知 2已转化 3已取消 4已过期 */
    private Integer status;

    private LocalDateTime createTime;

    private LocalDateTime notifiedAt;

    private LocalDateTime expireTime;
}