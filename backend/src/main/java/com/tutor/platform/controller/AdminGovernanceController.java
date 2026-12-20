package com.tutor.platform.controller;

import com.tutor.platform.common.ApiResponse;
import com.tutor.platform.common.UserContext;
import com.tutor.platform.security.AdminLog;
import com.tutor.platform.security.RequireRole;
import com.tutor.platform.service.GovernanceService;
import com.tutor.platform.vo.ComplaintVO;
import com.tutor.platform.vo.TutorViolationVO;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * 管理员：投诉处理 + 推荐权重查看
 */
@Tag(name = "管理员·治理")
@RestController
@RequestMapping("/api/admin")
@RequiredArgsConstructor
public class AdminGovernanceController {

    private final GovernanceService governanceService;

    @Operation(summary = "投诉列表（status 为空查全部）")
    @GetMapping("/complaints")
    @RequireRole({UserContext.ROLE_ADMIN})
    public ApiResponse<List<ComplaintVO>> list(@RequestParam(required = false) Integer status) {
        return ApiResponse.ok(governanceService.adminComplaints(status));
    }

    @Operation(summary = "处理投诉：成立（扣信用分）/ 驳回（必填说明）")
    @PutMapping("/complaints/{id}/handle")
    @RequireRole({UserContext.ROLE_ADMIN})
    @AdminLog(action = "处理投诉", targetType = "complaint", target = "#id",
            detail = "#accept ? '投诉成立，扣分' : '投诉驳回'")
    public ApiResponse<Void> handle(@PathVariable Long id,
                                    @RequestParam boolean accept,
                                    @RequestParam(required = false) Integer deduct,
                                    @RequestParam(required = false) String note) {
        governanceService.handleComplaint(id, accept, deduct, note, UserContext.getUid());
        return ApiResponse.ok();
    }

    @Operation(summary = "老师违规记录列表（tutorId 为空查全部）")
    @GetMapping("/violations")
    @RequireRole({UserContext.ROLE_ADMIN})
    public ApiResponse<List<TutorViolationVO>> violations(@RequestParam(required = false) Long tutorId,
                                                          @RequestParam(required = false) Integer limit) {
        return ApiResponse.ok(governanceService.violations(tutorId, limit));
    }

    @Operation(summary = "管理员撤销一条有效违规记录（恢复对应信用分，不自动回退当月处罚档位）")
    @PutMapping("/violations/{id}/revoke")
    @RequireRole({UserContext.ROLE_ADMIN})
    @AdminLog(action = "撤销违规记录", targetType = "violation", target = "#id", detail = "#reason")
    public ApiResponse<Void> revokeViolation(@PathVariable Long id,
                                             @RequestParam String reason) {
        governanceService.revokeViolation(id, reason, UserContext.getUid());
        return ApiResponse.ok();
    }

    @Operation(summary = "管理员调整老师信用分（-50~50，必填原因）")
    @PutMapping("/users/{id}/credit")
    @RequireRole({UserContext.ROLE_ADMIN})
    @AdminLog(action = "调整信用分", targetType = "user", target = "#id",
            detail = "'调整信用分 ' + #delta + '，原因：' + #reason")
    public ApiResponse<Void> adjustCredit(@PathVariable Long id,
                                          @RequestParam int delta,
                                          @RequestParam String reason) {
        governanceService.adjustCredit(id, delta, reason, UserContext.getUid());
        return ApiResponse.ok();
    }
}
