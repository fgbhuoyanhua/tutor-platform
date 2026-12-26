package com.tutor.platform.service.impl;

import com.tutor.platform.common.BizException;
import com.tutor.platform.common.SecurityAnswerUtil;
import com.tutor.platform.dto.PasswordUpdateDTO;
import com.tutor.platform.dto.ProfileUpdateDTO;
import com.tutor.platform.dto.SecurityQuestionUpdateDTO;
import com.tutor.platform.entity.UserEntity;
import com.tutor.platform.mapper.UserMapper;
import com.tutor.platform.security.UserStatusCache;
import com.tutor.platform.service.UserService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

/**
 * 用户服务实现：资料修改、密码修改、头像上传读取
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class UserServiceImpl implements UserService {

    private static final BCryptPasswordEncoder ENCODER = new BCryptPasswordEncoder();
    private static final SecureRandom SECURE_RANDOM = new SecureRandom();
    /** 临时密码字符集：去掉 0/O、1/I/l 等易混淆字符，仍是字母数字组合 */
    private static final char[] TEMP_PASSWORD_CHARS =
            "ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnpqrstuvwxyz23456789".toCharArray();
    private static final int TEMP_PASSWORD_LENGTH = 8;

    private static final int MAX_AVATAR_SIZE = 5 * 1024 * 1024;
    private static final List<String> ALLOWED_AVATAR_EXT = Arrays.asList("jpg", "jpeg", "png");
    private static final String AVATAR_DIR = "avatar";
    private static final String AVATAR_URL_PREFIX = "/api/users/avatar/";
    /** 服务端生成的文件名：32 位十六进制 UUID + 图片后缀，天然不含路径分隔符 */
    private static final String AVATAR_FILE_PATTERN = "^[a-f0-9]{32}\\.(jpg|jpeg|png)$";

    private final UserMapper userMapper;
    private final UserStatusCache userStatusCache;

    @Value("${app.upload.dir}")
    private String uploadDir;

    @Override
    public void updateProfile(Long uid, ProfileUpdateDTO dto) {
        UserEntity user = userMapper.selectById(uid);
        if (user == null) {
            throw new BizException(404, "用户不存在");
        }
        UserEntity upd = new UserEntity();
        upd.setId(uid);
        if (StringUtils.hasText(dto.getRealName())) {
            upd.setRealName(dto.getRealName());
        }
        if (StringUtils.hasText(dto.getAvatar())) {
            upd.setAvatar(dto.getAvatar());
        }
        if (dto.getRegion() != null) {
            upd.setRegion(dto.getRegion().trim());
        }
        userMapper.updateById(upd);
    }

    @Override
    public UserEntity currentProfile(Long uid) {
        UserEntity user = userMapper.selectById(uid);
        if (user == null) {
            throw new BizException(404, "用户不存在");
        }
        return user;
    }

    @Override
    public String uploadAvatar(Long uid, MultipartFile file) {
        if (file == null || file.isEmpty() || file.getSize() <= 0) {
            throw new BizException(400, "请选择要上传的头像图片");
        }
        if (file.getSize() > MAX_AVATAR_SIZE) {
            throw new BizException(400, "头像不能超过 5MB");
        }
        String original = file.getOriginalFilename();
        String ext = "";
        if (original != null && original.contains(".")) {
            ext = original.substring(original.lastIndexOf('.') + 1).toLowerCase();
        }
        if (!ALLOWED_AVATAR_EXT.contains(ext)) {
            throw new BizException(400, "仅支持 JPG、PNG 格式的头像");
        }
        UserEntity user = userMapper.selectById(uid);
        if (user == null) {
            throw new BizException(404, "用户不存在");
        }

        // 文件名由服务端生成，不采用客户端文件名，避免路径穿越与同名覆盖
        String fileName = UUID.randomUUID().toString().replace("-", "") + "." + ext;
        Path dir = Paths.get(uploadDir, AVATAR_DIR, String.valueOf(uid)).toAbsolutePath().normalize();
        try {
            Files.createDirectories(dir);
            Path target = dir.resolve(fileName).normalize();
            if (!target.startsWith(dir)) {
                throw new BizException(400, "头像文件路径不合法");
            }
            file.transferTo(target.toFile());
        } catch (IOException e) {
            log.error("头像保存失败: {}", e.getMessage());
            throw new BizException(500, "头像保存失败，请稍后重试");
        }

        String url = AVATAR_URL_PREFIX + uid + "/" + fileName;
        UserEntity upd = new UserEntity();
        upd.setId(uid);
        upd.setAvatar(url);
        userMapper.updateById(upd);

        // 写库成功后再删旧文件，避免新文件失败时把旧头像也删了
        deleteOldAvatar(user.getAvatar(), uid);
        return url;
    }

    @Override
    public Resource loadAvatar(Long ownerUserId, String fileName) {
        if (ownerUserId == null || !StringUtils.hasText(fileName) || !fileName.matches(AVATAR_FILE_PATTERN)) {
            throw new BizException(404, "头像不存在");
        }
        Path base = Paths.get(uploadDir, AVATAR_DIR).toAbsolutePath().normalize();
        Path target = base.resolve(ownerUserId.toString()).resolve(fileName).normalize();
        // 双重校验：文件名正则已挡住分隔符，这里再用 normalize 后的 startsWith 兜底
        if (!target.startsWith(base) || !Files.exists(target) || Files.isDirectory(target)) {
            throw new BizException(404, "头像不存在");
        }
        return new FileSystemResource(target);
    }

    /** 覆盖上传时删除旧头像，只删本用户 avatar 目录下符合命名规则的文件 */
    private void deleteOldAvatar(String oldAvatar, Long uid) {
        if (!StringUtils.hasText(oldAvatar)) {
            return;
        }
        String prefix = AVATAR_URL_PREFIX + uid + "/";
        if (!oldAvatar.startsWith(prefix)) {
            return;
        }
        String name = oldAvatar.substring(prefix.length());
        if (!name.matches(AVATAR_FILE_PATTERN)) {
            return;
        }
        Path base = Paths.get(uploadDir, AVATAR_DIR).toAbsolutePath().normalize();
        Path target = base.resolve(String.valueOf(uid)).resolve(name).normalize();
        if (!target.startsWith(base)) {
            return;
        }
        try {
            Files.deleteIfExists(target);
        } catch (IOException e) {
            log.warn("旧头像删除失败（不影响本次上传）: {}", e.getMessage());
        }
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void updatePassword(Long uid, PasswordUpdateDTO dto) {
        UserEntity user = userMapper.selectById(uid);
        if (user == null) {
            throw new BizException(404, "用户不存在");
        }
        if (!ENCODER.matches(dto.getOldPassword(), user.getPassword())) {
            throw new BizException(400, "原密码不正确");
        }
        if (ENCODER.matches(dto.getNewPassword(), user.getPassword())) {
            throw new BizException(400, "新密码不能与原密码相同");
        }
        UserEntity upd = new UserEntity();
        upd.setId(uid);
        upd.setPassword(ENCODER.encode(dto.getNewPassword()));
        userMapper.updateById(upd);
        // 旧 JWT 立即失效：原子自增版本并清理缓存，再让客户端用新密码重新登录
        userMapper.incrementTokenVersion(uid);
        userStatusCache.evict(uid);
    }

    @Override
    public void updateSecurityQuestion(Long uid, SecurityQuestionUpdateDTO dto) {
        UserEntity user = userMapper.selectById(uid);
        if (user == null) {
            throw new BizException(404, "用户不存在");
        }
        if (dto.getCurrentPassword() == null || !ENCODER.matches(dto.getCurrentPassword(), user.getPassword())) {
            throw new BizException(400, "当前密码不正确");
        }
        String question = dto.getSecurityQuestion() == null ? "" : dto.getSecurityQuestion().trim();
        if (question.length() < 2 || question.length() > 50) {
            throw new BizException(400, "密保问题长度必须为2-50位");
        }
        String rawAnswer = dto.getSecurityAnswer() == null ? "" : dto.getSecurityAnswer().trim();
        if (rawAnswer.length() < 2 || rawAnswer.length() > 30) {
            throw new BizException(400, "密保答案长度必须为2-30位");
        }
        UserEntity upd = new UserEntity();
        upd.setId(uid);
        upd.setSecurityQuestion(question);
        upd.setSecurityAnswer(SecurityAnswerUtil.encode(rawAnswer));
        userMapper.updateById(upd);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public String resetPasswordByAdmin(Long userId, Long adminId) {
        UserEntity user = userMapper.selectById(userId);
        if (user == null) {
            throw new BizException(404, "用户不存在");
        }
        if (adminId != null && adminId.equals(userId)) {
            throw new BizException(400, "请通过修改密码功能修改自己的密码");
        }
        String tempPassword = generateTempPassword();
        UserEntity upd = new UserEntity();
        upd.setId(userId);
        upd.setPassword(ENCODER.encode(tempPassword));
        userMapper.updateById(upd);
        // 管理员重置后同样让该用户已签发的旧 JWT 立即失效
        userMapper.incrementTokenVersion(userId);
        userStatusCache.evict(userId);
        return tempPassword;
    }

    private String generateTempPassword() {
        StringBuilder sb = new StringBuilder(TEMP_PASSWORD_LENGTH);
        for (int i = 0; i < TEMP_PASSWORD_LENGTH; i++) {
            sb.append(TEMP_PASSWORD_CHARS[SECURE_RANDOM.nextInt(TEMP_PASSWORD_CHARS.length)]);
        }
        return sb.toString();
    }
}
