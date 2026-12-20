package com.tutor.platform.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDate;

/** 当前学生可候补的已占用时段 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class WaitlistSlotVO {

    private Long tutorId;

    private LocalDate appointDate;

    private String timeSlot;

    /** 当前排队人数 */
    private Long waitCount;

    /** 排队人数（别名，便于前端展示） */
    private Long queueLength;
}