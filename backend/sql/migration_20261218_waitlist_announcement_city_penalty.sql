-- ============================================================
-- 2026-12-18 新增五功能迁移脚本
-- F1 候补队列 slot_waitlist
-- F2 教师排行榜（仅查询，无新表）
-- F3 系统公告 announcement
-- F4 城市筛选 tutor.city
-- F5 违规阶梯处罚 tutor.restrict_until / user.freeze_until
-- 说明：在 tutor_platform 库执行一次；历史表结构与数据不改。
-- ============================================================

CREATE TABLE IF NOT EXISTS slot_waitlist (
  id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
  student_id BIGINT NOT NULL COMMENT '学生 user.id',
  tutor_id BIGINT NOT NULL COMMENT '老师 user.id（与 appointment.tutor_id 同口径）',
  appoint_date DATE NOT NULL,
  time_slot VARCHAR(20) NOT NULL,
  status TINYINT NOT NULL DEFAULT 0 COMMENT '0等待中 1已通知 2已转化 3已取消 4已过期',
  create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  notified_at DATETIME NULL,
  expire_time DATETIME NULL COMMENT '已通知后的截止时间',
  active_flag TINYINT GENERATED ALWAYS AS (CASE WHEN status IN (0,1) THEN 1 ELSE NULL END) STORED,
  UNIQUE KEY uk_wait_student_slot (student_id, tutor_id, appoint_date, time_slot, active_flag),
  KEY idx_wait_slot (tutor_id, appoint_date, time_slot, status, create_time)
) COMMENT '时段候补队列表';

CREATE TABLE IF NOT EXISTS announcement (
  id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
  title VARCHAR(100) NOT NULL,
  content TEXT NOT NULL,
  status TINYINT NOT NULL DEFAULT 0 COMMENT '0草稿 1已发布',
  pinned TINYINT NOT NULL DEFAULT 0 COMMENT '1置顶',
  create_by BIGINT NULL COMMENT '管理员 user.id',
  create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  update_time DATETIME NULL,
  KEY idx_announcement_status (status, pinned, create_time)
) COMMENT '系统公告表';

-- F4 城市字段
ALTER TABLE tutor ADD COLUMN city VARCHAR(50) NOT NULL DEFAULT '' COMMENT '所在城市' AFTER violation_count;

-- 现有两条演示数据填城市（不改行数、不改其他字段）
UPDATE tutor SET city = '苏州' WHERE id IN (1, 2) AND city = '';

-- F5 处罚阶梯字段
ALTER TABLE tutor ADD COLUMN restrict_until DATETIME NULL COMMENT '违规限制接单截止时间' AFTER city;
ALTER TABLE `user` ADD COLUMN freeze_until DATETIME NULL COMMENT '违规冻结截止时间' AFTER status;