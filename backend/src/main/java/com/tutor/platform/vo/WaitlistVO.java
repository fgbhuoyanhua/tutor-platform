package com.tutor.platform.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDate;
import java.time.LocalDateTime;

/** 我的候补列表项 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class WaitlistVO {

    private Long id;

    /** 家教信息 tutor.id */
    private Long tutorId;

    /** 老师 user.id（与 appointment.tutor_id 同口径） */
    private Long tutorUserId;

    private String tutorName;

    private String subjectName;

    private LocalDate appointDate;

    private String timeSlot;

    /** 0等待中 1已通知 2已转化 3已取消 4已过期 */
    private Integer status;

    private String statusLabel;

    private LocalDateTime createTime;

    private LocalDateTime notifiedAt;

    private LocalDateTime expireTime;
}