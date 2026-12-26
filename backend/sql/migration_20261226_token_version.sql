-- ============================================================
-- 2026-12-26 改密/密保找回/管理员重置后旧 JWT 立即失效（token_version 方案）
-- 说明：为 user 表增加 token_version，旧数据默认 0；改密成功时原子自增，
--       拦截器比对 JWT 中的 ver 声明（旧 token 无 ver 声明按 0 处理）。
-- 执行方式（仅增量 ALTER，禁止对业务库执行 init.sql）：
--   mysql --host=127.0.0.1 --port=3306 --user=root --password=root --default-character-set=utf8mb4 tutor_platform < migration_20261226_token_version.sql
-- 幂等：列已存在时跳过 ALTER，可重复执行。
-- ============================================================
USE `tutor_platform`;

SET @token_version_exists = (
  SELECT COUNT(*)
  FROM information_schema.COLUMNS
  WHERE TABLE_SCHEMA = DATABASE()
    AND TABLE_NAME = 'user'
    AND COLUMN_NAME = 'token_version'
);

SET @ddl = IF(
  @token_version_exists = 0,
  'ALTER TABLE `user` ADD COLUMN `token_version` INT NOT NULL DEFAULT 0 COMMENT ''JWT 令牌版本，改密/找回/管理员重置后自增，使旧 token 失效'' AFTER `security_answer`',
  'SELECT ''token_version column already exists'' AS info'
);
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

SELECT COLUMN_NAME, COLUMN_TYPE, IS_NULLABLE, COLUMN_DEFAULT
FROM information_schema.COLUMNS
WHERE TABLE_SCHEMA = DATABASE()
  AND TABLE_NAME = 'user'
  AND COLUMN_NAME = 'token_version';