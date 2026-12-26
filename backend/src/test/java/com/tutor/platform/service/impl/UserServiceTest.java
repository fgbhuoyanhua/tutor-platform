package com.tutor.platform.service.impl;

import com.tutor.platform.common.BizException;
import com.tutor.platform.common.SecurityAnswerUtil;
import com.tutor.platform.dto.PasswordUpdateDTO;
import com.tutor.platform.dto.ProfileUpdateDTO;
import com.tutor.platform.dto.SecurityQuestionUpdateDTO;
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
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 改密单元测试：用户存在性、原密码校验、新旧密码相同校验、BCrypt 写入与闭环校验。
 *
 * <p>使用真实 {@link BCryptPasswordEncoder}，不 mock 静态编码器；纯 Mockito 不连数据库。
 */
class UserServiceTest {

    private UserMapper userMapper;
    private UserStatusCache userStatusCache;
    private UserServiceImpl service;
    private final BCryptPasswordEncoder encoder = new BCryptPasswordEncoder();

    private static final Long USER_ID = 10L;
    private static final String OLD_RAW = "oldpass123";
    private static final String NEW_RAW = "newpass456";

    private UserEntity user;

    @BeforeEach
    void setUp() {
        userMapper = mock(UserMapper.class);
        userStatusCache = mock(UserStatusCache.class);
        service = new UserServiceImpl(userMapper, userStatusCache);
        user = new UserEntity();
        user.setId(USER_ID);
        user.setUsername("student01");
        user.setPassword(encoder.encode(OLD_RAW));
    }

    private PasswordUpdateDTO dto(String oldPassword, String newPassword) {
        PasswordUpdateDTO d = new PasswordUpdateDTO();
        d.setOldPassword(oldPassword);
        d.setNewPassword(newPassword);
        return d;
    }

    @Test
    @DisplayName("改密：用户不存在 → 404 用户不存在")
    void rejectMissingUser() {
        when(userMapper.selectById(USER_ID)).thenReturn(null);

        BizException e = assertThrows(BizException.class,
                () -> service.updatePassword(USER_ID, dto(OLD_RAW, NEW_RAW)));
        assertEquals(404, e.getCode());
        assertEquals("用户不存在", e.getMessage());
        verify(userMapper, never()).updateById(any(UserEntity.class));
    }

    @Test
    @DisplayName("改密：原密码错误 → 400 原密码不正确")
    void rejectWrongOldPassword() {
        when(userMapper.selectById(USER_ID)).thenReturn(user);

        BizException e = assertThrows(BizException.class,
                () -> service.updatePassword(USER_ID, dto("wrong-pass", NEW_RAW)));
        assertEquals(400, e.getCode());
        assertEquals("原密码不正确", e.getMessage());
        verify(userMapper, never()).updateById(any(UserEntity.class));
    }

    @Test
    @DisplayName("改密：新密码与原密码相同 → 400 不能与原密码相同")
    void rejectSamePassword() {
        when(userMapper.selectById(USER_ID)).thenReturn(user);

        BizException e = assertThrows(BizException.class,
                () -> service.updatePassword(USER_ID, dto(OLD_RAW, OLD_RAW)));
        assertEquals(400, e.getCode());
        assertEquals("新密码不能与原密码相同", e.getMessage());
        verify(userMapper, never()).updateById(any(UserEntity.class));
    }

    @Test
    @DisplayName("改密：正常提交 → updateById 一次且写入 BCrypt 密文")
    void updatePasswordWritesBcryptHash() {
        when(userMapper.selectById(USER_ID)).thenReturn(user);

        service.updatePassword(USER_ID, dto(OLD_RAW, NEW_RAW));

        ArgumentCaptor<UserEntity> captor = ArgumentCaptor.forClass(UserEntity.class);
        verify(userMapper).updateById(captor.capture());
        UserEntity update = captor.getValue();
        assertEquals(USER_ID, update.getId());
        assertNotEquals(NEW_RAW, update.getPassword(), "不能明文落库");
        assertTrue(encoder.matches(NEW_RAW, update.getPassword()), "写入值必须是新密码的 BCrypt 密文");
        assertFalse(encoder.matches(OLD_RAW, update.getPassword()), "旧密码不应再匹配");
        verify(userMapper).incrementTokenVersion(USER_ID);
        verify(userStatusCache).evict(USER_ID);
    }

    @Test
    @DisplayName("改密闭环：写入后新密码能通过 matches，旧密码不能")
    void newPasswordCanBeVerifiedAfterUpdate() {
        when(userMapper.selectById(USER_ID)).thenReturn(user);

        service.updatePassword(USER_ID, dto(OLD_RAW, NEW_RAW));

        ArgumentCaptor<UserEntity> captor = ArgumentCaptor.forClass(UserEntity.class);
        verify(userMapper).updateById(captor.capture());
        String stored = captor.getValue().getPassword();
        BCryptPasswordEncoder loginEncoder = new BCryptPasswordEncoder();
        assertTrue(loginEncoder.matches(NEW_RAW, stored), "后续登录用新密码应能通过 matches");
        assertFalse(loginEncoder.matches(OLD_RAW, stored), "旧密码不应再能登录");
    }

    @Test
    @DisplayName("资料修改：用户不存在 → 404")
    void updateProfileRejectsMissingUser() {
        when(userMapper.selectById(USER_ID)).thenReturn(null);
        ProfileUpdateDTO dto = new ProfileUpdateDTO();
        dto.setRealName("新名字");
        BizException e = assertThrows(BizException.class, () -> service.updateProfile(USER_ID, dto));
        assertEquals(404, e.getCode());
        assertEquals("用户不存在", e.getMessage());
        verify(userMapper, never()).updateById(any(UserEntity.class));
    }

    @Test
    @DisplayName("资料修改：写入非空姓名/头像并裁剪地区首尾空格")
    void updateProfileWritesProvidedFieldsAndTrimsRegion() {
        when(userMapper.selectById(USER_ID)).thenReturn(user);
        ProfileUpdateDTO dto = new ProfileUpdateDTO();
        dto.setRealName("新名字");
        dto.setAvatar("/api/users/avatar/10/a.png");
        dto.setRegion("  江苏苏州  ");

        service.updateProfile(USER_ID, dto);

        ArgumentCaptor<UserEntity> captor = ArgumentCaptor.forClass(UserEntity.class);
        verify(userMapper).updateById(captor.capture());
        UserEntity upd = captor.getValue();
        assertEquals(USER_ID, upd.getId());
        assertEquals("新名字", upd.getRealName());
        assertEquals("/api/users/avatar/10/a.png", upd.getAvatar());
        assertEquals("江苏苏州", upd.getRegion());
        assertNull(upd.getPassword());
        assertNull(upd.getPhone());
    }

    @Test
    @DisplayName("资料修改：空白姓名/头像与 null 地区不覆盖原值")
    void updateProfileIgnoresBlankAndNullFields() {
        when(userMapper.selectById(USER_ID)).thenReturn(user);
        ProfileUpdateDTO dto = new ProfileUpdateDTO();
        dto.setRealName("   ");
        dto.setAvatar("");
        dto.setRegion(null);

        service.updateProfile(USER_ID, dto);

        ArgumentCaptor<UserEntity> captor = ArgumentCaptor.forClass(UserEntity.class);
        verify(userMapper).updateById(captor.capture());
        UserEntity upd = captor.getValue();
        assertEquals(USER_ID, upd.getId());
        assertNull(upd.getRealName());
        assertNull(upd.getAvatar());
        assertNull(upd.getRegion());
    }

    private SecurityQuestionUpdateDTO securityDto(String currentPassword, String question, String answer) {
        SecurityQuestionUpdateDTO dto = new SecurityQuestionUpdateDTO();
        dto.setCurrentPassword(currentPassword);
        dto.setSecurityQuestion(question);
        dto.setSecurityAnswer(answer);
        return dto;
    }

    @Test
    @DisplayName("密保设置：用户不存在 → 404；当前密码错误 → 400")
    void updateSecurityRejectsMissingUserAndWrongPassword() {
        when(userMapper.selectById(USER_ID)).thenReturn(null);
        BizException e1 = assertThrows(BizException.class,
                () -> service.updateSecurityQuestion(USER_ID, securityDto(OLD_RAW, "问题", "答案")));
        assertEquals(404, e1.getCode());

        when(userMapper.selectById(USER_ID)).thenReturn(user);
        BizException e2 = assertThrows(BizException.class,
                () -> service.updateSecurityQuestion(USER_ID, securityDto("wrong", "问题", "答案")));
        assertEquals(400, e2.getCode());
        assertEquals("当前密码不正确", e2.getMessage());
        verify(userMapper, never()).updateById(any(UserEntity.class));
    }

    @Test
    @DisplayName("密保设置：问题/答案长度不合法 → 400")
    void updateSecurityRejectsInvalidQuestionOrAnswer() {
        when(userMapper.selectById(USER_ID)).thenReturn(user);
        BizException e1 = assertThrows(BizException.class,
                () -> service.updateSecurityQuestion(USER_ID, securityDto(OLD_RAW, "问", "答案")));
        assertEquals("密保问题长度必须为2-50位", e1.getMessage());
        BizException e2 = assertThrows(BizException.class,
                () -> service.updateSecurityQuestion(USER_ID, securityDto(OLD_RAW, "我的小学校名？", " 答 ")));
        assertEquals("密保答案长度必须为2-30位", e2.getMessage());
        verify(userMapper, never()).updateById(any(UserEntity.class));
    }

    @Test
    @DisplayName("密保设置：成功写入裁剪后的问题与 BCrypt 答案哈希")
    void updateSecurityWritesQuestionAndHashedAnswer() {
        when(userMapper.selectById(USER_ID)).thenReturn(user);

        service.updateSecurityQuestion(USER_ID,
                securityDto(OLD_RAW, "  我的小学校名是什么？  ", "  实验小学  "));

        ArgumentCaptor<UserEntity> captor = ArgumentCaptor.forClass(UserEntity.class);
        verify(userMapper).updateById(captor.capture());
        UserEntity upd = captor.getValue();
        assertEquals(USER_ID, upd.getId());
        assertEquals("我的小学校名是什么？", upd.getSecurityQuestion());
        assertNotEquals("实验小学", upd.getSecurityAnswer());
        assertTrue(SecurityAnswerUtil.matches("实验小学", upd.getSecurityAnswer()));
        assertTrue(SecurityAnswerUtil.matches("  实验小学 ", upd.getSecurityAnswer()));
        assertNull(upd.getPassword());
    }
}
