package com.tutor.platform.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 老师视角"我的学生"聚合视图
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class MyStudentVO {

    private Long studentId;

    private String studentName;

    /** 累计有效订单数（已预约/授课中/已完成） */
    private Long orderCount;

    /** 已完成课时数 */
    private Long finishedCount;

    /** 待上（已预约/授课中，status 1/2） */
    private Long waitingCount;

    /** 最近一次已完成授课日期 */
    private String lastDate;
}
