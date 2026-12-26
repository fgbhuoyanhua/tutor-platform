package com.tutor.platform.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.math.BigDecimal;

/**
 * 注册请求参数（账号密码 + 密保 + 角色资料，无手机号/短信验证码）
 */
@Data
public class RegisterDTO {

    @NotBlank(message = "用户名不能为空")
    @Size(min = 3, max = 20, message = "用户名长度需为3-20位")
    private String username;

    @NotBlank(message = "密码不能为空")
    @Size(min = 6, max = 20, message = "密码长度需为6-20位")
    private String password;

    /** 密保问题（忘记密码时用于找回） */
    @NotBlank(message = "密保问题不能为空")
    @Size(min = 2, max = 50, message = "密保问题长度需为2-50位")
    private String securityQuestion;

    /** 密保答案（服务端 BCrypt 加密存储，不区分英文大小写） */
    @NotBlank(message = "密保答案不能为空")
    @Size(min = 2, max = 30, message = "密保答案长度需为2-30位")
    private String securityAnswer;

    /** 姓名/称呼（2-20位） */
    private String realName;

    /** 所在城市（2-64位） */
    private String region;

    /** 注册角色：1学生 2老师（默认学生）；禁止注册管理员(3) */
    @Min(value = 1, message = "注册角色仅支持学生(1)或老师(2)")
    @Max(value = 2, message = "注册角色仅支持学生(1)或老师(2)")
    private Integer role = 1;

    // ==================== 学生注册资料 ====================

    /** 当前年级：小学/初一/初二/初三/高一/高二/高三/大学/成人 */
    private String gradeStage;

    /** 辅导科目（科目名称） */
    private String learningSubject;

    /** 学习需求/目标（选填，200字以内） */
    private String learningGoal;

    // ==================== 老师注册资料 ====================

    /** 就读/毕业院校 */
    private String school;

    /** 专业 */
    private String major;

    /** 当前年级：大一/大二/大三/大四/研一/研二/研三 */
    private String gradeLevel;

    /** 可教学段：小学/初中/高中/全学段 */
    private String teachGrade;

    /** 可教学科 subject.id */
    private Long subjectId;

    /** 期望时薪（元/小时，1-2000） */
    private BigDecimal price;

    /** 教学经验/个人简介（10-300字） */
    private String introduce;
}