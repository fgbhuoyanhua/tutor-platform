package com.tutor.platform.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * 学生学习报告汇总视图对象（我的学习报告列表）
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class StudyReportSummaryVO {

    /** 报告ID */
    private Long id;

    /** 关联订单ID */
    private Long orderId;

    /** 订单编号（订单缺失时为 null） */
    private String orderNo;

    /** 老师用户ID（订单缺失时回退报告上的 teacherId） */
    private Long tutorId;

    /** 老师展示名：真实姓名 → 用户名 → 老师 */
    private String tutorName;

    /** 科目ID */
    private Long subjectId;

    /** 科目名（缺失/无效回退「未知科目」） */
    private String subjectName;

    /** 授课日期 */
    private LocalDate appointDate;

    /** 授课时段 */
    private String timeSlot;

    /** 订单状态 */
    private Integer status;

    /** 报告正文 */
    private String content;

    private LocalDateTime createTime;

    private LocalDateTime updateTime;
}
