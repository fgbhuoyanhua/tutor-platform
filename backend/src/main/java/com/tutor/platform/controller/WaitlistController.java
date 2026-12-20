package com.tutor.platform.controller;

import com.tutor.platform.common.ApiResponse;
import com.tutor.platform.common.UserContext;
import com.tutor.platform.dto.WaitlistCreateDTO;
import com.tutor.platform.security.RequireRole;
import com.tutor.platform.service.WaitlistService;
import com.tutor.platform.vo.WaitlistSlotVO;
import com.tutor.platform.vo.WaitlistVO;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/** 时段候补队列（仅学生） */
@Tag(name = "候补队列")
@RestController
@RequestMapping("/api/waitlist")
@RequiredArgsConstructor
public class WaitlistController {

    private final WaitlistService waitlistService;

    @Operation(summary = "加入候补（时段已被占用时才允许）")
    @PostMapping
    @RequireRole({UserContext.ROLE_STUDENT})
    public ApiResponse<Long> join(@RequestBody WaitlistCreateDTO dto) {
        return ApiResponse.ok(waitlistService.join(UserContext.getUid(), dto));
    }

    @Operation(summary = "我的候补列表")
    @GetMapping("/my")
    @RequireRole({UserContext.ROLE_STUDENT})
    public ApiResponse<List<WaitlistVO>> my() {
        return ApiResponse.ok(waitlistService.my(UserContext.getUid()));
    }

    @Operation(summary = "当前学生可候补的已占用时段（未来30天）")
    @GetMapping("/available-slots")
    @RequireRole({UserContext.ROLE_STUDENT})
    public ApiResponse<List<WaitlistSlotVO>> availableSlots(@RequestParam Long tutorId) {
        return ApiResponse.ok(waitlistService.availableSlots(UserContext.getUid(), tutorId));
    }

    @Operation(summary = "老师端/管理员候补队列（老师只看自己，管理员可指定或查全部）")
    @GetMapping("/tutor-list")
    @RequireRole({UserContext.ROLE_TUTOR, UserContext.ROLE_ADMIN})
    public ApiResponse<List<WaitlistVO>> tutorList(@RequestParam(required = false) Long tutorUserId) {
        return ApiResponse.ok(waitlistService.tutorList(UserContext.getUid(), UserContext.getRole(), tutorUserId));
    }

    @Operation(summary = "取消我的候补（等待中/已通知可取消）")
    @DeleteMapping("/{id}")
    @RequireRole({UserContext.ROLE_STUDENT})
    public ApiResponse<Void> cancel(@PathVariable Long id) {
        waitlistService.cancel(UserContext.getUid(), id);
        return ApiResponse.ok();
    }
}