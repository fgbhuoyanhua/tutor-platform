-- 家教预约平台 2026-12-20 验收复核补漏迁移脚本（可重复执行）
-- 合并 2026-12-19 手动验收修复迁移 + 2026-12-20 并发/样例数据补漏
-- 执行前请备份数据库；本脚本已先在本地 tutor_platform 验证

SET NAMES utf8mb4;

-- ========== 1. tutor 重复清理：同一 user_id 保留最新（id 最大）一条 ==========
DELETE t1 FROM tutor t1
JOIN tutor t2 ON t1.user_id = t2.user_id AND t1.id < t2.id;

UPDATE tutor
SET subject_id = 2, grade = '初中', price = 500.00, introduce = '会大象话', rating = 5.00,
    status = 1, cert_status = 0, school = NULL, major = NULL, grade_level = NULL, cert_time = NULL
WHERE user_id = 2 AND price = 120.00;

-- ========== 2. appointment 重复/未来已完成/超 30 天脏数据清理 ==========
DELETE a FROM appointment a
JOIN appointment keep_row
  ON a.student_id = keep_row.student_id
 AND a.tutor_id = keep_row.tutor_id
 AND a.appoint_date = keep_row.appoint_date
 AND a.time_slot = keep_row.time_slot
 AND a.status = keep_row.status
 AND a.id > keep_row.id
WHERE a.status = 3
  AND NOT EXISTS (SELECT 1 FROM study_report r WHERE r.order_id = a.id)
  AND NOT EXISTS (SELECT 1 FROM evaluation e WHERE e.order_id = a.id)
  AND NOT EXISTS (SELECT 1 FROM reschedule rs WHERE rs.order_id = a.id)
  AND NOT EXISTS (SELECT 1 FROM complaint c WHERE c.order_id = a.id);

UPDATE appointment
SET appoint_date = '2026-10-31', time_slot = '13:00-15:00'
WHERE student_id = 4 AND tutor_id = 2 AND status = 3
  AND appoint_date = '2027-01-05' AND time_slot = '15:00-17:00';

DELETE rs FROM reschedule rs
JOIN appointment a ON rs.order_id = a.id
WHERE a.appoint_date > DATE_ADD(CURDATE(), INTERVAL 30 DAY);

DELETE a FROM appointment a
WHERE a.appoint_date > DATE_ADD(CURDATE(), INTERVAL 30 DAY)
  AND NOT EXISTS (SELECT 1 FROM study_report r WHERE r.order_id = a.id)
  AND NOT EXISTS (SELECT 1 FROM evaluation e WHERE e.order_id = a.id)
  AND NOT EXISTS (SELECT 1 FROM complaint c WHERE c.order_id = a.id);

-- 2026-12-20 补漏：未来已完成样例订单 1464 挪到合理过去时间（保留其报告/评价）
UPDATE appointment
SET appoint_date = '2026-12-18', time_slot = '19:00-21:00'
WHERE id = 1464 AND status = 3
  AND appoint_date = '2026-12-24' AND time_slot = '19:00-21:00';

-- 2026-12-20 补漏：活动状态但使用旧时段（非四档白名单）的样例订单作废，避免日历/下单出现非法时段
UPDATE appointment
SET status = 4, cancel_reason = 'SYSTEM', cancel_note = '历史旧时段数据清理（统一四档时段）'
WHERE status IN (0, 1, 2)
  AND time_slot NOT IN ('09:00-11:00', '13:00-15:00', '16:00-18:00', '19:00-21:00');

UPDATE reschedule
SET status = 2, handle_time = NOW(), reject_reason = '历史旧时段数据清理'
WHERE status = 0
  AND order_id IN (SELECT id FROM appointment
                   WHERE status = 4 AND cancel_note LIKE '历史旧时段数据清理%');

-- 调课历史表也统一旧时段并清理仍指向30天后的旧日期，避免订单页调课信息残留旧时段/2027日期
UPDATE reschedule
SET old_slot = CASE old_slot
    WHEN '08:00-10:00' THEN '09:00-11:00'
    WHEN '14:00-16:00' THEN '13:00-15:00'
    WHEN '15:00-17:00' THEN '16:00-18:00'
    ELSE old_slot
END,
new_slot = CASE new_slot
    WHEN '08:00-10:00' THEN '09:00-11:00'
    WHEN '14:00-16:00' THEN '13:00-15:00'
    WHEN '15:00-17:00' THEN '16:00-18:00'
    ELSE new_slot
END
WHERE old_slot IN ('08:00-10:00', '14:00-16:00', '15:00-17:00')
   OR new_slot IN ('08:00-10:00', '14:00-16:00', '15:00-17:00');

UPDATE reschedule r
JOIN appointment a ON r.order_id = a.id
SET r.old_date = a.appoint_date
WHERE r.old_date > DATE_ADD(CURDATE(), INTERVAL 30 DAY);

-- ========== 3. 唯一约束：同一老师账号只能有一条家教信息 ==========
SET @idx_exists := (SELECT COUNT(*) FROM information_schema.STATISTICS
  WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'tutor' AND INDEX_NAME = 'uk_tutor_user');
SET @sql := IF(@idx_exists = 0,
  'ALTER TABLE tutor ADD UNIQUE KEY uk_tutor_user (user_id)', 'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- ========== 4. user 增加地区字段 ==========
SET @col_exists := (SELECT COUNT(*) FROM information_schema.COLUMNS
  WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'user' AND COLUMN_NAME = 'region');
SET @sql := IF(@col_exists = 0,
  "ALTER TABLE `user` ADD COLUMN region VARCHAR(64) NULL COMMENT '所在地区/城市'", 'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- ========== 5. 公告已读表 ==========
CREATE TABLE IF NOT EXISTS announcement_read (
  id BIGINT NOT NULL AUTO_INCREMENT,
  announcement_id BIGINT NOT NULL,
  user_id BIGINT NOT NULL,
  read_time DATETIME NOT NULL,
  PRIMARY KEY (id),
  UNIQUE KEY uk_announcement_user (announcement_id, user_id),
  KEY idx_read_user (user_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='公告已读记录';

-- ========== 6. 消息撤回/双方逻辑删除字段 ==========
SET @col_exists := (SELECT COUNT(*) FROM information_schema.COLUMNS
  WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'message' AND COLUMN_NAME = 'recalled');
SET @sql := IF(@col_exists = 0,
  "ALTER TABLE message ADD COLUMN recalled TINYINT NOT NULL DEFAULT 0 COMMENT '0正常 1已撤回'", 'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @col_exists := (SELECT COUNT(*) FROM information_schema.COLUMNS
  WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'message' AND COLUMN_NAME = 'recalled_time');
SET @sql := IF(@col_exists = 0,
  "ALTER TABLE message ADD COLUMN recalled_time DATETIME NULL COMMENT '撤回时间'", 'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @col_exists := (SELECT COUNT(*) FROM information_schema.COLUMNS
  WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'message' AND COLUMN_NAME = 'deleted_from');
SET @sql := IF(@col_exists = 0,
  "ALTER TABLE message ADD COLUMN deleted_from TINYINT NOT NULL DEFAULT 0 COMMENT '发送方是否删除'", 'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @col_exists := (SELECT COUNT(*) FROM information_schema.COLUMNS
  WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'message' AND COLUMN_NAME = 'deleted_to');
SET @sql := IF(@col_exists = 0,
  "ALTER TABLE message ADD COLUMN deleted_to TINYINT NOT NULL DEFAULT 0 COMMENT '接收方是否删除'", 'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- ========== 7. 学习报告更新时间 ==========
SET @col_exists := (SELECT COUNT(*) FROM information_schema.COLUMNS
  WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'study_report' AND COLUMN_NAME = 'update_time');
SET @sql := IF(@col_exists = 0,
  "ALTER TABLE study_report ADD COLUMN update_time DATETIME NULL COMMENT '更新时间'", 'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- ========== 8. 调课处理时间/拒绝原因 ==========
SET @col_exists := (SELECT COUNT(*) FROM information_schema.COLUMNS
  WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'reschedule' AND COLUMN_NAME = 'handle_time');
SET @sql := IF(@col_exists = 0,
  "ALTER TABLE reschedule ADD COLUMN handle_time DATETIME NULL COMMENT '处理时间'", 'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @col_exists := (SELECT COUNT(*) FROM information_schema.COLUMNS
  WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'reschedule' AND COLUMN_NAME = 'reject_reason');
SET @sql := IF(@col_exists = 0,
  "ALTER TABLE reschedule ADD COLUMN reject_reason VARCHAR(255) NULL COMMENT '拒绝原因'", 'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- ========== 9. 候补队列：同一老师时段同时只允许一个「已通知」 ==========
-- 先清理历史重复已通知（保留最早一条，其余置为已过期 4）
UPDATE slot_waitlist w
JOIN (
  SELECT tutor_id, appoint_date, time_slot, MIN(id) AS keep_id
  FROM slot_waitlist WHERE status = 1
  GROUP BY tutor_id, appoint_date, time_slot HAVING COUNT(*) > 1
) d ON w.tutor_id = d.tutor_id AND w.appoint_date = d.appoint_date
   AND w.time_slot = d.time_slot AND w.status = 1 AND w.id <> d.keep_id
SET w.status = 4;

SET @col_exists := (SELECT COUNT(*) FROM information_schema.COLUMNS
  WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'slot_waitlist' AND COLUMN_NAME = 'notified_flag');
SET @sql := IF(@col_exists = 0,
  "ALTER TABLE slot_waitlist ADD COLUMN notified_flag TINYINT GENERATED ALWAYS AS (CASE WHEN status = 1 THEN 1 ELSE NULL END) STORED", 'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @idx_exists := (SELECT COUNT(*) FROM information_schema.STATISTICS
  WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'slot_waitlist' AND INDEX_NAME = 'uk_waitlist_notified');
SET @sql := IF(@idx_exists = 0,
  'ALTER TABLE slot_waitlist ADD UNIQUE KEY uk_waitlist_notified (tutor_id, appoint_date, time_slot, notified_flag)', 'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- ========== 10. 调课：同一订单同时只允许一条待处理(0)申请 ==========
UPDATE reschedule r
JOIN (
  SELECT order_id, MAX(id) AS keep_id
  FROM reschedule WHERE status = 0 GROUP BY order_id HAVING COUNT(*) > 1
) d ON r.order_id = d.order_id AND r.status = 0 AND r.id <> d.keep_id
SET r.status = 2, r.handle_time = NOW(), r.reject_reason = '历史重复待处理申请清理';

SET @col_exists := (SELECT COUNT(*) FROM information_schema.COLUMNS
  WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'reschedule' AND COLUMN_NAME = 'pending_flag');
SET @sql := IF(@col_exists = 0,
  "ALTER TABLE reschedule ADD COLUMN pending_flag TINYINT GENERATED ALWAYS AS (CASE WHEN status = 0 THEN 1 ELSE NULL END) STORED", 'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @idx_exists := (SELECT COUNT(*) FROM information_schema.STATISTICS
  WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'reschedule' AND INDEX_NAME = 'uk_reschedule_pending');
SET @sql := IF(@idx_exists = 0,
  'ALTER TABLE reschedule ADD UNIQUE KEY uk_reschedule_pending (order_id, pending_flag)', 'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;