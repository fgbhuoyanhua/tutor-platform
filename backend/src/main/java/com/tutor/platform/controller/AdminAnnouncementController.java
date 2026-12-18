package com.tutor.platform.controller;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.tutor.platform.common.ApiResponse;
import com.tutor.platform.common.PageResult;
import com.tutor.platform.common.UserContext;
import com.tutor.platform.dto.AnnouncementSaveDTO;
import com.tutor.platform.entity.AnnouncementEntity;
import com.tutor.platform.security.AdminLog;
import com.tutor.platform.security.RequireRole;
import com.tutor.platform.service.AnnouncementService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

/** 管理员：系统公告管理 */
@Tag(name = "管理员·系统公告")
@RestController
@RequestMapping("/api/admin/announcements")
@RequiredArgsConstructor
public class AdminAnnouncementController {

    private final AnnouncementService announcementService;

    @Operation(summary = "公告列表（全部状态，可按 status 筛选）")
    @GetMapping
    @RequireRole({UserContext.ROLE_ADMIN})
    public ApiResponse<PageResult<AnnouncementEntity>> page(@RequestParam(required = false) Integer status,
                                                            @RequestParam(defaultValue = "1") long page,
                                                            @RequestParam(defaultValue = "10") long size) {
        IPage<AnnouncementEntity> p = announcementService.adminPage(status, page, size);
        return ApiResponse.ok(PageResult.of(p));
    }

    @Operation(summary = "新增公告（默认草稿，需再发布）")
    @PostMapping
    @RequireRole({UserContext.ROLE_ADMIN})
    @AdminLog(action = "公告管理-新增", targetType = "announcement", detail = "'新增系统公告'")
    public ApiResponse<Long> create(@RequestBody AnnouncementSaveDTO dto) {
        return ApiResponse.ok(announcementService.create(UserContext.getUid(), dto));
    }

    @Operation(summary = "编辑公告标题/内容/置顶")
    @PutMapping("/{id}")
    @RequireRole({UserContext.ROLE_ADMIN})
    @AdminLog(action = "公告管理-编辑", targetType = "announcement", target = "#id", detail = "'编辑公告 #' + #id")
    public ApiResponse<Void> update(@PathVariable Long id, @RequestBody AnnouncementSaveDTO dto) {
        announcementService.update(id, dto);
        return ApiResponse.ok();
    }

    @Operation(summary = "发布 / 下线公告（status=1 发布，0 下线为草稿）")
    @PutMapping("/{id}/status")
    @RequireRole({UserContext.ROLE_ADMIN})
    @AdminLog(action = "公告管理-状态变更", targetType = "announcement", target = "#id",
            detail = "#status == 1 ? '发布公告' : '下线公告'")
    public ApiResponse<Void> changeStatus(@PathVariable Long id, @RequestParam Integer status) {
        announcementService.changeStatus(id, status);
        return ApiResponse.ok();
    }

    @Operation(summary = "删除公告")
    @DeleteMapping("/{id}")
    @RequireRole({UserContext.ROLE_ADMIN})
    @AdminLog(action = "公告管理-删除", targetType = "announcement", target = "#id", detail = "'删除公告 #' + #id")
    public ApiResponse<Void> delete(@PathVariable Long id) {
        announcementService.delete(id);
        return ApiResponse.ok();
    }
}