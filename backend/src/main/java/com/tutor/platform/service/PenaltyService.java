package com.tutor.platform.service;

import java.time.LocalDateTime;

/** 违规阶梯处罚：自然月累计违规次数 → 警告 / 限制接单 / 冻结 / 封禁 */
public interface PenaltyService {

    /** 每次新增违规后调用；只有当月次数恰好命中阈值时才升级处罚，避免重复处罚 */
    void evaluate(Long tutorUserId, LocalDateTime now);

    /** 自动解冻到期账号（仅处理 status=0 且 freeze_until 非空且已到期，手动禁用不受影响） */
    int restoreExpired(LocalDateTime now);
}