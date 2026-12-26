package com.tutor.platform.service;

import com.tutor.platform.dto.PasswordUpdateDTO;
import com.tutor.platform.dto.ProfileUpdateDTO;
import com.tutor.platform.dto.SecurityQuestionUpdateDTO;
import org.springframework.core.io.Resource;
import org.springframework.web.multipart.MultipartFile;

/**
 * 用户服务：个人资料维护、密码修改、头像上传读取
 */
public interface UserService {

    /** 修改个人资料（真实姓名/头像/地区），uid 由调用方从登录上下文取 */
    void updateProfile(Long uid, ProfileUpdateDTO dto);

    /** 查询当前登录用户资料 */
    com.tutor.platform.entity.UserEntity currentProfile(Long uid);

    /** 修改密码：校验原密码后更新 */
    void updatePassword(Long uid, PasswordUpdateDTO dto);

    /** 设置或修改密保问题与答案：校验当前密码后更新，答案 BCrypt 存储 */
    void updateSecurityQuestion(Long uid, SecurityQuestionUpdateDTO dto);

    /**
     * 管理员重置指定用户密码：生成一次性 8 位临时密码并返回。
     * 不能重置自己的密码；目标用户被禁用也允许重置。
     */
    String resetPasswordByAdmin(Long userId, Long adminId);

    /** 上传头像（≤5MB，仅 jpg/jpeg/png），返回相对访问路径，并删除旧头像文件 */
    String uploadAvatar(Long uid, MultipartFile file);

    /** 读取头像文件（登录后可读他人头像），文件名与目录双重校验防穿越 */
    Resource loadAvatar(Long ownerUserId, String fileName);
}
