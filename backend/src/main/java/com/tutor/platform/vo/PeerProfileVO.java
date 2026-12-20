package com.tutor.platform.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;

/**
 * 私聊头像资料卡：仅返回公开展示字段，不含手机号、账号名、密码等隐私信息
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class PeerProfileVO {

    private Long userId;

    /** 老师角色对应的家教档案 id，用于跳转老师主页；非老师为空 */
    private Long tutorId;

    private String name;

    /** 1学生 2老师 3管理员 */
    private Integer role;

    private String roleLabel;

    private String avatar;

    /** 所在地区 */
    private String region;

    /** 老师公开资料（仅 role=2 且有家教信息时返回） */
    private String subjectName;

    private String grade;

    private BigDecimal price;

    private BigDecimal rating;

    private String city;

    /** 以下认证资料仅认证通过后返回 */
    private String school;

    private String major;

    private String gradeLevel;

    private String introduce;

    private Integer certStatus;
}