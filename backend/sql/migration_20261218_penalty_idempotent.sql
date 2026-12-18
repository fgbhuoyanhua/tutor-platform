-- ============================================================
-- 2026-12-18 审阅问题修复：违规处罚幂等 + 冻结同步下架
-- 问题 3：处罚等级持久化（换月归零，同一等级每月只执行一次）
-- 问题 2：记录「因处罚被强制下架」，解冻/启用时只恢复这类
-- 说明：在 tutor_platform 库执行一次；不新增表、不改历史数据行数。
-- ============================================================

ALTER TABLE tutor
  ADD COLUMN penalty_period CHAR(7) NULL COMMENT '最近一次处罚所属月份 yyyy-MM' AFTER restrict_until,
  ADD COLUMN penalty_level TINYINT NOT NULL DEFAULT 0 COMMENT '当月已执行处罚等级：0无 1限制接单 2冻结 3封禁' AFTER penalty_period,
  ADD COLUMN penalty_offline TINYINT NOT NULL DEFAULT 0 COMMENT '1=因处罚被强制下架，解冻/启用时仅恢复此类' AFTER penalty_level;

-- 回填：把上线前已经生效的处罚记为「本月已发放等级」，避免部署后重复处罚
-- 冻结优先于限制接单：被冻结的老师此前通常也有 restrict_until
UPDATE tutor t
JOIN `user` u ON u.id = t.user_id
SET t.penalty_period = DATE_FORMAT(NOW(), '%Y-%m'),
    t.penalty_level = CASE
        WHEN u.status = 0 AND u.freeze_until IS NOT NULL THEN 2
        WHEN t.restrict_until IS NOT NULL THEN 1
        ELSE 0
    END
WHERE (u.status = 0 AND u.freeze_until IS NOT NULL)
   OR t.restrict_until IS NOT NULL;