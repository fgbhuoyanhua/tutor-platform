package com.tutor.platform.controller;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.tutor.platform.common.ApiResponse;
import com.tutor.platform.common.PageResult;
import com.tutor.platform.common.RateLimitService;
import com.tutor.platform.common.UserContext;
import com.tutor.platform.dto.AppointmentCreateDTO;
import com.tutor.platform.dto.RescheduleDTO;
import com.tutor.platform.security.RequireRole;
import com.tutor.platform.service.OrderService;
import com.tutor.platform.vo.OrderVO;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;

/**
 * 预约订单接口：学生提交/取消/完成，老师接单/拒绝，双方查列表
 */
@Tag(name = "预约订单")
@RestController
@RequestMapping("/api/appointments")
@RequiredArgsConstructor
public class OrderController {

    private final OrderService orderService;
    private final RateLimitService rateLimitService;

    @Operation(summary = "我的订单列表（按角色：学生看发的，老师看收到的）")
    @GetMapping
    public ApiResponse<PageResult<OrderVO>> list(
            @RequestParam(defaultValue = "1") long page,
            @RequestParam(defaultValue = "10") long size,
            @RequestParam(required = false) Integer status,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate startDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate endDate,
            @RequestParam(required = false) Long studentId,
            @RequestParam(required = false) String keyword) {
        IPage<OrderVO> p = orderService.pageList(UserContext.getUid(), UserContext.getRole(),
                page, size, status, startDate, endDate, studentId, keyword);
        return ApiResponse.ok(PageResult.of(p));
    }

    @Operation(summary = "学生提交预约")
    @PostMapping
    @RequireRole({UserContext.ROLE_STUDENT})
    public ApiResponse<Long> create(@Valid @RequestBody AppointmentCreateDTO dto,
                                    HttpServletRequest request) {
        rateLimitService.checkOrder(UserContext.getUid(), request);
        return ApiResponse.ok(orderService.create(UserContext.getUid(), dto));
    }

    @Operation(summary = "老师接单确认")
    @PutMapping("/{id}/confirm")
    @RequireRole({UserContext.ROLE_TUTOR})
    public ApiResponse<Void> confirm(@PathVariable Long id) {
        orderService.confirm(id, UserContext.getUid());
        return ApiResponse.ok();
    }

    @Operation(summary = "老师拒绝预约")
    @PutMapping("/{id}/reject")
    @RequireRole({UserContext.ROLE_TUTOR})
    public ApiResponse<Void> reject(@PathVariable Long id,
                                   @RequestParam(required = false) String reason) {
        orderService.reject(id, UserContext.getUid(), reason);
        return ApiResponse.ok();
    }

    @Operation(summary = "老师开始授课（已预约→授课中）")
    @PutMapping("/{id}/start")
    @RequireRole({UserContext.ROLE_TUTOR})
    public ApiResponse<Void> start(@PathVariable Long id) {
        orderService.start(id, UserContext.getUid());
        return ApiResponse.ok();
    }

    @Operation(summary = "学生取消预约（仅待确认）")
    @PutMapping("/{id}/cancel")
    @RequireRole({UserContext.ROLE_STUDENT})
    public ApiResponse<Void> cancel(@PathVariable Long id) {
        orderService.cancel(id, UserContext.getUid());
        return ApiResponse.ok();
    }

    @Operation(summary = "学生确认完成授课")
    @PutMapping("/{id}/finish")
    @RequireRole({UserContext.ROLE_STUDENT})
    public ApiResponse<Void> finish(@PathVariable Long id) {
        orderService.finish(id, UserContext.getUid());
        return ApiResponse.ok();
    }

    @Operation(summary = "学生申请调课")
    @PostMapping("/{id}/reschedule")
    @RequireRole({UserContext.ROLE_STUDENT})
    public ApiResponse<Void> rescheduleRequest(@PathVariable Long id, @Valid @RequestBody RescheduleDTO dto) {
        orderService.rescheduleRequest(id, UserContext.getUid(), dto.getNewDate(), dto.getNewSlot());
        return ApiResponse.ok();
    }

    @Operation(summary = "老师同意调课")
    @PutMapping("/{id}/reschedule/accept")
    @RequireRole({UserContext.ROLE_TUTOR})
    public ApiResponse<Void> rescheduleAccept(@PathVariable Long id) {
        orderService.rescheduleAccept(id, UserContext.getUid());
        return ApiResponse.ok();
    }

    @Operation(summary = "老师拒绝调课")
    @PutMapping("/{id}/reschedule/reject")
    @RequireRole({UserContext.ROLE_TUTOR})
    public ApiResponse<Void> rescheduleReject(@PathVariable Long id,
                                              @RequestParam(required = false) String reason) {
        orderService.rescheduleReject(id, UserContext.getUid(), reason);
        return ApiResponse.ok();
    }

    @Operation(summary = "学生导出指定月份课程表（iCalendar .ics）")
    @GetMapping("/calendar/export")
    @RequireRole({UserContext.ROLE_STUDENT})
    public ResponseEntity<byte[]> exportCalendar(@RequestParam(required = false) String month) {
        Long uid = UserContext.getUid();
        String ics = orderService.exportCalendarIcs(uid, month);
        String name = "courses-" + uid + "-" + month + ".ics";
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + name + "\"")
                .contentType(new MediaType("text", "calendar", StandardCharsets.UTF_8))
                .body(ics.getBytes(StandardCharsets.UTF_8));
    }

    @Operation(summary = "老师导出指定月份授课日历（iCalendar .ics）")
    @GetMapping("/teaching-calendar/export")
    @RequireRole({UserContext.ROLE_TUTOR})
    public ResponseEntity<byte[]> exportTeachingCalendar(@RequestParam(required = false) String month) {
        Long uid = UserContext.getUid();
        String ics = orderService.exportTeachingCalendarIcs(uid, month);
        String name = "teaching-courses-" + uid + "-" + month + ".ics";
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + name + "\"")
                .contentType(new MediaType("text", "calendar", StandardCharsets.UTF_8))
                .body(ics.getBytes(StandardCharsets.UTF_8));
    }
}
