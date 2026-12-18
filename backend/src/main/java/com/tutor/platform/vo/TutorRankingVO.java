package com.tutor.platform.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;

/** 热门家教榜条目（GET /api/tutors/ranking，公开） */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class TutorRankingVO {

    /** 家教信息 tutor.id */
    private Long tutorId;

    private String name;

    private String subjectName;

    private BigDecimal price;

    private BigDecimal rating;

    /** 已完成订单数（appointment.status=3） */
    private Long completedOrders;

    /** 收藏数 */
    private Long favoriteCount;

    private Integer creditScore;

    private String school;

    private Integer certStatus;

    private String gradeLevel;
}