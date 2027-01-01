package com.tutor.platform.dto;

import lombok.Data;

/** 新增/更新老师日期例外（同 date + timeSlot 已存在则覆盖更新） */
@Data
public class TutorAvailabilityExceptionDTO {

    /** 例外日期，严格 YYYY-MM-DD，范围今天..今天+30 */
    private String date;

    /** 固定时段 */
    private String timeSlot;

    /** true 临时加开 false 停课/请假 */
    private Boolean available;

    /** 备注，可选，trim 后 ≤100 字 */
    private String note;
}
