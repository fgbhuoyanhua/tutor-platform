package com.tutor.platform.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 家教信息视图对象（列表/详情通用）
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class TutorVO {

    private Long id;

    private Long userId;

    private String tutorName;

    private String avatar;

    private Long subjectId;

    private String subjectName;

    private String grade;

    private BigDecimal price;

    private BigDecimal rating;

    /** 历史评价数 */
    private Long evaluateCount;

    /** 已完成订单数（授课经验） */
    private Long finishedOrderCount;

    private String introduce;

    /** 0待审核 1已上架 2已下架 3未通过 */
    private Integer status;

    /** 就读院校（认证通过后展示） */
    private String school;

    /** 专业 */
    private String major;

    /** 年级 */
    private String gradeLevel;

    /** 认证状态：0未提交 1待审 2已认证 3驳回 */
    private Integer certStatus;

    /** 认证通过时间 */
    private LocalDateTime certTime;

    /** 信用分 0-100 */
    private Integer creditScore;

    /** 等级：A 金牌 / B 优质 / C 普通 / D 受限 */
    private String creditLevel;

    /** 等级中文名 */
    private String creditLevelLabel;

    /** 违规累计次数 */
    private Integer violationCount;

    /** 所在城市（默认空字符串） */
    private String city;

    /** 是否处于违规限制接单期（restrict_until > now） */
    private Boolean restricted;

    /** 推荐分（按当前权重算出的 0~1 可解释分） */
    private Double recommendScore;

    /** 推荐理由文案，如"已认证教师 · 完课 12 单" */
    private String recommendReason;

    /** 当前进行中订单数（仅老师自己的 mine 接口返回，用于下架二次确认提示） */
    private Long ongoingCount;

    private LocalDateTime createTime;
}
