package com.tutor.platform.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

/**
 * 登录后设置或修改密保（需校验当前密码，避免他人临时操作已登录设备）
 */
@Data
public class SecurityQuestionUpdateDTO {

    @NotBlank(message = "当前密码不能为空")
    private String currentPassword;

    @NotBlank(message = "密保问题不能为空")
    @Size(min = 2, max = 50, message = "密保问题长度需为2-50位")
    private String securityQuestion;

    @NotBlank(message = "密保答案不能为空")
    @Size(min = 2, max = 30, message = "密保答案长度需为2-30位")
    private String securityAnswer;
}