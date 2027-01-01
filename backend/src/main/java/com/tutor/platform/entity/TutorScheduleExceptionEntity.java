package com.tutor.platform.entity;

import com.baomidou.mybatisplus.annotation.FieldStrategy;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * 老师日期例外（优先于周模板；仅设置/展示今天起 30 天内）
 * tutor_id 为老师用户ID（user.id，role=2），与 appointment.tutor_id 同口径
 */
@Data
@TableName("tutor_schedule_exception")
public class TutorScheduleExceptionEntity {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 老师用户ID（user.id） */
    private Long tutorId;

    /** 例外日期 */
    private LocalDate exceptionDate;

    /** 固定时段 */
    private String timeSlot;

    /** true 临时加开 false 停课/请假 */
    private Boolean available;

    /** 备注（≤100字，可空）；ALWAYS 保证更新时传 null 能把旧备注真正清空 */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private String note;

    private LocalDateTime createTime;

    private LocalDateTime updateTime;
}
