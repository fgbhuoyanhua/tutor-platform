package com.tutor.platform.service.impl;

import com.tutor.platform.common.BizException;
import com.tutor.platform.common.FailLimiter;
import com.tutor.platform.dto.LoginDTO;
import com.tutor.platform.dto.RegisterDTO;
import com.tutor.platform.entity.UserEntity;
import com.tutor.platform.mapper.UserMapper;
import com.tutor.platform.security.JwtUtil;
import com.tutor.platform.vo.LoginVO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 认证服务单元测试：注册校验/验证码/重复兜底、登录成功/失败/锁定/禁用、验证码发送降级。
 * 补齐旧交接单里 AuthServiceImpl 缺少专门测试类的缺口。
 */
class AuthServiceImplTest {

    private UserMapper userMapper;
    private StringRedisTemplate redisTemplate;
    private ValueOperations<String, String> ops;
    private JwtUtil jwtUtil;
    private FailLimiter failLimiter;
    private AuthServiceImpl service;
    private final BCryptPasswordEncoder encoder = new BCryptPasswordEncoder();

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        userMapper = mock(UserMapper.class);
        redisTemplate = mock(StringRedisTemplate.class);
        ops = mock(ValueOperations.class);
        jwtUtil = mock(JwtUtil.class);
        failLimiter = mock(FailLimiter.class);
        when(redisTemplate.opsForValue()).thenReturn(ops);
        when(failLimiter.isLocked(anyString(), anyInt())).thenReturn(false);
        when(failLimiter.recordFail(anyString(), anyInt(), anyLong())).thenReturn(1);

        service = new AuthServiceImpl(userMapper, redisTemplate, jwtUtil, failLimiter);
        ReflectionTestUtils.setField(service, "smsMock", true);
        ReflectionTestUtils.setField(service, "maxFail", 5);
        ReflectionTestUtils.setField(service, "lockMinutes", 15L);
        ReflectionTestUtils.setField(service, "smsMaxFail", 5);
        ReflectionTestUtils.setField(service, "smsLockMinutes", 15L);
    }

    private RegisterDTO registerDto() {
        RegisterDTO d = new RegisterDTO();
        d.setUsername("newstudent");
        d.setPhone("13900001111");
        d.setCode("123456");
        d.setPassword("abc123");
        d.setRealName("测试学生");
        d.setRegion("江苏苏州");
        d.setRole(1);
        return d;
    }

    private UserEntity existingUser() {
        UserEntity u = new UserEntity();
        u.setId(10L);
        u.setUsername("student01");
        u.setPassword(encoder.encode("123456"));
        u.setRealName("学生甲");
        u.setRole(1);
        u.setStatus(1);
        return u;
    }

    private LoginDTO loginDto(String username, String password) {
        LoginDTO d = new LoginDTO();
        d.setUsername(username);
        d.setPassword(password);
        return d;
    }

    // ==================== 注册 ====================

    @Test
    @DisplayName("注册：手机号格式错误 → 400")
    void registerRejectsBadPhone() {
        RegisterDTO d = registerDto();
        d.setPhone("12345");
        BizException e = assertThrows(BizException.class, () -> service.register(d));
        assertEquals(400, e.getCode());
        assertEquals("手机号格式不正确", e.getMessage());
    }

    @Test
    @DisplayName("注册：密码长度不在 6-20 位 → 400")
    void registerRejectsBadPassword() {
        RegisterDTO d = registerDto();
        d.setPassword("12345");
        BizException e = assertThrows(BizException.class, () -> service.register(d));
        assertEquals(400, e.getCode());
        assertEquals("密码长度必须为6-20位", e.getMessage());
    }

    @Test
    @DisplayName("注册：姓名长度不在 2-20 位 → 400")
    void registerRejectsBadRealName() {
        RegisterDTO d = registerDto();
        d.setRealName("A");
        BizException e = assertThrows(BizException.class, () -> service.register(d));
        assertEquals(400, e.getCode());
        assertEquals("姓名长度必须为2-20位", e.getMessage());
    }

    @Test
    @DisplayName("注册：越权注册管理员 → 400")
    void registerRejectsAdminRole() {
        RegisterDTO d = registerDto();
        d.setRole(3);
        BizException e = assertThrows(BizException.class, () -> service.register(d));
        assertEquals(400, e.getCode());
        assertEquals("注册角色仅支持学生(1)或老师(2)", e.getMessage());
    }

    @Test
    @DisplayName("注册：验证码错误次数已锁 → 429")
    void registerRejectsLockedSmsCode() {
        when(failLimiter.isLocked("sms:fail:13900001111", 5)).thenReturn(true);
        BizException e = assertThrows(BizException.class, () -> service.register(registerDto()));
        assertEquals(429, e.getCode());
        assertEquals("验证码错误次数过多，请重新获取验证码", e.getMessage());
    }

    @Test
    @DisplayName("注册：mock 模式验证码错误 → 400 并记录失败次数")
    void registerRejectsWrongMockCode() {
        RegisterDTO d = registerDto();
        d.setCode("000000");
        BizException e = assertThrows(BizException.class, () -> service.register(d));
        assertEquals(400, e.getCode());
        assertTrue(e.getMessage().contains("123456"));
        verify(failLimiter).recordFail("sms:fail:13900001111", 5, 15L);
        verify(userMapper, never()).insert(any(UserEntity.class));
    }

    @Test
    @DisplayName("注册：手机号已存在 → 400")
    void registerRejectsExistingPhone() {
        when(userMapper.selectCount(any())).thenReturn(1L);
        BizException e = assertThrows(BizException.class, () -> service.register(registerDto()));
        assertEquals("该手机号已注册", e.getMessage());
        verify(userMapper, never()).insert(any(UserEntity.class));
    }

    @Test
    @DisplayName("注册：用户名已存在 → 400")
    void registerRejectsExistingUsername() {
        when(userMapper.selectCount(any())).thenReturn(0L, 1L);
        BizException e = assertThrows(BizException.class, () -> service.register(registerDto()));
        assertEquals("用户名已存在", e.getMessage());
        verify(userMapper, never()).insert(any(UserEntity.class));
    }

    @Test
    @DisplayName("注册：成功写入 BCrypt 密码、角色、状态，超长地区截断到 64 位并清失败记录")
    void registerSuccess() {
        when(userMapper.selectCount(any())).thenReturn(0L);
        RegisterDTO d = registerDto();
        d.setRegion("A".repeat(100));

        service.register(d);

        ArgumentCaptor<UserEntity> captor = ArgumentCaptor.forClass(UserEntity.class);
        verify(userMapper, times(1)).insert(captor.capture());
        UserEntity saved = captor.getValue();
        assertEquals("newstudent", saved.getUsername());
        assertEquals("13900001111", saved.getPhone());
        assertEquals(1, saved.getRole());
        assertEquals(1, saved.getStatus());
        assertEquals(64, saved.getRegion().length());
        assertNotNull(saved.getCreateTime());
        assertTrue(encoder.matches("abc123", saved.getPassword()));
        verify(failLimiter).clear("sms:fail:13900001111");
    }

    @Test
    @DisplayName("注册：并发唯一索引 uk_phone 冲突 → 精确提示手机号已注册")
    void registerMapsDuplicatePhone() {
        when(userMapper.selectCount(any())).thenReturn(0L);
        doThrow(new DuplicateKeyException("Duplicate entry '13900001111' for key 'uk_phone'"))
                .when(userMapper).insert(any(UserEntity.class));
        BizException e = assertThrows(BizException.class, () -> service.register(registerDto()));
        assertEquals(400, e.getCode());
        assertEquals("该手机号已注册", e.getMessage());
    }

    @Test
    @DisplayName("注册：并发唯一索引 uk_username 冲突 → 精确提示用户名已存在")
    void registerMapsDuplicateUsername() {
        when(userMapper.selectCount(any())).thenReturn(0L);
        doThrow(new DuplicateKeyException("Duplicate entry 'newstudent' for key 'uk_username'"))
                .when(userMapper).insert(any(UserEntity.class));
        BizException e = assertThrows(BizException.class, () -> service.register(registerDto()));
        assertEquals(400, e.getCode());
        assertEquals("用户名已存在", e.getMessage());
    }

    // ==================== 登录 ====================

    @Test
    @DisplayName("登录：FailLimiter 已锁定 → 429，不查用户表")
    void loginRejectsLockedAccount() {
        when(failLimiter.isLocked("login:fail:student01", 5)).thenReturn(true);
        BizException e = assertThrows(BizException.class,
                () -> service.login(loginDto("student01", "123456")));
        assertEquals(429, e.getCode());
        assertTrue(e.getMessage().contains("登录失败次数过多"));
        verify(userMapper, never()).selectOne(any());
    }

    @Test
    @DisplayName("登录：用户名或密码错误 → 记录失败并返回剩余尝试次数")
    void loginWrongPasswordRecordsFail() {
        when(userMapper.selectOne(any())).thenReturn(existingUser());
        when(failLimiter.recordFail("login:fail:student01", 5, 15L)).thenReturn(3);

        BizException e = assertThrows(BizException.class,
                () -> service.login(loginDto("student01", "wrong")));
        assertEquals(400, e.getCode());
        assertTrue(e.getMessage().contains("还可尝试2次"));
        verify(failLimiter).recordFail("login:fail:student01", 5, 15L);
        verify(jwtUtil, never()).createToken(anyLong(), anyInt());
    }

    @Test
    @DisplayName("登录：账号被禁用 → 403")
    void loginRejectsDisabledAccount() {
        UserEntity u = existingUser();
        u.setStatus(0);
        when(userMapper.selectOne(any())).thenReturn(u);

        BizException e = assertThrows(BizException.class,
                () -> service.login(loginDto("student01", "123456")));
        assertEquals(403, e.getCode());
        assertEquals("账号已被禁用", e.getMessage());
        verify(failLimiter, never()).clear(anyString());
    }

    @Test
    @DisplayName("登录：成功返回 JWT 与角色分发信息，并清除失败记录")
    void loginSuccessReturnsTokenAndRole() {
        when(userMapper.selectOne(any())).thenReturn(existingUser());
        when(jwtUtil.createToken(10L, 1)).thenReturn("jwt-token-abc");

        LoginVO vo = service.login(loginDto("student01", "123456"));

        assertEquals("jwt-token-abc", vo.getToken());
        assertEquals(10L, vo.getUserId());
        assertEquals("student01", vo.getUsername());
        assertEquals("学生甲", vo.getRealName());
        assertEquals(1, vo.getRole());
        verify(failLimiter).clear("login:fail:student01");
    }

    // ==================== 验证码发送 ====================

    @Test
    @DisplayName("发送验证码：非 mock 模式 Redis 异常 → 业务异常，不静默吞掉")
    void sendCodeFailsWhenRedisDownInNonMockMode() {
        ReflectionTestUtils.setField(service, "smsMock", false);
        doThrow(new RuntimeException("redis down")).when(ops).set(anyString(), anyString(), anyLong(), any(TimeUnit.class));

        BizException e = assertThrows(BizException.class, () -> service.sendCode("13900001111"));
        assertTrue(e.getMessage().contains("验证码服务暂不可用"));
    }

    @Test
    @DisplayName("发送验证码：mock 模式 Redis 异常 → 降级跳过存储，不抛异常")
    void sendCodeDegradesWhenRedisDownInMockMode() {
        doThrow(new RuntimeException("redis down")).when(ops).set(anyString(), anyString(), anyLong(), any(TimeUnit.class));

        service.sendCode("13900001111");

        verify(ops, times(1)).set(eq("sms:code:13900001111"), anyString(), eq(5L), eq(TimeUnit.MINUTES));
    }
}