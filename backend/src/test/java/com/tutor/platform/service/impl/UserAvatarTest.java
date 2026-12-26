package com.tutor.platform.service.impl;

import com.tutor.platform.common.BizException;
import com.tutor.platform.entity.UserEntity;
import com.tutor.platform.mapper.UserMapper;
import com.tutor.platform.security.UserStatusCache;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.util.ReflectionTestUtils;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 头像上传/读取单元测试：2MB 边界、格式白名单、路径穿越、覆盖删旧文件。
 */
class UserAvatarTest {

    private static final Long UID = 1L;
    private static final int FIVE_MB = 5 * 1024 * 1024;

    @TempDir
    Path tempDir;

    private UserMapper userMapper;
    private UserServiceImpl service;
    private UserEntity user;

    @BeforeEach
    void setUp() {
        userMapper = mock(UserMapper.class);
        service = new UserServiceImpl(userMapper, mock(UserStatusCache.class));
        ReflectionTestUtils.setField(service, "uploadDir", tempDir.toString());
        user = new UserEntity();
        user.setId(UID);
        user.setUsername("student01");
        when(userMapper.selectById(UID)).thenReturn(user);
    }

    private MockMultipartFile file(String name, String contentType, int size) {
        return new MockMultipartFile("file", name, contentType, new byte[size]);
    }

    @Test
    @DisplayName("5MB 边界：正好 5MB 通过并写回 avatar")
    void exactlyFiveMbAccepted() throws Exception {
        String url = service.uploadAvatar(UID, file("a.jpg", "image/jpeg", FIVE_MB));
        assertTrue(url.startsWith("/api/users/avatar/1/"), "返回相对路径");
        String name = url.substring(url.lastIndexOf('/') + 1);
        Path saved = tempDir.resolve("avatar").resolve("1").resolve(name);
        assertTrue(Files.exists(saved), "文件应落盘");
        assertEquals(FIVE_MB, Files.size(saved));

        ArgumentCaptor<UserEntity> captor = ArgumentCaptor.forClass(UserEntity.class);
        verify(userMapper).updateById(captor.capture());
        assertEquals(url, captor.getValue().getAvatar(), "应写回 user.avatar");
    }

    @Test
    @DisplayName("5MB 边界：超 1 字节拒绝，且不落盘")
    void overFiveMbRejected() {
        BizException e = assertThrows(BizException.class,
                () -> service.uploadAvatar(UID, file("a.jpg", "image/jpeg", FIVE_MB + 1)));
        assertEquals(400, e.getCode());
        assertEquals("头像不能超过 5MB", e.getMessage());
        assertFalse(Files.exists(tempDir.resolve("avatar")), "拒绝时不应创建目录");
    }

    @Test
    @DisplayName("非 jpg/png 格式拒绝")
    void nonImageRejected() {
        BizException e = assertThrows(BizException.class,
                () -> service.uploadAvatar(UID, file("a.gif", "image/gif", 100)));
        assertEquals(400, e.getCode());
        assertEquals("仅支持 JPG、PNG 格式的头像", e.getMessage());
    }

    @Test
    @DisplayName("路径穿越：读取 ../secret.png 被拦为 404")
    void traversalRejected() throws Exception {
        Files.write(tempDir.resolve("secret.png"), new byte[]{1, 2, 3});
        assertThrows(BizException.class, () -> service.loadAvatar(UID, "../../secret.png"));
        assertThrows(BizException.class, () -> service.loadAvatar(UID, "..\\..\\secret.png"));
    }

    @Test
    @DisplayName("正常读取：存在的头像返回 Resource")
    void loadExistingAvatar() throws Exception {
        Path dir = tempDir.resolve("avatar").resolve("1");
        Files.createDirectories(dir);
        String name = "0123456789abcdef0123456789abcdef.png";
        Files.write(dir.resolve(name), new byte[]{9, 9});
        assertNotNull(service.loadAvatar(UID, name));
    }

    @Test
    @DisplayName("覆盖上传：旧头像文件被删除，新文件保留")
    void overwriteDeletesOldFile() throws Exception {
        Path dir = tempDir.resolve("avatar").resolve("1");
        Files.createDirectories(dir);
        String oldName = "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa.png";
        Path oldFile = dir.resolve(oldName);
        Files.write(oldFile, new byte[]{1});
        user.setAvatar("/api/users/avatar/1/" + oldName);

        String url = service.uploadAvatar(UID, file("new.png", "image/png", 128));
        String newName = url.substring(url.lastIndexOf('/') + 1);
        assertFalse(Files.exists(oldFile), "旧头像应被删除");
        assertTrue(Files.exists(dir.resolve(newName)), "新头像应存在");
    }

    @Test
    @DisplayName("旧头像不属于当前用户目录时不删")
    void notDeleteOtherUsersFile() throws Exception {
        Path otherDir = tempDir.resolve("avatar").resolve("2");
        Files.createDirectories(otherDir);
        String otherName = "bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb.png";
        Path otherFile = otherDir.resolve(otherName);
        Files.write(otherFile, new byte[]{1});
        user.setAvatar("/api/users/avatar/2/" + otherName);

        service.uploadAvatar(UID, file("new.png", "image/png", 64));
        assertTrue(Files.exists(otherFile), "不能删别人的头像");
        verify(userMapper, org.mockito.Mockito.atLeastOnce()).updateById(any(UserEntity.class));
    }
}
