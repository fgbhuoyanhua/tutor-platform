package com.tutor.platform.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 周可授课模板单格 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class TutorAvailabilityRuleVO {

    /** 星期：1=周一 … 7=周日 */
    private Integer weekday;

    private String timeSlot;

    private Boolean enabled;
}
