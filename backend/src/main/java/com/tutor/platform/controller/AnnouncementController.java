package com.tutor.platform.controller;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.tutor.platform.common.ApiResponse;
import com.tutor.platform.common.PageResult;
import com.tutor.platform.common.UserContext;
import com.tutor.platform.entity.AnnouncementEntity;
import com.tutor.platform.service.AnnouncementService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

/** 系统公告（公开，仅返回已发布） */
@Tag(name = "系统公告")
@RestController
@RequestMapping("/api/announcements")
@RequiredArgsConstructor
public class AnnouncementController {

    private final AnnouncementService announcementService;

    @Operation(summary = "已发布公告分页列表（置顶优先，公开）")
    @GetMapping
    public ApiResponse<PageResult<AnnouncementEntity>> page(@RequestParam(defaultValue = "1") long page,
                                                            @RequestParam(defaultValue = "10") long size) {
        IPage<AnnouncementEntity> p = announcementService.pagePublished(page, size, UserContext.getUid());
        return ApiResponse.ok(PageResult.of(p));
    }

    @Operation(summary = "当前用户未读已发布公告数")
    @GetMapping("/unread-count")
    public ApiResponse<Long> unreadCount() {
        return ApiResponse.ok(announcementService.unreadCount(UserContext.getUid()));
    }

    @Operation(summary = "公告详情（仅已发布，草稿按 404 处理）")
    @GetMapping("/{id}")
    public ApiResponse<AnnouncementEntity> detail(@PathVariable Long id) {
        return ApiResponse.ok(announcementService.detailPublished(id, UserContext.getUid()));
    }

    @Operation(summary = "标记单条公告已读")
    @PutMapping("/{id}/read")
    public ApiResponse<Void> markRead(@PathVariable Long id) {
        announcementService.markRead(UserContext.getUid(), id);
        return ApiResponse.ok();
    }

    @Operation(summary = "全部公告标记已读")
    @PutMapping("/read-all")
    public ApiResponse<Void> markAllRead() {
        announcementService.markAllRead(UserContext.getUid());
        return ApiResponse.ok();
    }
}