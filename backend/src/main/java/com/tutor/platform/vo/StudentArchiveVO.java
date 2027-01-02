package com.tutor.platform.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 老师视角：单个学生的学习档案 / 成长汇总（只用现有表聚合，不新增表/字段）
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class StudentArchiveVO {

    // ==================== 基础概览（与 MyStudentVO 同口径） ====================

    private Long studentId;

    private String studentName;

    /** 累计有效订单数（已预约/授课中/已完成） */
    private Long orderCount;

    /** 已完成订单数（status=3） */
    private Long finishedCount;

    /** 待上（已预约/授课中，status 1/2） */
    private Long waitingCount;

    /** 最近一次已完成授课日期 */
    private String lastDate;

    // ==================== 课时 / 金额（仅已完成订单） ====================

    /** 完成课时（小时）＝ 已完成订单数 × 2（四档时段均为 2 小时） */
    private Long finishedHours;

    /** 累计完成金额（订单 total_price 快照求和，仅展示，不涉及支付/结算） */
    private BigDecimal totalAmount;

    // ==================== 学科学时（仅已完成订单） ====================

    /** 按科目聚合，完成次数/课时从高到低 */
    private List<SubjectHoursVO> subjectHours;

    // ==================== 近 6 个月学习趋势（含当月，往前连续 6 个自然月，无课补 0） ====================

    private List<MonthlyTrendVO> monthlyTrend;

    // ==================== 学习报告（本老师为该学生已完成订单填写的报告） ====================

    private Long reportCount;

    private List<ReportItemVO> reports;

    // ==================== 评价记录（该学生给本老师已完成订单的评价，不混用全站评价） ====================

    private Long evaluationCount;

    /** 评价均分（保留 2 位小数；无评价为 null，前端显示「暂无评价」） */
    private BigDecimal averageScore;

    private List<EvaluationItemVO> evaluations;

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class SubjectHoursVO {

        private Long subjectId;

        private String subjectName;

        /** 已完成订单数 */
        private Long finishedCount;

        /** 课时数 = 完成次数 × 2 */
        private Long hours;

        /** 该科目已完成订单金额合计（订单快照） */
        private BigDecimal amount;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class MonthlyTrendVO {

        /** 自然月 YYYY-MM */
        private String month;

        /** 当月完成订单数 */
        private Long finishedCount;

        /** 当月完成课时数 = 完成订单数 × 2 */
        private Long hours;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class ReportItemVO {

        private Long id;

        private Long orderId;

        private String orderNo;

        private String subjectName;

        private LocalDate appointDate;

        private String timeSlot;

        /** 报告正文（原样返回，不重新生成/编造） */
        private String content;

        private LocalDateTime createTime;

        private LocalDateTime updateTime;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class EvaluationItemVO {

        private Long id;

        private Long orderId;

        private String orderNo;

        private String subjectName;

        /** 评分 1-5 */
        private Integer score;

        private String content;

        /** 老师回复（可为空） */
        private String reply;

        private LocalDateTime createTime;
    }
}
