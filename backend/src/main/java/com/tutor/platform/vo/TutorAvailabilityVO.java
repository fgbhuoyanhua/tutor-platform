package com.tutor.platform.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/** 老师自己的可授课时间（周模板 + 未来30天日期例外 + 未来30天未完成订单计数） */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class TutorAvailabilityVO {

    /** 是否保存过周模板（存在任意模板行即 true；全部关闭也保持 true） */
    private Boolean templateConfigured;

    /** 恒 28 条：weekday 1..7 升序，时段按固定四档顺序 */
    private List<TutorAvailabilityRuleVO> rules;

    /** 今天起 30 天内的日期例外，按日期+时段排序 */
    private List<TutorAvailabilityExceptionVO> exceptions;

    /** 今天起 30 天内未完成有效订单计数（仅本人可见） */
    private List<TutorUpcomingActiveOrderVO> upcomingActiveOrders;
}
