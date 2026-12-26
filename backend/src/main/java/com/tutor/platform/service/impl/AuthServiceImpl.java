package com.tutor.platform.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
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
import com.tutor.platform.service.AuthService;
import com.tutor.platform.vo.LoginVO;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;

/**
 * 认证服务实现：账号密码注册（无手机号/短信验证码）→ 按角色写入资料 → 登录（JWT + 角色）
 * 老师注册时同步创建待审核的家教资料；找回密码走密保校验。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AuthServiceImpl implements AuthService {

    private static final BCryptPasswordEncoder ENCODER = new BCryptPasswordEncoder();
    private static final String CODE_KEY = "sms:code:";
    private static final long CODE_EXPIRE_MINUTES = 5;
    /** 老师注册可选的当前年级（与资格认证页保持一致） */
    private static final Set<String> GRADE_LEVELS = Set.of("大一", "大二", "大三", "大四", "研一", "研二", "研三");
    /** 学生注册可选当前年级（与 Web Register.vue、小程序 register.uvue 保持一致） */
    private static final Set<String> STUDENT_GRADE_STAGES = Set.of(
            "小学", "初一", "初二", "初三", "高一", "高二", "高三", "大学", "成人");
    /** 老师注册可选的可教学段 */
    private static final Set<String> TEACH_GRADES = Set.of("小学", "初中", "高中", "全学段");

    private final UserMapper userMapper;
    private final TutorMapper tutorMapper;
    private final SubjectMapper subjectMapper;
    private final StringRedisTemplate redisTemplate;
    private final JwtUtil jwtUtil;
    private final FailLimiter failLimiter;
    private final UserStatusCache userStatusCache;

    @Value("${app.sms-mock:false}")
    private boolean smsMock;

    @Value("${app.login.max-fail:5}")
    private int maxFail;

    @Value("${app.login.lock-minutes:15}")
    private long lockMinutes;

    @Override
    public void sendCode(String phone) {
        String code = String.format("%06d", ThreadLocalRandom.current().nextInt(1000000));
        // 毕设阶段不接真实短信通道：验证码写入 Redis 并打印到日志，便于联调
        try {
            redisTemplate.opsForValue().set(CODE_KEY + phone, code, CODE_EXPIRE_MINUTES, TimeUnit.MINUTES);
        } catch (Exception e) {
            if (!smsMock) {
                throw new BizException("验证码服务暂不可用，请稍后再试");
            }
            log.warn("[验证码] Redis 不可用，mock 模式跳过存储：{}", e.getMessage());
        }
        log.info("[验证码] phone={}, code={}, 有效期{}分钟", phone, code, CODE_EXPIRE_MINUTES);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void register(RegisterDTO dto) {
        // 输入验证：用户名
        String username = dto.getUsername() == null ? "" : dto.getUsername().trim();
        if (username.length() < 3 || username.length() > 20) {
            throw new BizException(400, "用户名长度必须为3-20位");
        }
        // 输入验证：密码强度
        if (dto.getPassword() == null || dto.getPassword().length() < 6 || dto.getPassword().length() > 20) {
            throw new BizException(400, "密码长度必须为6-20位");
        }
        // 输入验证：姓名
        String realName = dto.getRealName() == null ? "" : dto.getRealName().trim();
        if (realName.length() < 2 || realName.length() > 20) {
            throw new BizException(400, "姓名长度必须为2-20位");
        }
        // 输入验证：所在城市
        String region = dto.getRegion() == null ? "" : dto.getRegion().trim();
        if (region.length() < 2 || region.length() > 64) {
            throw new BizException(400, "所在城市长度必须为2-64位");
        }
        // 输入验证：密保问题与答案（去掉首尾空格后判断长度，答案后面 BCrypt 加密存储）
        String question = dto.getSecurityQuestion() == null ? "" : dto.getSecurityQuestion().trim();
        if (question.length() < 2 || question.length() > 50) {
            throw new BizException(400, "密保问题长度必须为2-50位");
        }
        String rawAnswer = dto.getSecurityAnswer() == null ? "" : dto.getSecurityAnswer().trim();
        if (rawAnswer.length() < 2 || rawAnswer.length() > 30) {
            throw new BizException(400, "密保答案长度必须为2-30位");
        }
        // 服务层兜底：注册角色仅允许学生(1)/老师(2)，防止越权注册管理员(3)
        if (dto.getRole() == null || (dto.getRole() != 1 && dto.getRole() != 2)) {
            throw new BizException(400, "注册角色仅支持学生(1)或老师(2)");
        }

        // 按身份校验注册资料
        String gradeStage = null;
        String learningSubject = null;
        String learningGoal = null;
        String school = null;
        String major = null;
        String gradeLevel = null;
        String teachGrade = null;
        Long subjectId = null;
        BigDecimal price = null;
        String introduce = null;
        if (dto.getRole() == 1) {
            gradeStage = dto.getGradeStage() == null ? "" : dto.getGradeStage().trim();
            if (gradeStage.isEmpty() || gradeStage.length() > 20) {
                throw new BizException(400, "请选择当前年级");
            }
            if (!STUDENT_GRADE_STAGES.contains(gradeStage)) {
                throw new BizException(400, "请选择有效的当前年级");
            }
            learningSubject = dto.getLearningSubject() == null ? "" : dto.getLearningSubject().trim();
            if (learningSubject.isEmpty() || learningSubject.length() > 50) {
                throw new BizException(400, "请选择辅导科目");
            }
            Long learningSubjectCount = subjectMapper.selectCount(new LambdaQueryWrapper<SubjectEntity>()
                    .eq(SubjectEntity::getName, learningSubject));
            if (learningSubjectCount == null || learningSubjectCount == 0) {
                throw new BizException(400, "请选择有效的辅导科目");
            }
            learningGoal = dto.getLearningGoal() == null ? "" : dto.getLearningGoal().trim();
            if (learningGoal.length() > 200) {
                throw new BizException(400, "学习需求不能超过200字");
            }
        } else {
            school = dto.getSchool() == null ? "" : dto.getSchool().trim();
            if (school.length() < 2 || school.length() > 100) {
                throw new BizException(400, "院校名称长度必须为2-100位");
            }
            major = dto.getMajor() == null ? "" : dto.getMajor().trim();
            if (major.length() < 2 || major.length() > 100) {
                throw new BizException(400, "专业名称长度必须为2-100位");
            }
            gradeLevel = dto.getGradeLevel() == null ? "" : dto.getGradeLevel().trim();
            if (!GRADE_LEVELS.contains(gradeLevel)) {
                throw new BizException(400, "请选择当前年级");
            }
            teachGrade = dto.getTeachGrade() == null ? "" : dto.getTeachGrade().trim();
            if (!TEACH_GRADES.contains(teachGrade)) {
                throw new BizException(400, "请选择可教学段");
            }
            subjectId = dto.getSubjectId();
            if (subjectId == null || subjectMapper.selectById(subjectId) == null) {
                throw new BizException(400, "请选择有效的可教学科");
            }
            price = dto.getPrice();
            if (price == null || price.compareTo(BigDecimal.ONE) < 0 || price.compareTo(new BigDecimal("2000")) > 0) {
                throw new BizException(400, "期望时薪需在1-2000元之间");
            }
            introduce = dto.getIntroduce() == null ? "" : dto.getIntroduce().trim();
            if (introduce.length() < 10 || introduce.length() > 300) {
                throw new BizException(400, "教学经验/个人简介长度必须为10-300位");
            }
        }

        Long nameExists = userMapper.selectCount(new LambdaQueryWrapper<UserEntity>()
                .eq(UserEntity::getUsername, username));
        if (nameExists != null && nameExists > 0) {
            throw new BizException("用户名已存在");
        }
        LocalDateTime now = LocalDateTime.now();
        UserEntity user = new UserEntity();
        user.setUsername(username);
        user.setPassword(ENCODER.encode(dto.getPassword()));
        user.setSecurityQuestion(question);
        user.setSecurityAnswer(SecurityAnswerUtil.encode(rawAnswer));
        user.setRole(dto.getRole());
        user.setRealName(realName);
        user.setRegion(region);
        user.setGradeStage(gradeStage);
        user.setLearningSubject(learningSubject);
        user.setLearningGoal(learningGoal == null || learningGoal.isEmpty() ? null : learningGoal);
        user.setStatus(1);
        user.setCreateTime(now);
        try {
            userMapper.insert(user);
        } catch (org.springframework.dao.DuplicateKeyException ex) {
            // 并发注册兜底：唯一索引冲突时给出精确提示（uk_username）
            String msg = ex.getMessage() == null ? "" : ex.getMessage().toLowerCase();
            if (msg.contains("uk_username")) {
                throw new BizException(400, "用户名已存在");
            }
            throw new BizException(400, "注册信息冲突，请重试");
        }

        // 老师注册时直接生成待审核的家教资料，登录后在「我的家教信息」可继续修改并做资格认证
        if (dto.getRole() == 2) {
            TutorEntity tutor = new TutorEntity();
            tutor.setUserId(user.getId());
            tutor.setSubjectId(subjectId);
            tutor.setGrade(teachGrade);
            tutor.setPrice(price);
            tutor.setIntroduce(introduce);
            tutor.setRating(new BigDecimal("5.00"));
            tutor.setStatus(0);
            tutor.setSchool(school);
            tutor.setMajor(major);
            tutor.setGradeLevel(gradeLevel);
            tutor.setCertStatus(0);
            tutor.setCreditScore(100);
            tutor.setViolationCount(0);
            tutor.setCity(region);
            tutor.setCreateTime(now);
            tutorMapper.insert(tutor);
        }
    }

    @Override
    public LoginVO login(LoginDTO dto) {
        String lockKey = "login:fail:" + dto.getUsername();
        // 登录限流：连续失败达到上限后锁定一段时间（Redis 优先，本地降级）
        if (failLimiter.isLocked(lockKey, maxFail)) {
            throw new BizException(429, "登录失败次数过多，账号已锁定，请" + lockMinutes + "分钟后再试");
        }
        UserEntity user = userMapper.selectOne(new LambdaQueryWrapper<UserEntity>()
                .eq(UserEntity::getUsername, dto.getUsername())
                .last("limit 1"));
        if (user == null || !ENCODER.matches(dto.getPassword(), user.getPassword())) {
            int cnt = failLimiter.recordFail(lockKey, maxFail, lockMinutes);
            int remain = Math.max(0, maxFail - cnt);
            throw new BizException(400, remain > 0
                    ? "用户名或密码错误，还可尝试" + remain + "次"
                    : "用户名或密码错误，账号已锁定，请" + lockMinutes + "分钟后再试");
        }
        if (user.getStatus() != null && user.getStatus() == 0) {
            throw new BizException(403, "账号已被禁用");
        }
        // 登录成功清除失败记录
        failLimiter.clear(lockKey);
        int tokenVersion = user.getTokenVersion() == null ? 0 : user.getTokenVersion();
        String token = jwtUtil.createToken(user.getId(), user.getRole(), tokenVersion);
        // 登录响应带角色，客户端据此按角色分发页面（学生/老师/管理员双端登录）
        return LoginVO.builder()
                .token(token)
                .userId(user.getId())
                .username(user.getUsername())
                .realName(user.getRealName())
                .role(user.getRole())
                .avatar(user.getAvatar())
                .region(user.getRegion())
                .build();
    }

    @Override
    public String getSecurityQuestion(ForgotQuestionDTO dto) {
        String username = dto.getUsername() == null ? "" : dto.getUsername().trim();
        if (username.isEmpty()) {
            throw new BizException(400, "用户名不能为空");
        }
        UserEntity user = userMapper.selectOne(new LambdaQueryWrapper<UserEntity>()
                .eq(UserEntity::getUsername, username)
                .last("limit 1"));
        if (user == null || !hasSecurityQuestion(user)) {
            throw new BizException(400, "账号不存在或尚未设置密保，请联系管理员重置密码");
        }
        if (user.getStatus() != null && user.getStatus() == 0) {
            throw new BizException(403, "账号已被禁用，请联系管理员");
        }
        return user.getSecurityQuestion();
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void resetPasswordBySecurity(ForgotResetDTO dto) {
        String username = dto.getUsername() == null ? "" : dto.getUsername().trim();
        if (username.isEmpty()) {
            throw new BizException(400, "用户名不能为空");
        }
        String rawAnswer = dto.getSecurityAnswer() == null ? "" : dto.getSecurityAnswer().trim();
        if (rawAnswer.length() < 2 || rawAnswer.length() > 30) {
            throw new BizException(400, "密保答案长度必须为2-30位");
        }
        if (dto.getNewPassword() == null || dto.getNewPassword().length() < 6 || dto.getNewPassword().length() > 20) {
            throw new BizException(400, "新密码长度必须为6-20位");
        }
        String failKey = "forgot:fail:" + username;
        // 密保答案限流：防止通过公开找回接口暴力猜答案
        if (failLimiter.isLocked(failKey, maxFail)) {
            throw new BizException(429, "密保答案错误次数过多，请" + lockMinutes + "分钟后再试");
        }
        UserEntity user = userMapper.selectOne(new LambdaQueryWrapper<UserEntity>()
                .eq(UserEntity::getUsername, username)
                .last("limit 1"));
        if (user == null || !hasSecurityQuestion(user)) {
            throw new BizException(400, "账号不存在或尚未设置密保，请联系管理员重置密码");
        }
        if (user.getStatus() != null && user.getStatus() == 0) {
            throw new BizException(403, "账号已被禁用，请联系管理员");
        }
        if (!SecurityAnswerUtil.matches(rawAnswer, user.getSecurityAnswer())) {
            int cnt = failLimiter.recordFail(failKey, maxFail, lockMinutes);
            int remain = Math.max(0, maxFail - cnt);
            throw new BizException(400, remain > 0
                    ? "密保答案不正确，还可尝试" + remain + "次"
                    : "密保答案不正确，请" + lockMinutes + "分钟后再试或联系管理员");
        }
        if (ENCODER.matches(dto.getNewPassword(), user.getPassword())) {
            throw new BizException(400, "新密码不能与原密码相同");
        }
        UserEntity upd = new UserEntity();
        upd.setId(user.getId());
        upd.setPassword(ENCODER.encode(dto.getNewPassword()));
        userMapper.updateById(upd);
        // 密保找回成功后让旧 JWT 立即失效：原子自增版本并清理缓存
        userMapper.incrementTokenVersion(user.getId());
        userStatusCache.evict(user.getId());
        // 重置成功：清除密保失败记录与登录失败锁定，用户可立即用新密码登录
        failLimiter.clear(failKey);
        failLimiter.clear("login:fail:" + username);
    }

    private boolean hasSecurityQuestion(UserEntity user) {
        return user.getSecurityQuestion() != null && !user.getSecurityQuestion().trim().isEmpty()
                && user.getSecurityAnswer() != null && !user.getSecurityAnswer().trim().isEmpty();
    }
}
