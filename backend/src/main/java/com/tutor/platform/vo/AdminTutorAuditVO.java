package com.tutor.platform.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** 管理端家教审核详情（老师信息 + 家教信息 + 科目） */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AdminTutorAuditVO {

    private Long id;
    private Long userId;
    private String tutorName;
    private String username;
    private String avatar;
    private String phone;
    private Long subjectId;
    private String subjectName;
    private String grade;
    private String gradeLevel;
    private BigDecimal price;
    private String introduce;
    private String city;
    private String school;
    private String major;
    private Integer status;
    private Integer certStatus;
    private LocalDateTime certTime;
    private Integer creditScore;
    private LocalDateTime createTime;
    private LocalDateTime updateTime;
}