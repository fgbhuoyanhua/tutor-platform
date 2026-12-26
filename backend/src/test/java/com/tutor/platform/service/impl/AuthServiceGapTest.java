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
import java.util.function.Consumer;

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

class AuthServiceGapTest {

    private static final BCryptPasswordEncoder ENCODER = new BCryptPasswordEncoder();
    private static final String PASSWORD_HASH = ENCODER.encode("123456");
    private static final String ANSWER_HASH = ENCODER.encode("实验小学");

    private UserMapper userMapper;
    private TutorMapper tutorMapper;
    private SubjectMapper subjectMapper;
    private StringRedisTemplate redisTemplate;
    private ValueOperations<String, String> ops;
    private JwtUtil jwtUtil;
    private FailLimiter failLimiter;
    private UserStatusCache userStatusCache;
    private AuthServiceImpl service;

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
        when(userMapper.selectCount(any())).thenReturn(0L);
        when(subjectMapper.selectCount(any())).thenReturn(1L);
        when(subjectMapper.selectById(anyLong())).thenReturn(new SubjectEntity());
        when(failLimiter.isLocked(anyString(), anyInt())).thenReturn(false);
        when(failLimiter.recordFail(anyString(), anyInt(), anyLong())).thenReturn(1);

        service = new AuthServiceImpl(userMapper, tutorMapper, subjectMapper,
                redisTemplate, jwtUtil, failLimiter, userStatusCache);
        ReflectionTestUtils.setField(service, "smsMock", true);
        ReflectionTestUtils.setField(service, "maxFail", 5);
        ReflectionTestUtils.setField(service, "lockMinutes", 15L);
    }

    private RegisterDTO studentDto() {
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

    private void assertRegisterError(RegisterDTO dto, String message) {
        BizException e = assertThrows(BizException.class, () -> service.register(dto));
        assertEquals(400, e.getCode());
        assertEquals(message, e.getMessage());
    }

    private void assertRegisterError(Consumer<RegisterDTO> mutator, String message) {
        RegisterDTO d = studentDto();
        mutator.accept(d);
        assertRegisterError(d, message);
    }

    private UserEntity user(Integer status, Integer tokenVersion) {
        UserEntity u = new UserEntity();
        u.setId(10L);
        u.setUsername("student01");
        u.setPassword(PASSWORD_HASH);
        u.setRealName("学生甲");
        u.setRole(1);
        u.setStatus(status);
        u.setTokenVersion(tokenVersion);
        return u;
    }

    private UserEntity userWithSecurity(Integer status) {
        UserEntity u = user(status, null);
        u.setSecurityQuestion("我的小学校名是什么？");
        u.setSecurityAnswer(ANSWER_HASH);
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

    private LoginDTO loginDto(String username, String password) {
        LoginDTO d = new LoginDTO();
        d.setUsername(username);
        d.setPassword(password);
        return d;
    }

    @Test
    @DisplayName("sendCode：Redis 正常写入 6 位数字验证码，5 分钟过期")
    void sendCodeStoresSixDigitCode() {
        service.sendCode("13900001111");

        ArgumentCaptor<String> codeCaptor = ArgumentCaptor.forClass(String.class);
        verify(ops).set(eq("sms:code:13900001111"), codeCaptor.capture(), eq(5L), eq(TimeUnit.MINUTES));
        assertTrue(codeCaptor.getValue().matches("\\d{6}"));
    }

    @Test
    @DisplayName("register：通用字段 null/空白/上下界外逐项校验")
    void registerCommonFieldValidationBranches() {
        assertRegisterError(d -> d.setUsername(null), "用户名长度必须为3-20位");
        assertRegisterError(d -> d.setUsername("ab"), "用户名长度必须为3-20位");
        assertRegisterError(d -> d.setUsername("a".repeat(21)), "用户名长度必须为3-20位");

        assertRegisterError(d -> d.setPassword(null), "密码长度必须为6-20位");
        assertRegisterError(d -> d.setPassword("a".repeat(21)), "密码长度必须为6-20位");

        assertRegisterError(d -> d.setRealName(null), "姓名长度必须为2-20位");
        assertRegisterError(d -> d.setRealName("名".repeat(21)), "姓名长度必须为2-20位");

        assertRegisterError(d -> d.setRegion(null), "所在城市长度必须为2-64位");
        assertRegisterError(d -> d.setRegion("城".repeat(65)), "所在城市长度必须为2-64位");

        assertRegisterError(d -> d.setSecurityQuestion(null), "密保问题长度必须为2-50位");
        assertRegisterError(d -> d.setSecurityQuestion("问".repeat(51)), "密保问题长度必须为2-50位");

        assertRegisterError(d -> d.setSecurityAnswer(null), "密保答案长度必须为2-30位");
        assertRegisterError(d -> d.setSecurityAnswer("答".repeat(31)), "密保答案长度必须为2-30位");

        assertRegisterError(d -> d.setRole(null), "注册角色仅支持学生(1)或老师(2)");
        assertRegisterError(d -> d.setRole(0), "注册角色仅支持学生(1)或老师(2)");
        verify(userMapper, never()).insert(any(UserEntity.class));
    }

    @Test
    @DisplayName("register：学生字段 null/超长、科目数量 null 分支校验")
    void registerStudentFieldBranches() {
        assertRegisterError(d -> d.setGradeStage(null), "请选择当前年级");
        assertRegisterError(d -> d.setGradeStage("年".repeat(21)), "请选择当前年级");
        assertRegisterError(d -> d.setLearningSubject(null), "请选择辅导科目");
        assertRegisterError(d -> d.setLearningSubject("科".repeat(51)), "请选择辅导科目");
        assertRegisterError(d -> d.setLearningGoal("需".repeat(201)), "学习需求不能超过200字");

        RegisterDTO dto = studentDto();
        dto.setLearningSubject("数学");
        when(subjectMapper.selectCount(any())).thenReturn(null);
        assertRegisterError(dto, "请选择有效的辅导科目");
        verify(userMapper, never()).insert(any(UserEntity.class));
    }

    @Test
    @DisplayName("register：老师字段 null/超长、科目 null、价格上下界外、简介边界校验")
    void registerTeacherFieldBranches() {
        assertRegisterError(d -> {
            d.setRole(2);
        }, "院校名称长度必须为2-100位");

        RegisterDTO schoolNull = teacherDto();
        schoolNull.setSchool(null);
        assertRegisterError(schoolNull, "院校名称长度必须为2-100位");
        RegisterDTO schoolLong = teacherDto();
        schoolLong.setSchool("校".repeat(101));
        assertRegisterError(schoolLong, "院校名称长度必须为2-100位");

        RegisterDTO majorNull = teacherDto();
        majorNull.setMajor(null);
        assertRegisterError(majorNull, "专业名称长度必须为2-100位");
        RegisterDTO majorLong = teacherDto();
        majorLong.setMajor("专".repeat(101));
        assertRegisterError(majorLong, "专业名称长度必须为2-100位");

        RegisterDTO gradeNull = teacherDto();
        gradeNull.setGradeLevel(null);
        assertRegisterError(gradeNull, "请选择当前年级");
        RegisterDTO teachNull = teacherDto();
        teachNull.setTeachGrade(null);
        assertRegisterError(teachNull, "请选择可教学段");

        RegisterDTO subjectNull = teacherDto();
        subjectNull.setSubjectId(null);
        assertRegisterError(subjectNull, "请选择有效的可教学科");

        RegisterDTO priceNull = teacherDto();
        priceNull.setPrice(null);
        assertRegisterError(priceNull, "期望时薪需在1-2000元之间");
        RegisterDTO priceHigh = teacherDto();
        priceHigh.setPrice(new BigDecimal("2000.01"));
        assertRegisterError(priceHigh, "期望时薪需在1-2000元之间");

        RegisterDTO introduceNull = teacherDto();
        introduceNull.setIntroduce(null);
        assertRegisterError(introduceNull, "教学经验/个人简介长度必须为10-300位");
        RegisterDTO introduceLong = teacherDto();
        introduceLong.setIntroduce("简".repeat(301));
        assertRegisterError(introduceLong, "教学经验/个人简介长度必须为10-300位");
        verify(userMapper, never()).insert(any(UserEntity.class));
        verify(tutorMapper, never()).insert(any(TutorEntity.class));
    }

    @Test
    @DisplayName("register：用户名计数为 null 可正常注册；学生学习和需求显式 null 落库为 null")
    void registerStudentNullLearningGoalAndNullCountSuccess() {
        when(userMapper.selectCount(any())).thenReturn(null);
        RegisterDTO d = studentDto();
        d.setUsername("a".repeat(20));
        d.setLearningGoal(null);

        service.register(d);

        ArgumentCaptor<UserEntity> captor = ArgumentCaptor.forClass(UserEntity.class);
        verify(userMapper).insert(captor.capture());
        assertEquals("a".repeat(20), captor.getValue().getUsername());
        assertNull(captor.getValue().getLearningGoal());
        verify(tutorMapper, never()).insert(any(TutorEntity.class));
    }

    @Test
    @DisplayName("register：空白学习需求归一为 null，用户名 3 位下界可注册")
    void registerStudentBlankLearningGoalSuccess() {
        RegisterDTO d = studentDto();
        d.setUsername("abc");
        d.setLearningGoal("   ");

        service.register(d);

        ArgumentCaptor<UserEntity> captor = ArgumentCaptor.forClass(UserEntity.class);
        verify(userMapper).insert(captor.capture());
        assertEquals("abc", captor.getValue().getUsername());
        assertNull(captor.getValue().getLearningGoal());
    }

    @Test
    @DisplayName("register：DuplicateKeyException 消息为 null/非用户名唯一键时给出通用冲突提示")
    void registerDuplicateKeyMessageBranches() {
        doThrow(new DuplicateKeyException(null)).when(userMapper).insert(any(UserEntity.class));
        BizException e1 = assertThrows(BizException.class, () -> service.register(studentDto()));
        assertEquals(400, e1.getCode());
        assertEquals("注册信息冲突，请重试", e1.getMessage());

        org.mockito.Mockito.reset(userMapper);
        when(userMapper.selectCount(any())).thenReturn(0L);
        doThrow(new DuplicateKeyException("Duplicate entry for key other_key"))
                .when(userMapper).insert(any(UserEntity.class));
        BizException e2 = assertThrows(BizException.class, () -> service.register(studentDto()));
        assertEquals(400, e2.getCode());
        assertEquals("注册信息冲突，请重试", e2.getMessage());
    }

    @Test
    @DisplayName("register：老师时薪 1 与 2000 边界均可接受并原样写入家教资料")
    void registerTeacherPriceBoundariesAccepted() {
        when(userMapper.insert(any(UserEntity.class))).thenAnswer(inv -> {
            ((UserEntity) inv.getArgument(0)).setId(99L);
            return 1;
        });
        for (String price : new String[]{"1", "2000"}) {
            RegisterDTO d = teacherDto();
            d.setUsername("teacher" + price);
            d.setPrice(new BigDecimal(price));
            service.register(d);
        }
        ArgumentCaptor<TutorEntity> captor = ArgumentCaptor.forClass(TutorEntity.class);
        verify(tutorMapper, times(2)).insert(captor.capture());
        assertEquals(0, BigDecimal.ONE.compareTo(captor.getAllValues().get(0).getPrice()));
        assertEquals(0, new BigDecimal("2000").compareTo(captor.getAllValues().get(1).getPrice()));
    }

    @Test
    @DisplayName("login：用户不存在且达到失败上限给出锁定文案；禁用 status null 可登录且版本 null 按 0")
    void loginNullUserAndNullStatusAndVersionBranches() {
        when(userMapper.selectOne(any())).thenReturn(null);
        when(failLimiter.recordFail("login:fail:nobody", 5, 15L)).thenReturn(5);
        BizException locked = assertThrows(BizException.class,
                () -> service.login(loginDto("nobody", "123456")));
        assertEquals(400, locked.getCode());
        assertEquals("用户名或密码错误，账号已锁定，请15分钟后再试", locked.getMessage());

        when(userMapper.selectOne(any())).thenReturn(user(null, null));
        when(jwtUtil.createToken(10L, 1, 0)).thenReturn("jwt-null-status");
        LoginVO vo = service.login(loginDto("student01", "123456"));
        assertEquals("jwt-null-status", vo.getToken());
        assertEquals(10L, vo.getUserId());
        verify(jwtUtil).createToken(10L, 1, 0);
    }

    @Test
    @DisplayName("getSecurityQuestion：空用户名、密保字段各缺失组合、status null 可查询")
    void getSecurityQuestionBranches() {
        BizException nullName = assertThrows(BizException.class,
                () -> service.getSecurityQuestion(questionDto(null)));
        assertEquals(400, nullName.getCode());
        assertEquals("用户名不能为空", nullName.getMessage());
        BizException blankName = assertThrows(BizException.class,
                () -> service.getSecurityQuestion(questionDto("   ")));
        assertEquals("用户名不能为空", blankName.getMessage());

        UserEntity blankQuestion = userWithSecurity(null);
        blankQuestion.setSecurityQuestion("   ");
        when(userMapper.selectOne(any())).thenReturn(blankQuestion);
        assertThrows(BizException.class, () -> service.getSecurityQuestion(questionDto("student01")));

        UserEntity nullAnswer = userWithSecurity(null);
        nullAnswer.setSecurityAnswer(null);
        when(userMapper.selectOne(any())).thenReturn(nullAnswer);
        assertThrows(BizException.class, () -> service.getSecurityQuestion(questionDto("student01")));

        UserEntity blankAnswer = userWithSecurity(null);
        blankAnswer.setSecurityAnswer("   ");
        when(userMapper.selectOne(any())).thenReturn(blankAnswer);
        assertThrows(BizException.class, () -> service.getSecurityQuestion(questionDto("student01")));

        when(userMapper.selectOne(any())).thenReturn(userWithSecurity(null));
        assertEquals("我的小学校名是什么？",
                service.getSecurityQuestion(questionDto(" student01 ")));
    }

    @Test
    @DisplayName("resetPasswordBySecurity：用户名/答案/新密码校验分支")
    void resetPasswordValidationBranches() {
        BizException nullName = assertThrows(BizException.class,
                () -> service.resetPasswordBySecurity(resetDto(null, "实验小学", "newpass123")));
        assertEquals("用户名不能为空", nullName.getMessage());
        BizException blankName = assertThrows(BizException.class,
                () -> service.resetPasswordBySecurity(resetDto("  ", "实验小学", "newpass123")));
        assertEquals("用户名不能为空", blankName.getMessage());

        for (String answer : new String[]{null, "答", "   ", "答".repeat(31)}) {
            BizException e = assertThrows(BizException.class,
                    () -> service.resetPasswordBySecurity(resetDto("student01", answer, "newpass123")));
            assertEquals(400, e.getCode());
            assertEquals("密保答案长度必须为2-30位", e.getMessage());
        }
        for (String password : new String[]{null, "12345", "p".repeat(21)}) {
            BizException e = assertThrows(BizException.class,
                    () -> service.resetPasswordBySecurity(resetDto("student01", "实验小学", password)));
            assertEquals(400, e.getCode());
            assertEquals("新密码长度必须为6-20位", e.getMessage());
        }
        verify(userMapper, never()).selectOne(any());
    }

    @Test
    @DisplayName("resetPasswordBySecurity：用户不存在/禁用/答案失败到上限/status null 同密码拒绝")
    void resetPasswordUserAndLimitBranches() {
        when(userMapper.selectOne(any())).thenReturn(null);
        BizException missing = assertThrows(BizException.class,
                () -> service.resetPasswordBySecurity(resetDto("nobody", "实验小学", "newpass123")));
        assertEquals(400, missing.getCode());
        assertTrue(missing.getMessage().contains("联系管理员"));

        when(userMapper.selectOne(any())).thenReturn(userWithSecurity(0));
        BizException disabled = assertThrows(BizException.class,
                () -> service.resetPasswordBySecurity(resetDto("student01", "实验小学", "newpass123")));
        assertEquals(403, disabled.getCode());
        assertEquals("账号已被禁用，请联系管理员", disabled.getMessage());

        when(userMapper.selectOne(any())).thenReturn(userWithSecurity(1));
        when(failLimiter.recordFail("forgot:fail:student01", 5, 15L)).thenReturn(5);
        BizException answerLocked = assertThrows(BizException.class,
                () -> service.resetPasswordBySecurity(resetDto("student01", "错误答案", "newpass123")));
        assertEquals(400, answerLocked.getCode());
        assertEquals("密保答案不正确，请15分钟后再试或联系管理员", answerLocked.getMessage());
        verify(userMapper, never()).updateById(any(UserEntity.class));

        when(userMapper.selectOne(any())).thenReturn(userWithSecurity(null));
        BizException samePassword = assertThrows(BizException.class,
                () -> service.resetPasswordBySecurity(resetDto("student01", "实验小学", "123456")));
        assertEquals("新密码不能与原密码相同", samePassword.getMessage());
        verify(userMapper, never()).updateById(any(UserEntity.class));
    }
}