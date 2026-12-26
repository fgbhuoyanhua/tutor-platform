package com.tutor.platform.controller;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.tutor.platform.common.ApiResponse;
import com.tutor.platform.common.BizException;
import com.tutor.platform.common.PageResult;
import com.tutor.platform.common.UserContext;
import com.tutor.platform.entity.AppointmentEntity;
import com.tutor.platform.entity.StudyReportEntity;
import com.tutor.platform.mapper.AppointmentMapper;
import com.tutor.platform.mapper.StudyReportMapper;
import com.tutor.platform.security.RequireRole;
import com.tutor.platform.service.StudyReportService;
import com.tutor.platform.vo.StudyReportSummaryVO;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDateTime;
import java.util.Map;
import java.util.Objects;

/**
 * 课后学习报告：老师提交，学生查看（单订单报告 + 我的学习报告汇总）
 */
@Tag(name = "学习报告")
@RestController
@RequestMapping("/api/reports")
@RequiredArgsConstructor
public class StudyReportController {

    private final StudyReportMapper reportMapper;
    private final AppointmentMapper appointmentMapper;
    private final StudyReportService studyReportService;

    @Operation(summary = "老师提交课后学习报告（仅已完成订单）")
    @PostMapping
    @RequireRole({UserContext.ROLE_TUTOR})
    public ApiResponse<Void> submit(@RequestBody Map<String, String> body) {
        // 显式做类型校验：orderId 非数字时给出 400，而不是让 NumberFormatException 落到通用 500
        String rawOrderId = body.get("orderId");
        if (rawOrderId == null || rawOrderId.trim().isEmpty()) {
            throw new BizException(400, "订单ID不能为空");
        }
        Long orderId;
        try {
            orderId = Long.valueOf(rawOrderId.trim());
        } catch (NumberFormatException e) {
            throw new BizException(400, "订单ID格式不正确");
        }
        String content = body.get("content");
        if (content == null || content.trim().isEmpty()) {
            throw new BizException(400, "报告内容不能为空");
        }
        if (content.length() > 2000) {
            throw new BizException(400, "报告内容不能超过2000字");
        }
        AppointmentEntity order = appointmentMapper.selectById(orderId);
        if (order == null) {
            throw new BizException(404, "订单不存在");
        }
        if (!order.getTutorId().equals(UserContext.getUid())) {
            throw new BizException(403, "无权操作该订单");
        }
        if (order.getStatus() != 3) {
            throw new BizException(400, "仅已完成订单可提交学习报告");
        }
        // 幂等：已有报告则更新
        StudyReportEntity existing = reportMapper.selectOne(
                new LambdaQueryWrapper<StudyReportEntity>().eq(StudyReportEntity::getOrderId, orderId));
        if (existing != null) {
            existing.setContent(content);
            existing.setUpdateTime(LocalDateTime.now());
            reportMapper.updateById(existing);
        } else {
            StudyReportEntity report = new StudyReportEntity();
            report.setOrderId(orderId);
            report.setTeacherId(UserContext.getUid());
            report.setStudentId(order.getStudentId());
            report.setContent(content);
            report.setCreateTime(LocalDateTime.now());
            report.setUpdateTime(LocalDateTime.now());
            reportMapper.insert(report);
        }
        return ApiResponse.ok();
    }

    @Operation(summary = "我的学习报告汇总（仅学生本人，分页，按更新时间倒序）")
    @GetMapping("/mine")
    @RequireRole({UserContext.ROLE_STUDENT})
    public ApiResponse<PageResult<StudyReportSummaryVO>> mine(
            @RequestParam(defaultValue = "1") long page,
            @RequestParam(defaultValue = "10") long size) {
        return ApiResponse.ok(studyReportService.mine(UserContext.getUid(), page, size));
    }

    @Operation(summary = "查看订单的学习报告（订单学生本人/老师本人/管理员可看）")
    @GetMapping("/{orderId}")
    public ApiResponse<StudyReportEntity> getReport(@PathVariable Long orderId) {
        AppointmentEntity order = appointmentMapper.selectById(orderId);
        if (order == null) {
            throw new BizException(404, "订单不存在");
        }
        Long uid = UserContext.getUid();
        Integer role = UserContext.getRole();
        boolean isAdmin = role != null && role == UserContext.ROLE_ADMIN;
        boolean isStudent = Objects.equals(order.getStudentId(), uid);
        boolean isTutor = Objects.equals(order.getTutorId(), uid);
        if (!isAdmin && !isStudent && !isTutor) {
            throw new BizException(403, "无权查看该学习报告");
        }
        if (order.getStatus() == null || order.getStatus() != 3) {
            throw new BizException(400, "订单尚未完成，暂无学习报告");
        }
        StudyReportEntity report = reportMapper.selectOne(
                new LambdaQueryWrapper<StudyReportEntity>().eq(StudyReportEntity::getOrderId, orderId));
        // 未写报告是正常场景，前端会显示“暂无报告”，不能抛 404
        if (report == null) {
            return ApiResponse.ok(null);
        }
        return ApiResponse.ok(report);
    }
}
