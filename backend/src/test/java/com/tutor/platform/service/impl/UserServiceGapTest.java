package com.tutor.platform.service.impl;

import com.tutor.platform.common.BizException;
import com.tutor.platform.common.SecurityAnswerUtil;
import com.tutor.platform.dto.SecurityQuestionUpdateDTO;
import com.tutor.platform.entity.UserEntity;
import com.tutor.platform.mapper.UserMapper;
import com.tutor.platform.security.UserStatusCache;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.multipart.MultipartFile;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class UserServiceGapTest {

    private static final Long UID = 1L;
    private static final String OLD_HASH = new BCryptPasswordEncoder(4).encode("oldpass");

    @TempDir
    Path tempDir;

    private UserMapper userMapper;
    private UserStatusCache statusCache;
    private UserServiceImpl service;
    private UserEntity user;

    @BeforeEach
    void setUp() {
        userMapper = mock(UserMapper.class);
        statusCache = mock(UserStatusCache.class);
        service = new UserServiceImpl(userMapper, statusCache);
        ReflectionTestUtils.setField(service, "uploadDir", tempDir.toString());
        user = new UserEntity();
        user.setId(UID);
        user.setUsername("student01");
        user.setPassword(OLD_HASH);
        when(userMapper.selectById(UID)).thenReturn(user);
    }

    @Test
    @DisplayName("uploadAvatar：null/空文件/零字节/无后缀/null 文件名/用户不存在均拒绝")
    void uploadAvatarValidationBranches() {
        BizException nullFile = assertThrows(BizException.class, () -> service.uploadAvatar(UID, null));
        assertEquals(400, nullFile.getCode());
        assertEquals("请选择要上传的头像图片", nullFile.getMessage());

        MockMultipartFile empty = new MockMultipartFile("file", "a.png", "image/png", new byte[0]);
        BizException emptyEx = assertThrows(BizException.class, () -> service.uploadAvatar(UID, empty));
        assertEquals("请选择要上传的头像图片", emptyEx.getMessage());

        MultipartFile zeroSize = mock(MultipartFile.class);
        when(zeroSize.isEmpty()).thenReturn(false);
        when(zeroSize.getSize()).thenReturn(0L);
        BizException zeroEx = assertThrows(BizException.class, () -> service.uploadAvatar(UID, zeroSize));
        assertEquals("请选择要上传的头像图片", zeroEx.getMessage());

        BizException nullName = assertThrows(BizException.class,
                () -> service.uploadAvatar(UID, new MockMultipartFile("file", null, "image/png", new byte[]{1})));
        assertEquals(400, nullName.getCode());
        assertEquals("仅支持 JPG、PNG 格式的头像", nullName.getMessage());

        BizException noExt = assertThrows(BizException.class,
                () -> service.uploadAvatar(UID, new MockMultipartFile("file", "avatar", "image/png", new byte[]{1})));
        assertEquals("仅支持 JPG、PNG 格式的头像", noExt.getMessage());

        when(userMapper.selectById(UID)).thenReturn(null);
        BizException noUser = assertThrows(BizException.class,
                () -> service.uploadAvatar(UID, new MockMultipartFile("file", "A.JPG", "image/jpeg", new byte[]{1})));
        assertEquals(404, noUser.getCode());
        assertEquals("用户不存在", noUser.getMessage());
    }

    @Test
    @DisplayName("uploadAvatar：目录创建 IO 失败返回 500 且不写库")
    void uploadAvatarWriteFailureReturns500() throws Exception {
        Path avatarDir = tempDir.resolve("avatar");
        Files.createDirectories(avatarDir);
        Files.write(avatarDir.resolve("1"), new byte[]{1});

        BizException error = assertThrows(BizException.class,
                () -> service.uploadAvatar(UID, new MockMultipartFile("file", "a.png", "image/png", new byte[]{1})));

        assertEquals(500, error.getCode());
        assertEquals("头像保存失败，请稍后重试", error.getMessage());
        verify(userMapper, never()).updateById(any(UserEntity.class));
    }

    @Test
    @DisplayName("uploadAvatar：旧头像为空/非本用户前缀/非法文件名均安全跳过，成功写新头像")
    void uploadAvatarOldAvatarSkipBranches() throws Exception {
        user.setAvatar(" ");
        String url = service.uploadAvatar(UID, new MockMultipartFile("file", "a.png", "image/png", new byte[]{1}));
        assertTrue(url.startsWith("/api/users/avatar/1/"));
        verify(userMapper).updateById(any(UserEntity.class));
        clearInvocations(userMapper);

        user.setAvatar("https://cdn.example.com/a.png");
        assertNotNull(service.uploadAvatar(UID, new MockMultipartFile("file", "b.png", "image/png", new byte[]{1})));
        clearInvocations(userMapper);

        user.setAvatar("/api/users/avatar/1/非法名称.png");
        assertNotNull(service.uploadAvatar(UID, new MockMultipartFile("file", "c.png", "image/png", new byte[]{1})));
        assertEquals(3, Files.list(tempDir.resolve("avatar").resolve("1")).count(),
                "三次成功上传各自生成新文件，非法旧头像链接不会误删");
    }

    @Test
    @DisplayName("uploadAvatar：旧头像删除 IOException 被吞掉，不影响新头像上传结果")
    void uploadAvatarDeleteOldFailureIsSwallowed() throws Exception {
        Path dir = tempDir.resolve("avatar").resolve("1");
        Files.createDirectories(dir);
        String oldName = "cccccccccccccccccccccccccccccccc.png";
        Path oldDir = dir.resolve(oldName);
        Files.createDirectories(oldDir);
        Files.write(oldDir.resolve("keep.txt"), new byte[]{1});
        user.setAvatar("/api/users/avatar/1/" + oldName);

        String url = service.uploadAvatar(UID, new MockMultipartFile("file", "new.png", "image/png", new byte[]{1}));

        assertTrue(url.startsWith("/api/users/avatar/1/"));
        assertTrue(Files.isDirectory(oldDir), "删除失败时旧目录仍在，但不应影响新上传");
        verify(userMapper).updateById(any(UserEntity.class));
    }

    @Test
    @DisplayName("currentProfile：uid 为空或用户不存在抛 404，存在时返回完整用户")
    void currentProfileBranches() {
        BizException nullUid = assertThrows(BizException.class, () -> service.currentProfile(null));
        assertEquals(404, nullUid.getCode());
        assertEquals("用户不存在", nullUid.getMessage());

        UserEntity profile = service.currentProfile(UID);
        assertEquals("student01", profile.getUsername());
        assertEquals(UID, profile.getId());

        when(userMapper.selectById(99L)).thenReturn(null);
        assertThrows(BizException.class, () -> service.currentProfile(99L));
    }

    @Test
    @DisplayName("loadAvatar：uid/文件名/格式/不存在/目录均返回 404，合法文件返回正确内容")
    void loadAvatarValidationBranches() throws Exception {
        String name = "0123456789abcdef0123456789abcdef.png";
        BizException nullUid = assertThrows(BizException.class, () -> service.loadAvatar(null, name));
        assertEquals(404, nullUid.getCode());
        assertEquals("头像不存在", nullUid.getMessage());
        assertThrows(BizException.class, () -> service.loadAvatar(UID, null));
        assertThrows(BizException.class, () -> service.loadAvatar(UID, "   "));
        assertThrows(BizException.class, () -> service.loadAvatar(UID, "short.png"));

        Path dir = tempDir.resolve("avatar").resolve("1");
        Files.createDirectories(dir);
        assertThrows(BizException.class, () -> service.loadAvatar(UID, name));

        Files.createDirectories(dir.resolve(name));
        BizException directory = assertThrows(BizException.class, () -> service.loadAvatar(UID, name));
        assertEquals("头像不存在", directory.getMessage());
        Files.delete(dir.resolve(name));

        Files.write(dir.resolve(name), new byte[]{7, 8});
        var resource = service.loadAvatar(UID, name);
        assertTrue(resource.exists());
        assertEquals(2, resource.getContentAsByteArray().length);
    }

    @Test
    @DisplayName("updateSecurityQuestion：当前密码空/错、问题/答案长度边界与成功加密保存")
    void updateSecurityQuestionBranches() {
        SecurityQuestionUpdateDTO dto = new SecurityQuestionUpdateDTO();
        dto.setCurrentPassword(null);
        BizException nullPwd = assertThrows(BizException.class, () -> service.updateSecurityQuestion(UID, dto));
        assertEquals(400, nullPwd.getCode());
        assertEquals("当前密码不正确", nullPwd.getMessage());

        dto.setCurrentPassword("wrong");
        assertThrows(BizException.class, () -> service.updateSecurityQuestion(UID, dto));

        dto.setCurrentPassword("oldpass");
        dto.setSecurityQuestion(null);
        dto.setSecurityAnswer("答案答案");
        BizException nullQuestion = assertThrows(BizException.class,
                () -> service.updateSecurityQuestion(UID, dto));
        assertEquals("密保问题长度必须为2-50位", nullQuestion.getMessage());

        dto.setSecurityQuestion(" 问 ");
        BizException shortQuestion = assertThrows(BizException.class,
                () -> service.updateSecurityQuestion(UID, dto));
        assertEquals("密保问题长度必须为2-50位", shortQuestion.getMessage());

        dto.setSecurityQuestion("x".repeat(51));
        assertThrows(BizException.class, () -> service.updateSecurityQuestion(UID, dto));

        dto.setSecurityQuestion(" 我的小学 ");
        dto.setSecurityAnswer(null);
        BizException nullAnswer = assertThrows(BizException.class,
                () -> service.updateSecurityQuestion(UID, dto));
        assertEquals("密保答案长度必须为2-30位", nullAnswer.getMessage());

        dto.setSecurityAnswer(" 答 ");
        assertThrows(BizException.class, () -> service.updateSecurityQuestion(UID, dto));
        dto.setSecurityAnswer("答".repeat(31));
        assertThrows(BizException.class, () -> service.updateSecurityQuestion(UID, dto));

        dto.setSecurityAnswer(" 实验小学 ");
        service.updateSecurityQuestion(UID, dto);

        ArgumentCaptor<UserEntity> captor = ArgumentCaptor.forClass(UserEntity.class);
        verify(userMapper).updateById(captor.capture());
        assertEquals("我的小学", captor.getValue().getSecurityQuestion());
        assertTrue(SecurityAnswerUtil.matches("实验小学", captor.getValue().getSecurityAnswer()));
        assertFalse(captor.getValue().getSecurityAnswer().contains("实验小学"));
    }

    @Test
    @DisplayName("resetPasswordByAdmin：用户不存在/本人拒绝；管理员与 null 管理员均可重置并清缓存")
    void resetPasswordByAdminBranches() {
        when(userMapper.selectById(99L)).thenReturn(null);
        BizException missing = assertThrows(BizException.class,
                () -> service.resetPasswordByAdmin(99L, 2L));
        assertEquals(404, missing.getCode());

        BizException self = assertThrows(BizException.class,
                () -> service.resetPasswordByAdmin(UID, UID));
        assertEquals(400, self.getCode());
        assertEquals("请通过修改密码功能修改自己的密码", self.getMessage());

        String temp = service.resetPasswordByAdmin(UID, 2L);
        assertEquals(8, temp.length());
        ArgumentCaptor<UserEntity> captor = ArgumentCaptor.forClass(UserEntity.class);
        verify(userMapper).updateById(captor.capture());
        assertTrue(new BCryptPasswordEncoder().matches(temp, captor.getValue().getPassword()));
        verify(userMapper).incrementTokenVersion(UID);
        verify(statusCache).evict(UID);

        clearInvocations(userMapper, statusCache);
        String temp2 = service.resetPasswordByAdmin(UID, null);
        assertEquals(8, temp2.length());
        verify(userMapper).incrementTokenVersion(UID);
        verify(statusCache).evict(UID);
        assertNull(null);
    }
}