package com.tutor.platform.controller;

import com.tutor.platform.common.ApiResponse;
import com.tutor.platform.common.UserContext;
import com.tutor.platform.realtime.RealtimeTicketService;
import com.tutor.platform.vo.RealtimeTicketVO;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 实时消息与通知（WebSocket 一期）HTTP 接口：签发一次性连接票据。
 * 走现有 JWT 鉴权（/api/** 拦截器），不加入任何公开白名单。
 */
@Tag(name = "实时消息")
@RestController
@RequestMapping("/api/realtime")
@RequiredArgsConstructor
public class RealtimeController {

    private final RealtimeTicketService realtimeTicketService;

    @Operation(summary = "获取 WebSocket 一次性连接票据（默认 60 秒有效，仅可使用一次）")
    @PostMapping("/ticket")
    public ApiResponse<RealtimeTicketVO> ticket() {
        return ApiResponse.ok(realtimeTicketService.issue(UserContext.getUid()));
    }
}
