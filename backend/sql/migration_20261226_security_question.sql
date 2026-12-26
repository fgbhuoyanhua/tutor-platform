-- ============================================================
-- 2026-12-26 新增密保问题与答案字段
-- 说明：密保答案使用 BCrypt 哈希存储，长度 100 足够容纳 60 位哈希
-- 执行方式：mysql --host=127.0.0.1 --port=3306 --user=root --password=root < migration_20261226_security_question.sql
-- ============================================================
USE tutor_platform;

ALTER TABLE `user`
  ADD COLUMN `security_question` varchar(100) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '密保问题' AFTER `region`,
  ADD COLUMN `security_answer` varchar(100) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '密保答案（BCrypt 哈希，答案不区分英文大小写）' AFTER `security_question`;