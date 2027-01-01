package com.tutor.platform.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDate;

/** 老师未来 30 天内未完成有效订单（status IN (0,1,2)）按日期+时段计数 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class TutorUpcomingActiveOrderVO {

    private LocalDate date;

    private String timeSlot;

    private Integer count;
}
