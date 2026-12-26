package com.tutor.platform.entity;

import com.baomidou.mybatisplus.annotation.FieldStrategy;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.fasterxml.jackson.annotation.JsonIgnore;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 用户表
 */
@Data
@TableName("user")
public class UserEntity {

    @TableId(type = IdType.AUTO)
    private Long id;

    private String username;

    /** BCrypt 加密密码，序列化时忽略 */
    @JsonIgnore
    private String password;

    /** 角色：1学生 2老师 3管理员 */
    private Integer role;

    private String realName;

    private String phone;

    private String avatar;

    /** 所在地区/城市 */
    private String region;

    /** 学生资料：当前年级 */
    private String gradeStage;

    /** 学生资料：辅导科目 */
    private String learningSubject;

    /** 学生资料：学习需求/目标 */
    private String learningGoal;

    /** 密保问题（忘记密码时展示） */
    private String securityQuestion;

    /** BCrypt 加密的密保答案，序列化时忽略，永不明文返回 */
    @JsonIgnore
    private String securityAnswer;

    /**
     * JWT 令牌版本：改密/密保找回/管理员重置密码后原子自增，旧 token 版本不一致立即失效。
     * 默认 0 兼容旧数据；禁止通过 updateById 写回旧值，更新统一走 UserMapper.incrementTokenVersion。
     * 属于服务端鉴权内部状态，不随资料接口返回给客户端。
     */
    @JsonIgnore
    @TableField(updateStrategy = FieldStrategy.NEVER)
    private Integer tokenVersion = 0;

    /** 0禁用 1正常 */
    private Integer status;

    /** 违规冻结截止时间（仅自动冻结写入；管理员手动禁用不写） */
    private LocalDateTime freezeUntil;

    private LocalDateTime createTime;
}
