-- ============================================================
-- 2026-12-26 授课中超时兜底迁移（status=2 三阶段提醒/介入/自动完成）
-- 说明：
--   1) appointment 新增 5 列：start_time / finish_time / finish_source / finish_remind_count / finish_last_remind_time；
--      全部幂等（列已存在安全跳过），不建新表；
--   2) 历史已完成(status=3)行保持 finish_source='student'，finish_time 保持 NULL（历史无完成时间记录）；
--   3) 历史仍为 status=2 的行用 create_time 保守回填 start_time（无实际开始记录，按下单时间起算三阶段）。
--      影响说明：回填后历史授课中单将从 create_time 起算 T1/T2/T3；执行本迁移前必须先查真实库 status=2 数量
--      及 create_time 是否已超阈值，若有超 14 天的历史 status=2 单，启动新调度前必须先人工确认，避免被立即自动完成。
--      本次 2026-12-26 迁移前实测真实库 status=2 为 0 条。
-- 执行方式（仅增量 ALTER，禁止对业务库执行 init.sql）：
--   mysql --host=127.0.0.1 --port=3306 --user=root --password=root --default-character-set=utf8mb4 tutor_platform < migration_20261226_teaching_timeout.sql
-- ============================================================
USE `tutor_platform`;

SET @start_time_exists = (
  SELECT COUNT(*)
  FROM information_schema.COLUMNS
  WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'appointment' AND COLUMN_NAME = 'start_time'
);
SET @ddl = IF(
  @start_time_exists = 0,
  'ALTER TABLE `appointment` ADD COLUMN `start_time` DATETIME NULL DEFAULT NULL COMMENT ''老师实际开始授课时间'' AFTER `cancel_note`',
  'SELECT ''start_time column already exists'' AS info'
);
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

SET @finish_time_exists = (
  SELECT COUNT(*)
  FROM information_schema.COLUMNS
  WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'appointment' AND COLUMN_NAME = 'finish_time'
);
SET @ddl = IF(
  @finish_time_exists = 0,
  'ALTER TABLE `appointment` ADD COLUMN `finish_time` DATETIME NULL DEFAULT NULL COMMENT ''确认完成/自动完成时间'' AFTER `start_time`',
  'SELECT ''finish_time column already exists'' AS info'
);
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

SET @finish_source_exists = (
  SELECT COUNT(*)
  FROM information_schema.COLUMNS
  WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'appointment' AND COLUMN_NAME = 'finish_source'
);
SET @ddl = IF(
  @finish_source_exists = 0,
  'ALTER TABLE `appointment` ADD COLUMN `finish_source` VARCHAR(20) NOT NULL DEFAULT ''student'' COMMENT ''完成来源：student学生确认/timeout系统超时自动确认/admin管理员代确认'' AFTER `finish_time`',
  'SELECT ''finish_source column already exists'' AS info'
);
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

SET @finish_remind_count_exists = (
  SELECT COUNT(*)
  FROM information_schema.COLUMNS
  WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'appointment' AND COLUMN_NAME = 'finish_remind_count'
);
SET @ddl = IF(
  @finish_remind_count_exists = 0,
  'ALTER TABLE `appointment` ADD COLUMN `finish_remind_count` INT NOT NULL DEFAULT 0 COMMENT ''授课超时确认提醒阶段计数：0未提醒/1已提醒学生/2已转管理员/3系统自动完成'' AFTER `finish_source`',
  'SELECT ''finish_remind_count column already exists'' AS info'
);
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

SET @finish_last_remind_time_exists = (
  SELECT COUNT(*)
  FROM information_schema.COLUMNS
  WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'appointment' AND COLUMN_NAME = 'finish_last_remind_time'
);
SET @ddl = IF(
  @finish_last_remind_time_exists = 0,
  'ALTER TABLE `appointment` ADD COLUMN `finish_last_remind_time` DATETIME NULL DEFAULT NULL COMMENT ''最近一次授课超时提醒时间'' AFTER `finish_remind_count`',
  'SELECT ''finish_last_remind_time column already exists'' AS info'
);
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 历史数据回填（幂等，仅补缺，不覆盖已有真实开始时间）：
-- 历史授课中(status=2)且无开始时间记录的，保守回填 start_time = create_time
UPDATE `appointment` SET `start_time` = `create_time` WHERE `status` = 2 AND `start_time` IS NULL;
-- 历史已完成(status=3)保持 finish_source='student'，finish_time 不伪造、保持原值/NULL
UPDATE `appointment` SET `finish_source` = 'student' WHERE `status` = 3 AND (`finish_source` IS NULL OR `finish_source` = '');

SELECT COLUMN_NAME, COLUMN_TYPE, IS_NULLABLE, COLUMN_DEFAULT
FROM information_schema.COLUMNS
WHERE TABLE_SCHEMA = DATABASE()
  AND TABLE_NAME = 'appointment'
  AND COLUMN_NAME IN ('start_time', 'finish_time', 'finish_source', 'finish_remind_count', 'finish_last_remind_time')
ORDER BY ORDINAL_POSITION;
