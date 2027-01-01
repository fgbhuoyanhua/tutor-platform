package com.tutor.platform.dto;

import lombok.Data;

import java.util.List;

/** 保存老师周可授课模板（必须恰好 28 条，覆盖 7 天 × 4 档） */
@Data
public class TutorAvailabilitySaveDTO {

    private List<RuleItem> rules;

    @Data
    public static class RuleItem {

        /** 星期：1=周一 … 7=周日 */
        private Integer weekday;

        /** 固定时段 */
        private String timeSlot;

        /** 是否可授课 */
        private Boolean enabled;
    }
}
