package com.tutor.platform.service;

import com.tutor.platform.common.PageResult;
import com.tutor.platform.vo.StudyReportSummaryVO;

/**
 * 学习报告服务：学生学习报告汇总查询
 */
public interface StudyReportService {

    /**
     * 学生本人的学习报告分页汇总：
     * 仅返回当前学生的报告，按 updateTime（为空回退 createTime）倒序、id 倒序；
     * 订单/老师/科目缺失时优雅降级占位。
     */
    PageResult<StudyReportSummaryVO> mine(Long studentId, long page, long size);
}
