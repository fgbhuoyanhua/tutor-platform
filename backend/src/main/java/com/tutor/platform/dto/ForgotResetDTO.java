package com.tutor.platform.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

/**
 * 忘记密码第二步：通过密保答案重置密码
 */
@Data
public class ForgotResetDTO {

    @NotBlank(message = "用户名不能为空")
    @Size(min = 3, max = 20, message = "用户名长度需为3-20位")
    private String username;

    @NotBlank(message = "密保答案不能为空")
    @Size(min = 2, max = 30, message = "密保答案长度需为2-30位")
    private String securityAnswer;

    @NotBlank(message = "新密码不能为空")
    @Size(min = 6, max = 20, message = "新密码长度需为6-20位")
    private String newPassword;
}