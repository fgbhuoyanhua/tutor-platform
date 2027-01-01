-- ============================================================
-- 2027-01-01 教师可授课时间管理（一期）迁移：周模板 + 日期例外
-- 说明：
--   1) 仅新增两张空表 tutor_availability_rule / tutor_schedule_exception；
--      不改动任何现有表结构与业务数据（16 -> 18 张表）；
--   2) tutor_id 统一为老师用户ID（user.id，role=2），与 appointment.tutor_id 同口径，
--      不是家教信息表 tutor.id；
--   3) 幂等：CREATE TABLE IF NOT EXISTS，可重复执行；
--   4) 一期仅建表，不接入下单/调课/候补校验（二期再做）；
--   5) 执行前请先备份真实库（mysqldump），严禁对业务库执行 init.sql。
-- 执行方式（仅增量建表，作用于指定库，脚本不含 USE）：
--   mysql --host=127.0.0.1 --port=3306 --user=root --password=root --default-character-set=utf8mb4 tutor_platform < migration_20270101_tutor_availability.sql
-- ============================================================

CREATE TABLE IF NOT EXISTS `tutor_availability_rule` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键',
  `tutor_id` bigint NOT NULL COMMENT '老师用户ID（user.id，与 appointment.tutor_id 一致）',
  `weekday` tinyint NOT NULL COMMENT '星期：1=周一 … 7=周日（ISO-8601）',
  `time_slot` varchar(20) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '固定时段：09:00-11:00/13:00-15:00/16:00-18:00/19:00-21:00',
  `enabled` tinyint(1) NOT NULL DEFAULT '1' COMMENT '1可授课 0不可授课',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_tutor_weekday_slot` (`tutor_id`, `weekday`, `time_slot`),
  KEY `idx_tutor_availability_rule_tutor` (`tutor_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='老师周可授课模板（存在任意行=已配置；保存时按老师整表28行替换）';

CREATE TABLE IF NOT EXISTS `tutor_schedule_exception` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键',
  `tutor_id` bigint NOT NULL COMMENT '老师用户ID（user.id，与 appointment.tutor_id 一致）',
  `exception_date` date NOT NULL COMMENT '例外日期（Asia/Shanghai）',
  `time_slot` varchar(20) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '固定时段',
  `available` tinyint(1) NOT NULL COMMENT '1临时加开 0停课/请假',
  `note` varchar(100) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '备注（≤100字，可空）',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_tutor_exception_slot` (`tutor_id`, `exception_date`, `time_slot`),
  KEY `idx_tutor_exception_date` (`tutor_id`, `exception_date`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='老师日期例外（优先于周模板；仅设置/展示今天起30天）';

-- 迁移后校验：应输出两张新表及其列数/索引
SELECT TABLE_NAME, COLUMN_NAME, COLUMN_TYPE, IS_NULLABLE, COLUMN_DEFAULT, COLUMN_COMMENT
FROM information_schema.COLUMNS
WHERE TABLE_SCHEMA = DATABASE()
  AND TABLE_NAME IN ('tutor_availability_rule', 'tutor_schedule_exception')
ORDER BY TABLE_NAME, ORDINAL_POSITION;

SELECT TABLE_NAME, INDEX_NAME, NON_UNIQUE, GROUP_CONCAT(COLUMN_NAME ORDER BY SEQ_IN_INDEX) AS cols
FROM information_schema.STATISTICS
WHERE TABLE_SCHEMA = DATABASE()
  AND TABLE_NAME IN ('tutor_availability_rule', 'tutor_schedule_exception')
GROUP BY TABLE_NAME, INDEX_NAME, NON_UNIQUE
ORDER BY TABLE_NAME, INDEX_NAME;
