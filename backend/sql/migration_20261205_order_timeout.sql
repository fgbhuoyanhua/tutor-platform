-- ============================================================
-- 二期：老师超时未确认（提醒 → 管理员介入 → 自动关闭）
-- 日期：2026-12-05
-- 说明：幂等脚本，可重复执行（按 information_schema 判断后再 ALTER）
-- 存量库：mysql -uroot -proot tutor_platform < migration_20261205_order_timeout.sql
-- 注意：不要用 init.sql 升级存量库（含 DROP TABLE）
-- ============================================================
USE tutor_platform;

DROP PROCEDURE IF EXISTS sp_add_col_if_absent;
DELIMITER $$
CREATE PROCEDURE sp_add_col_if_absent(IN t VARCHAR(64), IN c VARCHAR(64), IN ddl VARCHAR(512))
BEGIN
  IF NOT EXISTS (SELECT 1 FROM information_schema.COLUMNS
                 WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = t AND COLUMN_NAME = c) THEN
    SET @sql = CONCAT('ALTER TABLE `', t, '` ADD COLUMN ', ddl);
    PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;
  END IF;
END$$
DELIMITER ;

-- 1. 提醒计数：0 未提醒 / 1 已过 T1 / 2 已过 T2 / 3 已过 T3（管理员再催会继续 +1）
CALL sp_add_col_if_absent('appointment', 'remind_count',
  "`remind_count` INT NOT NULL DEFAULT 0 COMMENT '已提醒次数（0未提醒 1T1 2T2 3T3，管理员再催继续累加）'");
-- 2. 最近一次提醒时间
CALL sp_add_col_if_absent('appointment', 'last_remind_time',
  "`last_remind_time` DATETIME DEFAULT NULL COMMENT '最近一次提醒时间'");
-- 3. 取消来源：student 学生取消 / timeout 系统超时自动关闭 / admin 管理员代取消
CALL sp_add_col_if_absent('appointment', 'cancel_reason',
  "`cancel_reason` VARCHAR(20) DEFAULT NULL COMMENT '取消来源：student/timeout/admin'");
-- 4. 取消说明（管理员代取消必填理由；系统自动关闭写固定文案）
CALL sp_add_col_if_absent('appointment', 'cancel_note',
  "`cancel_note` VARCHAR(255) DEFAULT NULL COMMENT '取消说明/理由'");
DROP PROCEDURE IF EXISTS sp_add_col_if_absent;

-- 5. 超时扫描索引：status=0 + create_time <= 阈值
SET @idx_exists = (SELECT COUNT(*) FROM information_schema.STATISTICS
                   WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'appointment'
                     AND INDEX_NAME = 'idx_status_create');
SET @sql = IF(@idx_exists = 0,
  'ALTER TABLE `appointment` ADD INDEX `idx_status_create` (`status`, `create_time`)',
  'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- 6. 历史学生取消订单补来源（只补空值，不覆盖 timeout/admin）
UPDATE `appointment`
SET `cancel_reason` = 'student'
WHERE `status` = 4 AND `cancel_reason` IS NULL;

SELECT COLUMN_NAME, COLUMN_TYPE, COLUMN_DEFAULT, COLUMN_COMMENT
FROM information_schema.COLUMNS
WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'appointment'
  AND COLUMN_NAME IN ('remind_count', 'last_remind_time', 'cancel_reason', 'cancel_note');
