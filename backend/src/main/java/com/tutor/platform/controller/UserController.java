package com.tutor.platform.controller;

import com.tutor.platform.common.ApiResponse;
import com.tutor.platform.common.UserContext;
import com.tutor.platform.dto.PasswordUpdateDTO;
import com.tutor.platform.dto.ProfileUpdateDTO;
import com.tutor.platform.dto.SecurityQuestionUpdateDTO;
import com.tutor.platform.service.UserService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

/**
 * 用户接口：个人资料维护、修改密码、头像上传读取（登录后所有角色可用）
 */
@Tag(name = "用户")
@RestController
@RequestMapping("/api/users")
@RequiredArgsConstructor
public class UserController {

    private final UserService userService;

    @Operation(summary = "当前登录用户资料（含地区）")
    @GetMapping("/profile")
    public ApiResponse<com.tutor.platform.entity.UserEntity> profile() {
        return ApiResponse.ok(userService.currentProfile(UserContext.getUid()));
    }

    @Operation(summary = "修改个人资料（真实姓名/头像/所在地区）")
    @PutMapping("/profile")
    public ApiResponse<Void> updateProfile(@Valid @RequestBody ProfileUpdateDTO dto) {
        userService.updateProfile(UserContext.getUid(), dto);
        return ApiResponse.ok();
    }

    @Operation(summary = "修改密码（需校验原密码）")
    @PutMapping("/password")
    public ApiResponse<Void> updatePassword(@Valid @RequestBody PasswordUpdateDTO dto) {
        userService.updatePassword(UserContext.getUid(), dto);
        return ApiResponse.ok();
    }

    @Operation(summary = "设置或修改密保问题与答案（需校验当前密码）")
    @PutMapping("/security-question")
    public ApiResponse<Void> updateSecurityQuestion(@Valid @RequestBody SecurityQuestionUpdateDTO dto) {
        userService.updateSecurityQuestion(UserContext.getUid(), dto);
        return ApiResponse.ok();
    }

    @Operation(summary = "上传头像（≤5MB，仅 jpg/jpeg/png）")
    @PostMapping(value = "/avatar", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ApiResponse<String> uploadAvatar(@RequestParam("file") MultipartFile file) {
        return ApiResponse.ok(userService.uploadAvatar(UserContext.getUid(), file));
    }

    @Operation(summary = "读取头像（登录后可读他人头像，图片 URL 支持 token 查询参数）")
    @GetMapping("/avatar/{ownerUserId}/{fileName}")
    public ResponseEntity<Resource> avatar(@PathVariable Long ownerUserId, @PathVariable String fileName) {
        Resource resource = userService.loadAvatar(ownerUserId, fileName);
        MediaType type = fileName.toLowerCase().endsWith(".png") ? MediaType.IMAGE_PNG : MediaType.IMAGE_JPEG;
        return ResponseEntity.ok()
                .contentType(type)
                .header(HttpHeaders.CACHE_CONTROL, "private, max-age=3600")
                .body(resource);
    }
}
