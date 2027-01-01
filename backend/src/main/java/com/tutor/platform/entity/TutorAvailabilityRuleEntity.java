package com.tutor.platform.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 老师周可授课模板（存在任意行=已配置；保存时按老师整表 28 行替换）
 * tutor_id 为老师用户ID（user.id，role=2），与 appointment.tutor_id 同口径
 */
@Data
@TableName("tutor_availability_rule")
public class TutorAvailabilityRuleEntity {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 老师用户ID（user.id） */
    private Long tutorId;

    /** 星期：1=周一 … 7=周日（ISO-8601） */
    private Integer weekday;

    /** 固定时段：09:00-11:00 / 13:00-15:00 / 16:00-18:00 / 19:00-21:00 */
    private String timeSlot;

    /** true 可授课 false 不可授课 */
    private Boolean enabled;

    private LocalDateTime createTime;

    private LocalDateTime updateTime;
}
