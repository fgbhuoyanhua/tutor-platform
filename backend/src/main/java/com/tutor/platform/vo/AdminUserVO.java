package com.tutor.platform.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

/**
 * 管理端用户列表视图对象：手机号做脱敏，避免管理员列表页明文暴露完整号码。
 *
 * <p>密码字段不在此 VO 中，从结构上杜绝泄漏。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AdminUserVO {

    private Long id;

    private String username;

    /** 角色：1学生 2老师 3管理员 */
    private Integer role;

    private String realName;

    /** 脱敏手机号：138****8000 */
    private String phone;

    private String avatar;

    /** 0禁用 1正常 */
    private Integer status;

    private LocalDateTime createTime;

    /** 本自然月有效违规次数（非老师为 0） */
    private Integer monthlyViolationCount;

    /** 老师违规限制接单截止时间（无限制为 null） */
    private LocalDateTime restrictUntil;

    /** 账号冻结截止时间（非处罚冻结为 null） */
    private LocalDateTime freezeUntil;

    /** 是否已触发永久封禁（老师且 status=0、无冻结截止、累计违规达到封禁阈值） */
    private Boolean banned;

    /** 老师信用分 */
    private Integer creditScore;

    /** 老师累计违规次数 */
    private Integer violationCount;

    /** 是否因处罚被强制下架 */
    private Integer penaltyOffline;

    /** 家教信息状态：0待审核 1已上架 2已下架（非老师为空） */
    private Integer tutorStatus;
}
