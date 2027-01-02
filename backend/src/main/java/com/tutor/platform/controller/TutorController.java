package com.tutor.platform.controller;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.tutor.platform.common.ApiResponse;
import com.tutor.platform.common.PageResult;
import com.tutor.platform.common.UserContext;
import com.tutor.platform.entity.TutorEntity;
import com.tutor.platform.security.RequireRole;
import com.tutor.platform.service.OrderService;
import com.tutor.platform.service.TutorService;
import com.tutor.platform.vo.IncomeVO;
import com.tutor.platform.vo.MyStudentVO;
import com.tutor.platform.vo.StudentArchiveVO;
import com.tutor.platform.vo.TutorDashboardVO;
import com.tutor.platform.vo.TutorVO;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * 家教信息接口：公开查询已上架列表/详情，老师发布/编辑/收入统计
 */
@Tag(name = "家教信息")
@RestController
@RequestMapping("/api/tutors")
@RequiredArgsConstructor
public class TutorController {

    private final TutorService tutorService;
    private final OrderService orderService;

    @Operation(summary = "分页+多条件查询家教信息（公开）")
    @GetMapping
    public ApiResponse<PageResult<TutorVO>> page(@RequestParam(defaultValue = "1") long page,
                                                 @RequestParam(defaultValue = "10") long size,
                                                 @RequestParam(required = false) Long subjectId,
                                                 @RequestParam(required = false) BigDecimal priceMin,
                                                 @RequestParam(required = false) BigDecimal priceMax,
                                                 @RequestParam(required = false) String keyword,
                                                 @RequestParam(required = false) String city) {
        IPage<TutorVO> p = tutorService.pageList(page, size, subjectId, priceMin, priceMax, keyword, city);
        return ApiResponse.ok(PageResult.of(p));
    }

    @Operation(summary = "已上架家教城市联想（按关键词模糊匹配，最多 10 个）")
    @GetMapping("/cities")
    public ApiResponse<java.util.List<String>> cities(@RequestParam(required = false) String keyword) {
        return ApiResponse.ok(tutorService.citySuggestions(keyword));
    }

    @Operation(summary = "热门家教榜（公开；sort=score/orders/favorites，limit 默认10上限50）")
    @GetMapping("/ranking")
    public ApiResponse<java.util.List<com.tutor.platform.vo.TutorRankingVO>> ranking(
            @RequestParam(required = false) Integer limit,
            @RequestParam(required = false) String sort) {
        return ApiResponse.ok(tutorService.ranking(limit, sort));
    }

    @Operation(summary = "老师收入统计（按月，仅已完成订单）")
    @GetMapping("/income")
    @RequireRole({UserContext.ROLE_TUTOR})
    public ApiResponse<IncomeVO> income(@RequestParam String month) {
        return ApiResponse.ok(orderService.incomeByMonth(UserContext.getUid(), month));
    }

    @Operation(summary = "老师收入趋势（支持 startDate/endDate 或 range=1m|3m|1y，默认近6个月）")
    @GetMapping("/income/trend")
    @RequireRole({UserContext.ROLE_TUTOR})
    public ApiResponse<java.util.List<IncomeVO>> incomeTrend(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate startDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate endDate,
            @RequestParam(required = false) String range) {
        return ApiResponse.ok(orderService.incomeTrend(UserContext.getUid(), startDate, endDate, range));
    }

    @Operation(summary = "老师端数据看板（支持 startDate/endDate 或 range=1m|3m|1y，默认近6个月）")
    @GetMapping("/dashboard")
    @RequireRole({UserContext.ROLE_TUTOR})
    public ApiResponse<TutorDashboardVO> dashboard(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate startDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate endDate,
            @RequestParam(required = false) String range) {
        return ApiResponse.ok(orderService.dashboard(UserContext.getUid(), startDate, endDate, range));
    }

    @Operation(summary = "老师的我的学生列表")
    @GetMapping("/my-students")
    @RequireRole({UserContext.ROLE_TUTOR})
    public ApiResponse<java.util.List<MyStudentVO>> myStudents() {
        return ApiResponse.ok(orderService.myStudents(UserContext.getUid()));
    }

    @Operation(summary = "我的学生：单人聚合统计（总预约/已完成/待上/最近上课，与列表同口径）")
    @GetMapping("/my-students/{studentId}")
    @RequireRole({UserContext.ROLE_TUTOR})
    public ApiResponse<MyStudentVO> myStudentSummary(@PathVariable Long studentId) {
        return ApiResponse.ok(orderService.myStudentSummary(UserContext.getUid(), studentId));
    }

    @Operation(summary = "我的学生：学习档案 / 成长汇总（概览、课时金额、学科学时、近6个月趋势、报告、评价）")
    @GetMapping("/my-students/{studentId}/archive")
    @RequireRole({UserContext.ROLE_TUTOR})
    public ApiResponse<StudentArchiveVO> studentArchive(@PathVariable Long studentId) {
        return ApiResponse.ok(orderService.studentArchive(UserContext.getUid(), studentId));
    }

    @Operation(summary = "智能推荐老师（按科目+价格+评分）")
    @GetMapping("/recommend")
    public ApiResponse<java.util.List<TutorVO>> recommend(@RequestParam(required = false) Long subjectId,
                                                          @RequestParam(required = false) BigDecimal priceMax,
                                                          @RequestParam(defaultValue = "3") int limit) {
        return ApiResponse.ok(tutorService.recommend(subjectId, priceMax, limit));
    }

    @Operation(summary = "推荐排序版（认证/评分/完课/信用 四维加权，带推荐分与推荐理由）")
    @GetMapping("/recommend-ranked")
    public ApiResponse<java.util.List<TutorVO>> recommendRanked(@RequestParam(required = false) Long subjectId,
                                                                @RequestParam(defaultValue = "3") int limit) {
        return ApiResponse.ok(tutorService.recommendRanked(subjectId, limit));
    }

    @Operation(summary = "推荐排序权重（公开，用于页面说明与论文）")
    @GetMapping("/recommend-weights")
    public ApiResponse<java.util.Map<String, Object>> recommendWeights() {
        return ApiResponse.ok(tutorService.recommendWeights());
    }

    @Operation(summary = "家教信息详情（公开）")
    @GetMapping("/{id}")
    public ApiResponse<TutorVO> detail(@PathVariable Long id) {
        return ApiResponse.ok(tutorService.detail(id));
    }

    @Operation(summary = "当前老师自己的家教信息（含待审核/未通过，未发布返回 null）")
    @GetMapping("/mine")
    @RequireRole({UserContext.ROLE_TUTOR})
    public ApiResponse<TutorVO> mine() {
        return ApiResponse.ok(tutorService.mine(UserContext.getUid()));
    }

    @Operation(summary = "老师发布家教信息")
    @PostMapping
    @RequireRole({UserContext.ROLE_TUTOR})
    public ApiResponse<Long> publish(@RequestBody TutorEntity tutor) {
        return ApiResponse.ok(tutorService.publish(UserContext.getUid(), tutor));
    }

    @Operation(summary = "老师编辑家教信息（重新进入待审核）")
    @PutMapping("/{id}")
    @RequireRole({UserContext.ROLE_TUTOR})
    public ApiResponse<Void> update(@PathVariable Long id, @RequestBody TutorEntity tutor) {
        tutor.setId(id);
        tutorService.update(UserContext.getUid(), tutor);
        return ApiResponse.ok();
    }

    @Operation(summary = "老师主动下架家教信息（有进行中订单时前端二次确认后允许下架，已预约订单继续履约）")
    @PutMapping("/{id}/offline")
    @RequireRole({UserContext.ROLE_TUTOR})
    public ApiResponse<Void> offline(@PathVariable Long id) {
        tutorService.offline(UserContext.getUid(), id);
        return ApiResponse.ok();
    }

    @Operation(summary = "老师重新上架家教信息（下架后改过资料需重新审核）")
    @PutMapping("/{id}/online")
    @RequireRole({UserContext.ROLE_TUTOR})
    public ApiResponse<Void> online(@PathVariable Long id) {
        tutorService.online(UserContext.getUid(), id);
        return ApiResponse.ok();
    }
}
