package com.tutor.platform.service;

import com.tutor.platform.dto.ForgotQuestionDTO;
import com.tutor.platform.dto.ForgotResetDTO;
import com.tutor.platform.dto.LoginDTO;
import com.tutor.platform.dto.RegisterDTO;
import com.tutor.platform.vo.LoginVO;

/**
 * 认证服务：验证码、注册、登录、密保找回密码
 */
public interface AuthService {

    /** 发送短信验证码（毕设用 Redis 缓存 + 日志输出，不接真实短信通道） */
    void sendCode(String phone);

    void register(RegisterDTO dto);

    LoginVO login(LoginDTO dto);

    /** 忘记密码第一步：返回账号设置的密保问题；账号不存在或未设置密保时提示联系管理员 */
    String getSecurityQuestion(ForgotQuestionDTO dto);

    /** 忘记密码第二步：校验密保答案后重置密码 */
    void resetPasswordBySecurity(ForgotResetDTO dto);
}
