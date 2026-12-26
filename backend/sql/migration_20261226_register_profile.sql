-- 2026-12-26 注册页按主流家教软件细化（去手机号/验证码）
-- 1) user.phone 改为可空：手机号不再作为注册必填项
ALTER TABLE `user` MODIFY COLUMN `phone` varchar(20) DEFAULT NULL COMMENT '手机号（可空，注册不再要求）';

-- 2) 学生注册资料
ALTER TABLE `user`
    ADD COLUMN `grade_stage` varchar(20) DEFAULT NULL COMMENT '学生当前年级' AFTER `region`,
    ADD COLUMN `learning_subject` varchar(50) DEFAULT NULL COMMENT '学生辅导科目' AFTER `grade_stage`,
    ADD COLUMN `learning_goal` varchar(200) DEFAULT NULL COMMENT '学生学习需求/目标' AFTER `learning_subject`;