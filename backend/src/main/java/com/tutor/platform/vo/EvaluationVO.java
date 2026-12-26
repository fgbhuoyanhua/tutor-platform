package com.tutor.platform.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

/**
 * 评价视图对象（列表展示用，含评价人姓名）
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class EvaluationVO {

    private Long id;

    private Long orderId;

    private Long studentId;

    private String studentName;

    /** 被评价老师姓名（学生「我的评价」列表展示用） */
    private String tutorName;

    private Integer score;

    private String content;

    /** 老师回复 */
    private String reply;

    private LocalDateTime createTime;
}
