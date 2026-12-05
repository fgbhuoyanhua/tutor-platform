package com.tutor.platform.controller;

import com.tutor.platform.common.ApiResponse;
import com.tutor.platform.common.UserContext;
import com.tutor.platform.security.AdminLog;
import com.tutor.platform.security.RequireRole;
import com.tutor.platform.service.OrderTimeoutService;
import com.tutor.platform.vo.OrderVO;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * 管理员：老师超时未确认的待介入订单。
 *
 * <p>三个动作都会由 {@link AdminLog} 切面写入 admin_log。
 */
@Tag(name = "管理员·待介入订单")
@RestController
@RequestMapping("/api/admin/orders")
@RequiredArgsConstructor
public class AdminOrderTimeoutController {

    private final OrderTimeoutService orderTimeoutService;

    @Operation(summary = "待介入订单列表（status=0 且超过 T3）")
    @GetMapping("/pending-intervention")
    @RequireRole({UserContext.ROLE_ADMIN})
    public ApiResponse<List<OrderVO>> pending(@RequestParam(defaultValue = "200") int limit) {
        return ApiResponse.ok(orderTimeoutService.pendingIntervention(limit));
    }

    @Operation(summary = "再催一次：给老师发站内提醒")
    @PutMapping("/{id}/remind")
    @RequireRole({UserContext.ROLE_ADMIN})
    @AdminLog(action = "待介入订单-再催一次", targetType = "appointment", target = "#id",
            detail = "'再次提醒老师处理订单 #' + #id")
    public ApiResponse<Void> remind(@PathVariable Long id) {
        orderTimeoutService.remindByAdmin(id, UserContext.getUid());
        return ApiResponse.ok();
    }

    @Operation(summary = "代取消：需填写理由，复用 0→4")
    @PutMapping("/{id}/cancel")
    @RequireRole({UserContext.ROLE_ADMIN})
    @AdminLog(action = "待介入订单-代取消", targetType = "appointment", target = "#id",
            detail = "'代取消，理由：' + #reason")
    public ApiResponse<Void> cancel(@PathVariable Long id, @RequestParam String reason) {
        orderTimeoutService.cancelByAdmin(id, reason, UserContext.getUid());
        return ApiResponse.ok();
    }

    @Operation(summary = "记一次违规警告（tutor_violation type=2）")
    @PutMapping("/{id}/violation")
    @RequireRole({UserContext.ROLE_ADMIN})
    @AdminLog(action = "待介入订单-记违规", targetType = "appointment", target = "#id",
            detail = "'超时未确认，记一次违规警告（订单 #' + #id + '）'")
    public ApiResponse<Void> violation(@PathVariable Long id) {
        orderTimeoutService.recordViolationByAdmin(id, UserContext.getUid());
        return ApiResponse.ok();
    }
}
