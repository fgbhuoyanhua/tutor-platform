package com.tutor.platform.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDate;

/** 公开可约结果：仅日期、时段、是否可约，不暴露备注/模板细节 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class TutorSlotVO {

    private LocalDate date;

    private String timeSlot;

    private Boolean available;
}
