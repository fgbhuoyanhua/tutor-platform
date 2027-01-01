package com.tutor.platform.controller;

import com.tutor.platform.common.ApiResponse;
import com.tutor.platform.common.UserContext;
import com.tutor.platform.dto.TutorAvailabilityBatchExceptionDTO;
import com.tutor.platform.dto.TutorAvailabilityExceptionDTO;
import com.tutor.platform.dto.TutorAvailabilitySaveDTO;
import com.tutor.platform.security.RequireRole;
import com.tutor.platform.service.TutorAvailabilityService;
import com.tutor.platform.vo.TutorAvailabilityVO;
import com.tutor.platform.vo.TutorSlotVO;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 教师可授课时间管理（一期）：老师私有读写 + 公开只读区间查询
 * 注意：JwtInterceptor 的 publicGet 已排除 /api/tutors/availability，未登录访问私有接口返回 401
 */
@Tag(name = "教师可授课时间")
@RestController
@RequestMapping("/api/tutors")
@RequiredArgsConstructor
public class TutorAvailabilityController {

    private final TutorAvailabilityService tutorAvailabilityService;

    @Operation(summary = "老师获取自己的可授课时间（周模板+日期例外+未来30天未完成订单计数）")
    @GetMapping("/availability")
    @RequireRole({UserContext.ROLE_TUTOR})
    public ApiResponse<TutorAvailabilityVO> getMyAvailability() {
        return ApiResponse.ok(tutorAvailabilityService.getMyAvailability(UserContext.getUid()));
    }

    @Operation(summary = "老师保存周可授课模板（恰好28条，完整替换）")
    @PutMapping("/availability")
    @RequireRole({UserContext.ROLE_TUTOR})
    public ApiResponse<TutorAvailabilityVO> saveMyAvailability(@RequestBody TutorAvailabilitySaveDTO dto) {
        return ApiResponse.ok(tutorAvailabilityService.saveMyAvailability(UserContext.getUid(), dto));
    }

    @Operation(summary = "老师新增/更新日期例外（同日期时段覆盖更新）")
    @PutMapping("/availability/exceptions")
    @RequireRole({UserContext.ROLE_TUTOR})
    public ApiResponse<TutorAvailabilityVO> saveException(@RequestBody TutorAvailabilityExceptionDTO dto) {
        return ApiResponse.ok(tutorAvailabilityService.saveException(UserContext.getUid(), dto));
    }

    @Operation(summary = "老师批量设置日期例外（批量节假日/连续停课，区间×指定时段或四档全部）")
    @PutMapping("/availability/exceptions/batch")
    @RequireRole({UserContext.ROLE_TUTOR})
    public ApiResponse<TutorAvailabilityVO> saveExceptionBatch(@RequestBody TutorAvailabilityBatchExceptionDTO dto) {
        return ApiResponse.ok(tutorAvailabilityService.saveExceptionBatch(UserContext.getUid(), dto));
    }

    @Operation(summary = "老师删除日期例外（不存在返回404）")
    @DeleteMapping("/availability/exceptions")
    @RequireRole({UserContext.ROLE_TUTOR})
    public ApiResponse<TutorAvailabilityVO> deleteException(@RequestParam("date") String date,
                                                           @RequestParam("timeSlot") String timeSlot) {
        return ApiResponse.ok(tutorAvailabilityService.deleteException(UserContext.getUid(), date, timeSlot));
    }

    @Operation(summary = "老师清理自己的过期日期例外（仅删除今天之前的例外）")
    @DeleteMapping("/availability/exceptions/expired")
    @RequireRole({UserContext.ROLE_TUTOR})
    public ApiResponse<Integer> cleanupExpiredExceptions() {
        return ApiResponse.ok(tutorAvailabilityService.cleanupExpiredExceptions(UserContext.getUid()));
    }

    @Operation(summary = "公开查询老师指定日期区间每日可约时段（只读，不返回备注/模板细节）")
    @GetMapping("/{tutorUserId}/available-slots")
    public ApiResponse<List<TutorSlotVO>> getAvailableSlots(@PathVariable("tutorUserId") Long tutorUserId,
                                                           @RequestParam("startDate") String startDate,
                                                           @RequestParam("endDate") String endDate) {
        return ApiResponse.ok(tutorAvailabilityService.getAvailableSlots(tutorUserId, startDate, endDate));
    }
}
