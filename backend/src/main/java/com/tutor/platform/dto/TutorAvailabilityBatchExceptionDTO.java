package com.tutor.platform.dto;

import lombok.Data;

import java.util.List;

/**
 * 批量设置老师日期例外（批量节假日/连续停课）：
 * 区间 [startDate, endDate] 内对指定时段（为空表示四档全部）统一写入 available/note。
 */
@Data
public class TutorAvailabilityBatchExceptionDTO {

    /** 开始日期，严格 YYYY-MM-DD，范围今天..今天+30 */
    private String startDate;

    /** 结束日期，严格 YYYY-MM-DD，范围今天..今天+30，且不早于 startDate */
    private String endDate;

    /** 时段列表，可空/空列表表示四档全部；传则必须为合法固定时段且不重复 */
    private List<String> timeSlots;

    /** true 临时加开 false 停课/请假 */
    private Boolean available;

    /** 备注，可选，trim 后 ≤100 字 */
    private String note;
}
