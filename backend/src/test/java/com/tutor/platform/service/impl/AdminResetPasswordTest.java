package com.tutor.platform.service.impl;

import com.tutor.platform.common.BizException;
import com.tutor.platform.entity.UserEntity;
import com.tutor.platform.mapper.UserMapper;
import com.tutor.platform.security.UserStatusCache;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 管理员重置密码单测：一次性临时密码、不能重置自己、目标不存在、禁用用户可重置。
 */
class AdminResetPasswordTest {

    private static final Long TARGET_ID = 4L;
    private static final Long ADMIN_ID = 1L;
    private static final String OLD_PASSWORD = "123456";

    private UserMapper userMapper;
    private UserStatusCache userStatusCache;
    private UserServiceImpl service;
    private final BCryptPasswordEncoder encoder = new BCryptPasswordEncoder();
    private UserEntity target;

    @BeforeEach
    void setUp() {
        userMapper = mock(UserMapper.class);
        userStatusCache = mock(UserStatusCache.class);
        service = new UserServiceImpl(userMapper, userStatusCache);
        target = new UserEntity();
        target.setId(TARGET_ID);
        target.setUsername("student01");
        target.setStatus(1);
        target.setPassword(encoder.encode(OLD_PASSWORD));
    }

    @Test
    @DisplayName("重置成功：返回 8 位字母数字临时密码，且库中写入 BCrypt 密文")
    void resetSuccessReturnsEightCharPassword() {
        when(userMapper.selectById(TARGET_ID)).thenReturn(target);

        String temp = service.resetPasswordByAdmin(TARGET_ID, ADMIN_ID);

        assertEquals(8, temp.length(), "临时密码必须是 8 位");
        assertTrue(temp.matches("[A-Za-z0-9]{8}"), "临时密码只能是字母数字");
        assertNotEquals(temp, target.getPassword(), "不能明文落库");

        ArgumentCaptor<UserEntity> captor = ArgumentCaptor.forClass(UserEntity.class);
        verify(userMapper).updateById(captor.capture());
        UserEntity update = captor.getValue();
        assertEquals(TARGET_ID, update.getId());
        assertTrue(encoder.matches(temp, update.getPassword()), "更新值必须是临时密码的 BCrypt 密文");
        assertFalse(encoder.matches(OLD_PASSWORD, update.getPassword()), "旧密码不应再匹配");
        verify(userMapper).incrementTokenVersion(TARGET_ID);
        verify(userStatusCache).evict(TARGET_ID);
    }

    @Test
    @DisplayName("不能重置自己：400，且不写库")
    void cannotResetSelf() {
        when(userMapper.selectById(ADMIN_ID)).thenReturn(target);

        BizException ex = assertThrows(BizException.class,
                () -> service.resetPasswordByAdmin(ADMIN_ID, ADMIN_ID));

        assertEquals(400, ex.getCode());
        assertEquals("请通过修改密码功能修改自己的密码", ex.getMessage());
        verify(userMapper, never()).updateById(any(UserEntity.class));
    }

    @Test
    @DisplayName("目标用户不存在：404 用户不存在")
    void missingTargetReturns404() {
        when(userMapper.selectById(999L)).thenReturn(null);

        BizException ex = assertThrows(BizException.class,
                () -> service.resetPasswordByAdmin(999L, ADMIN_ID));

        assertEquals(404, ex.getCode());
        assertEquals("用户不存在", ex.getMessage());
        verify(userMapper, never()).updateById(any(UserEntity.class));
    }

    @Test
    @DisplayName("目标用户被禁用也允许重置：不因 status=0 拒绝")
    void disabledUserCanBeReset() {
        target.setStatus(0);
        when(userMapper.selectById(TARGET_ID)).thenReturn(target);

        String temp = service.resetPasswordByAdmin(TARGET_ID, ADMIN_ID);

        assertEquals(8, temp.length());
        verify(userMapper).updateById(any(UserEntity.class));
    }
}
