package com.tutor.platform.service.impl;

import com.tutor.platform.common.BizException;
import com.tutor.platform.common.FailLimiter;
import com.tutor.platform.common.SecurityAnswerUtil;
import com.tutor.platform.dto.ForgotQuestionDTO;
import com.tutor.platform.dto.ForgotResetDTO;
import com.tutor.platform.dto.LoginDTO;
import com.tutor.platform.dto.RegisterDTO;
import com.tutor.platform.entity.SubjectEntity;
import com.tutor.platform.entity.TutorEntity;
import com.tutor.platform.entity.UserEntity;
import com.tutor.platform.mapper.SubjectMapper;
import com.tutor.platform.mapper.TutorMapper;
import com.tutor.platform.mapper.UserMapper;
import com.tutor.platform.security.JwtUtil;
import com.tutor.platform.security.UserStatusCache;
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

import java.math.BigDecimal;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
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
    private TutorMapper tutorMapper;
    private SubjectMapper subjectMapper;
    private StringRedisTemplate redisTemplate;
    private ValueOperations<String, String> ops;
    private JwtUtil jwtUtil;
    private FailLimiter failLimiter;
    private UserStatusCache userStatusCache;
    private AuthServiceImpl service;
    private final BCryptPasswordEncoder encoder = new BCryptPasswordEncoder();

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        userMapper = mock(UserMapper.class);
        tutorMapper = mock(TutorMapper.class);
        subjectMapper = mock(SubjectMapper.class);
        redisTemplate = mock(StringRedisTemplate.class);
        ops = mock(ValueOperations.class);
        jwtUtil = mock(JwtUtil.class);
        failLimiter = mock(FailLimiter.class);
        userStatusCache = mock(UserStatusCache.class);
        when(redisTemplate.opsForValue()).thenReturn(ops);
        when(failLimiter.isLocked(anyString(), anyInt())).thenReturn(false);
        when(failLimiter.recordFail(anyString(), anyInt(), anyLong())).thenReturn(1);
        when(subjectMapper.selectById(anyLong())).thenReturn(new SubjectEntity());
        when(subjectMapper.selectCount(any())).thenReturn(1L);

        service = new AuthServiceImpl(userMapper, tutorMapper, subjectMapper, redisTemplate, jwtUtil, failLimiter, userStatusCache);
        ReflectionTestUtils.setField(service, "smsMock", true);
        ReflectionTestUtils.setField(service, "maxFail", 5);
        ReflectionTestUtils.setField(service, "lockMinutes", 15L);
    }

    private RegisterDTO registerDto() {
        RegisterDTO d = new RegisterDTO();
        d.setUsername("newstudent");
        d.setPassword("abc123");
        d.setSecurityQuestion("我的小学校名是什么？");
        d.setSecurityAnswer("实验小学");
        d.setRealName("测试学生");
        d.setRegion("江苏苏州");
        d.setRole(1);
        d.setGradeStage("高一");
        d.setLearningSubject("数学");
        d.setLearningGoal("函数部分比较薄弱，想同步提高");
        return d;
    }

    private RegisterDTO teacherDto() {
        RegisterDTO d = new RegisterDTO();
        d.setUsername("newteacher");
        d.setPassword("abc123");
        d.setSecurityQuestion("我的小学校名是什么？");
        d.setSecurityAnswer("实验小学");
        d.setRealName("测试老师");
        d.setRegion("江苏苏州");
        d.setRole(2);
        d.setSchool("苏州大学");
        d.setMajor("计算机科学与技术");
        d.setGradeLevel("大三");
        d.setTeachGrade("高中");
        d.setSubjectId(2L);
        d.setPrice(new BigDecimal("120"));
        d.setIntroduce("有两年高中数学家教经验，擅长函数与几何专题。");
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
    @DisplayName("注册：所在城市为空 → 400")
    void registerRejectsBadRegion() {
        RegisterDTO d = registerDto();
        d.setRegion(" ");
        BizException e = assertThrows(BizException.class, () -> service.register(d));
        assertEquals(400, e.getCode());
        assertEquals("所在城市长度必须为2-64位", e.getMessage());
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
    @DisplayName("注册：学生缺少年级/科目或学习需求超长 → 400")
    void registerRejectsStudentProfile() {
        RegisterDTO d1 = registerDto();
        d1.setGradeStage("");
        BizException e1 = assertThrows(BizException.class, () -> service.register(d1));
        assertEquals("请选择当前年级", e1.getMessage());

        RegisterDTO d2 = registerDto();
        d2.setLearningSubject(" ");
        BizException e2 = assertThrows(BizException.class, () -> service.register(d2));
        assertEquals("请选择辅导科目", e2.getMessage());

        RegisterDTO d3 = registerDto();
        d3.setLearningGoal("需".repeat(201));
        BizException e3 = assertThrows(BizException.class, () -> service.register(d3));
        assertEquals("学习需求不能超过200字", e3.getMessage());
        verify(userMapper, never()).insert(any(UserEntity.class));
    }

    @Test
    @DisplayName("注册：学生非法年级 → 400，不查科目也不写库")
    void registerRejectsInvalidStudentGrade() {
        RegisterDTO d = registerDto();
        d.setGradeStage("博士后");
        BizException e = assertThrows(BizException.class, () -> service.register(d));
        assertEquals(400, e.getCode());
        assertEquals("请选择有效的当前年级", e.getMessage());
        verify(subjectMapper, never()).selectCount(any());
        verify(userMapper, never()).insert(any(UserEntity.class));
    }

    @Test
    @DisplayName("注册：学生辅导科目不存在 → 400，不写库")
    void registerRejectsUnknownLearningSubject() {
        RegisterDTO d = registerDto();
        d.setLearningSubject("量子力学");
        when(subjectMapper.selectCount(any())).thenReturn(0L);
        BizException e = assertThrows(BizException.class, () -> service.register(d));
        assertEquals(400, e.getCode());
        assertEquals("请选择有效的辅导科目", e.getMessage());
        verify(userMapper, never()).insert(any(UserEntity.class));
    }

    @Test
    @DisplayName("注册：老师缺少院校/专业/年级/学段/时薪/简介 → 400")
    void registerRejectsTeacherProfile() {
        RegisterDTO d1 = teacherDto();
        d1.setSchool("苏");
        BizException e1 = assertThrows(BizException.class, () -> service.register(d1));
        assertEquals("院校名称长度必须为2-100位", e1.getMessage());

        RegisterDTO d2 = teacherDto();
        d2.setMajor(" ");
        BizException e2 = assertThrows(BizException.class, () -> service.register(d2));
        assertEquals("专业名称长度必须为2-100位", e2.getMessage());

        RegisterDTO d3 = teacherDto();
        d3.setGradeLevel("大五");
        BizException e3 = assertThrows(BizException.class, () -> service.register(d3));
        assertEquals("请选择当前年级", e3.getMessage());

        RegisterDTO d4 = teacherDto();
        d4.setTeachGrade("幼儿园");
        BizException e4 = assertThrows(BizException.class, () -> service.register(d4));
        assertEquals("请选择可教学段", e4.getMessage());

        RegisterDTO d5 = teacherDto();
        d5.setSubjectId(999L);
        when(subjectMapper.selectById(999L)).thenReturn(null);
        BizException e5 = assertThrows(BizException.class, () -> service.register(d5));
        assertEquals("请选择有效的可教学科", e5.getMessage());

        RegisterDTO d6 = teacherDto();
        d6.setPrice(new BigDecimal("0.5"));
        BizException e6 = assertThrows(BizException.class, () -> service.register(d6));
        assertEquals("期望时薪需在1-2000元之间", e6.getMessage());

        RegisterDTO d7 = teacherDto();
        d7.setIntroduce("太短");
        BizException e7 = assertThrows(BizException.class, () -> service.register(d7));
        assertEquals("教学经验/个人简介长度必须为10-300位", e7.getMessage());
        verify(userMapper, never()).insert(any(UserEntity.class));
        verify(tutorMapper, never()).insert(any(TutorEntity.class));
    }

    @Test
    @DisplayName("注册：用户名已存在 → 400")
    void registerRejectsExistingUsername() {
        when(userMapper.selectCount(any())).thenReturn(1L);
        BizException e = assertThrows(BizException.class, () -> service.register(registerDto()));
        assertEquals("用户名已存在", e.getMessage());
        verify(userMapper, never()).insert(any(UserEntity.class));
    }

    @Test
    @DisplayName("注册：学生成功写入 BCrypt 密码、密保与学生资料，无手机号且不创建家教记录")
    void registerStudentSuccess() {
        when(userMapper.selectCount(any())).thenReturn(0L);
        RegisterDTO d = registerDto();
        d.setUsername(" newstudent ");

        service.register(d);

        ArgumentCaptor<UserEntity> captor = ArgumentCaptor.forClass(UserEntity.class);
        verify(userMapper, times(1)).insert(captor.capture());
        UserEntity saved = captor.getValue();
        assertEquals("newstudent", saved.getUsername());
        assertNull(saved.getPhone(), "注册不再要求手机号");
        assertEquals(1, saved.getRole());
        assertEquals(1, saved.getStatus());
        assertEquals("江苏苏州", saved.getRegion());
        assertEquals("高一", saved.getGradeStage());
        assertEquals("数学", saved.getLearningSubject());
        assertEquals("函数部分比较薄弱，想同步提高", saved.getLearningGoal());
        assertNotNull(saved.getCreateTime());
        assertTrue(encoder.matches("abc123", saved.getPassword()));
        assertEquals("我的小学校名是什么？", saved.getSecurityQuestion());
        assertNotNull(saved.getSecurityAnswer());
        assertEquals(60, saved.getSecurityAnswer().length(), "密保答案必须是 BCrypt 哈希而非明文");
        assertTrue(SecurityAnswerUtil.matches(" 实验小学 ", saved.getSecurityAnswer()), "首尾空格应被忽略");
        assertTrue(SecurityAnswerUtil.matches("实验小学", saved.getSecurityAnswer()));
        verify(subjectMapper).selectCount(any());
        verify(tutorMapper, never()).insert(any(TutorEntity.class));
    }

    @Test
    @DisplayName("注册：老师成功时同步创建待审核家教资料并写入院校/专业/科目/时薪/简介")
    void registerTeacherCreatesPendingTutor() {
        when(userMapper.selectCount(any())).thenReturn(0L);
        when(subjectMapper.selectById(2L)).thenReturn(new SubjectEntity());
        when(userMapper.insert(any(UserEntity.class))).thenAnswer(inv -> {
            UserEntity u = inv.getArgument(0);
            u.setId(99L);
            return 1;
        });

        service.register(teacherDto());

        ArgumentCaptor<UserEntity> userCaptor = ArgumentCaptor.forClass(UserEntity.class);
        verify(userMapper).insert(userCaptor.capture());
        UserEntity savedUser = userCaptor.getValue();
        assertEquals(2, savedUser.getRole());
        assertNull(savedUser.getPhone());
        assertNull(savedUser.getGradeStage());
        assertEquals("江苏苏州", savedUser.getRegion());

        ArgumentCaptor<TutorEntity> tutorCaptor = ArgumentCaptor.forClass(TutorEntity.class);
        verify(tutorMapper, times(1)).insert(tutorCaptor.capture());
        TutorEntity tutor = tutorCaptor.getValue();
        assertEquals(99L, tutor.getUserId());
        assertEquals(2L, tutor.getSubjectId());
        assertEquals("高中", tutor.getGrade());
        assertEquals(0, new BigDecimal("120").compareTo(tutor.getPrice()));
        assertEquals("有两年高中数学家教经验，擅长函数与几何专题。", tutor.getIntroduce());
        assertEquals(0, tutor.getStatus());
        assertEquals("苏州大学", tutor.getSchool());
        assertEquals("计算机科学与技术", tutor.getMajor());
        assertEquals("大三", tutor.getGradeLevel());
        assertEquals(0, tutor.getCertStatus());
        assertEquals(100, tutor.getCreditScore());
        assertEquals(0, tutor.getViolationCount());
        assertEquals("江苏苏州", tutor.getCity());
        assertNotNull(tutor.getCreateTime());
    }

    @Test
    @DisplayName("注册：密保问题或答案过短 → 400")
    void registerRejectsInvalidSecurityQuestion() {
        RegisterDTO d1 = registerDto();
        d1.setSecurityQuestion("问");
        BizException e1 = assertThrows(BizException.class, () -> service.register(d1));
        assertEquals(400, e1.getCode());
        assertEquals("密保问题长度必须为2-50位", e1.getMessage());

        RegisterDTO d2 = registerDto();
        d2.setSecurityAnswer(" 答 ");
        BizException e2 = assertThrows(BizException.class, () -> service.register(d2));
        assertEquals(400, e2.getCode());
        assertEquals("密保答案长度必须为2-30位", e2.getMessage());
        verify(userMapper, never()).insert(any(UserEntity.class));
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
        verify(jwtUtil, never()).createToken(anyLong(), anyInt(), anyInt());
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
    @DisplayName("登录：成功返回 JWT 与角色分发信息，并携带用户当前 tokenVersion")
    void loginSuccessReturnsTokenAndRole() {
        UserEntity user = existingUser();
        user.setTokenVersion(3);
        when(userMapper.selectOne(any())).thenReturn(user);
        when(jwtUtil.createToken(10L, 1, 3)).thenReturn("jwt-token-abc");

        LoginVO vo = service.login(loginDto("student01", "123456"));

        assertEquals("jwt-token-abc", vo.getToken());
        assertEquals(10L, vo.getUserId());
        assertEquals("student01", vo.getUsername());
        assertEquals("学生甲", vo.getRealName());
        assertEquals(1, vo.getRole());
        verify(jwtUtil).createToken(10L, 1, 3);
        verify(failLimiter).clear("login:fail:student01");
    }

    // ==================== 密保找回密码 ====================

    private UserEntity userWithSecurity() {
        UserEntity u = existingUser();
        u.setSecurityQuestion("我的小学校名是什么？");
        u.setSecurityAnswer(SecurityAnswerUtil.encode("实验小学"));
        return u;
    }

    private ForgotQuestionDTO questionDto(String username) {
        ForgotQuestionDTO d = new ForgotQuestionDTO();
        d.setUsername(username);
        return d;
    }

    private ForgotResetDTO resetDto(String username, String answer, String newPassword) {
        ForgotResetDTO d = new ForgotResetDTO();
        d.setUsername(username);
        d.setSecurityAnswer(answer);
        d.setNewPassword(newPassword);
        return d;
    }

    @Test
    @DisplayName("密保查询：账号不存在或未设置密保 → 400 引导联系管理员")
    void getSecurityQuestionRejectsMissing() {
        when(userMapper.selectOne(any())).thenReturn(null);
        BizException e = assertThrows(BizException.class,
                () -> service.getSecurityQuestion(questionDto("nobody")));
        assertEquals(400, e.getCode());
        assertTrue(e.getMessage().contains("联系管理员"));

        when(userMapper.selectOne(any())).thenReturn(existingUser());
        BizException e2 = assertThrows(BizException.class,
                () -> service.getSecurityQuestion(questionDto("student01")));
        assertEquals(400, e2.getCode());
        assertTrue(e2.getMessage().contains("尚未设置密保"));
    }

    @Test
    @DisplayName("密保查询：禁用账号 → 403；正常返回密保问题")
    void getSecurityQuestionSuccessAndDisabled() {
        UserEntity disabled = userWithSecurity();
        disabled.setStatus(0);
        when(userMapper.selectOne(any())).thenReturn(disabled);
        BizException e = assertThrows(BizException.class,
                () -> service.getSecurityQuestion(questionDto("student01")));
        assertEquals(403, e.getCode());

        when(userMapper.selectOne(any())).thenReturn(userWithSecurity());
        assertEquals("我的小学校名是什么？",
                service.getSecurityQuestion(questionDto(" student01 ")));
    }

    @Test
    @DisplayName("密保重置：已锁定 → 429，不查用户表")
    void resetRejectsLocked() {
        when(failLimiter.isLocked("forgot:fail:student01", 5)).thenReturn(true);
        BizException e = assertThrows(BizException.class,
                () -> service.resetPasswordBySecurity(resetDto("student01", "实验小学", "newpass123")));
        assertEquals(429, e.getCode());
        verify(userMapper, never()).selectOne(any());
    }

    @Test
    @DisplayName("密保重置：答案错误 → 400 记录失败次数，不更新密码")
    void resetRejectsWrongAnswer() {
        when(userMapper.selectOne(any())).thenReturn(userWithSecurity());
        when(failLimiter.recordFail("forgot:fail:student01", 5, 15L)).thenReturn(2);
        BizException e = assertThrows(BizException.class,
                () -> service.resetPasswordBySecurity(resetDto("student01", "错误答案", "newpass123")));
        assertEquals(400, e.getCode());
        assertTrue(e.getMessage().contains("还可尝试3次"));
        verify(failLimiter).recordFail("forgot:fail:student01", 5, 15L);
        verify(userMapper, never()).updateById(any(UserEntity.class));
    }

    @Test
    @DisplayName("密保重置：账号未设置密保 → 400；新密码与原密码相同 → 400")
    void resetRejectsNoQuestionAndSamePassword() {
        when(userMapper.selectOne(any())).thenReturn(existingUser());
        BizException e = assertThrows(BizException.class,
                () -> service.resetPasswordBySecurity(resetDto("student01", "实验小学", "newpass123")));
        assertEquals(400, e.getCode());
        assertTrue(e.getMessage().contains("尚未设置密保"));

        when(userMapper.selectOne(any())).thenReturn(userWithSecurity());
        BizException e2 = assertThrows(BizException.class,
                () -> service.resetPasswordBySecurity(resetDto("student01", "实验小学", "123456")));
        assertEquals(400, e2.getCode());
        assertEquals("新密码不能与原密码相同", e2.getMessage());
        verify(userMapper, never()).updateById(any(UserEntity.class));
    }

    @Test
    @DisplayName("密保重置：答案正确 → 写入新密码 BCrypt 密文，清除密保与登录失败记录")
    void resetSuccessUpdatesPasswordAndClearsLocks() {
        when(userMapper.selectOne(any())).thenReturn(userWithSecurity());

        service.resetPasswordBySecurity(resetDto(" student01 ", " 实验小学 ", "newpass123"));

        ArgumentCaptor<UserEntity> captor = ArgumentCaptor.forClass(UserEntity.class);
        verify(userMapper).updateById(captor.capture());
        UserEntity upd = captor.getValue();
        assertEquals(10L, upd.getId());
        assertTrue(encoder.matches("newpass123", upd.getPassword()));
        assertNull(upd.getSecurityAnswer());
        verify(userMapper).incrementTokenVersion(10L);
        verify(userStatusCache).evict(10L);
        verify(failLimiter).clear("forgot:fail:student01");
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