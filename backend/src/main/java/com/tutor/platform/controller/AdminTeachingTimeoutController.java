package com.tutor.platform.controller;

import com.tutor.platform.common.ApiResponse;
import com.tutor.platform.common.UserContext;
import com.tutor.platform.security.AdminLog;
import com.tutor.platform.security.RequireRole;
import com.tutor.platform.service.TeachingTimeoutService;
import com.tutor.platform.vo.OrderVO;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 管理员：授课中（status=2）超时未确认兜底。
 *
 * <p>与 {@link AdminOrderTimeoutController} 分开：
 * 旧接口 {@code /pending-intervention} 只查 status=0 的语义保持不变；
 * 本 Controller 只处理授课中订单的「满 intervention-after 待确认列表」与「代确认完成」。
 */
@Tag(name = "管理员·授课超时待确认")
@RestController
@RequestMapping("/api/admin/orders")
@RequiredArgsConstructor
public class AdminTeachingTimeoutController {

    private final TeachingTimeoutService teachingTimeoutService;

    @Operation(summary = "授课超时待确认列表（status=2 且开始授课已满 intervention-after）")
    @GetMapping("/teaching-pending")
    @RequireRole({UserContext.ROLE_ADMIN})
    public ApiResponse<List<OrderVO>> teachingPending(@RequestParam(defaultValue = "200") int limit) {
        return ApiResponse.ok(teachingTimeoutService.teachingPending(limit));
    }

    @Operation(summary = "管理员代确认完成授课（CAS 2→3，finish_source=admin，计收入与信用并通知双方）")
    @PutMapping("/{id}/teaching-finish")
    @RequireRole({UserContext.ROLE_ADMIN})
    @AdminLog(action = "授课超时-代确认完成", targetType = "appointment", target = "#id",
            detail = "'授课超时管理员代确认完成，订单 #' + #id")
    public ApiResponse<Void> finishTeaching(@PathVariable Long id) {
        teachingTimeoutService.finishTeachingByAdmin(id, UserContext.getUid());
        return ApiResponse.ok();
    }
}
