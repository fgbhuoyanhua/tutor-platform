-- ============================================================
-- 大学生家教服务预约平台 - 建库建表脚本（MySQL 8.0，2026-12-20 同步实际库结构）
-- 执行方式：mysql -uroot -p < sql/init.sql
-- 注意：表结构由当前运行库 mysqldump --no-data 对照生成，含生成列与唯一约束
-- ============================================================
CREATE DATABASE IF NOT EXISTS tutor_platform DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
USE tutor_platform;

DROP TABLE IF EXISTS `admin_log`;
CREATE TABLE `admin_log` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '日志ID',
  `admin_id` bigint NOT NULL COMMENT '操作管理员 user.id',
  `admin_name` varchar(50) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '管理员用户名',
  `action` varchar(50) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '操作类型',
  `target_type` varchar(20) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '操作对象类型',
  `target_id` bigint DEFAULT NULL COMMENT '操作对象ID',
  `detail` varchar(255) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '操作详情',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '操作时间',
  PRIMARY KEY (`id`),
  KEY `idx_admin_id` (`admin_id`),
  KEY `idx_create_time` (`create_time`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='管理员操作日志表';

DROP TABLE IF EXISTS `announcement`;
CREATE TABLE `announcement` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `title` varchar(100) COLLATE utf8mb4_unicode_ci NOT NULL,
  `content` text COLLATE utf8mb4_unicode_ci NOT NULL,
  `status` tinyint NOT NULL DEFAULT '0' COMMENT '0草稿 1已发布',
  `pinned` tinyint NOT NULL DEFAULT '0' COMMENT '1置顶',
  `create_by` bigint DEFAULT NULL COMMENT '管理员 user.id',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `update_time` datetime DEFAULT NULL,
  PRIMARY KEY (`id`),
  KEY `idx_announcement_status` (`status`,`pinned`,`create_time`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='系统公告表';

DROP TABLE IF EXISTS `announcement_read`;
CREATE TABLE `announcement_read` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `announcement_id` bigint NOT NULL,
  `user_id` bigint NOT NULL,
  `read_time` datetime NOT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_announcement_user` (`announcement_id`,`user_id`),
  KEY `idx_read_user` (`user_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='公告已读记录';

DROP TABLE IF EXISTS `appointment`;
CREATE TABLE `appointment` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '订单ID',
  `order_no` varchar(32) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '订单编号',
  `student_id` bigint NOT NULL COMMENT '学生 user.id',
  `tutor_id` bigint NOT NULL COMMENT '家教老师 user.id',
  `subject_id` bigint NOT NULL COMMENT '授课科目 subject.id',
  `appoint_date` date NOT NULL COMMENT '预约日期',
  `time_slot` varchar(20) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '时间段，如 09:00-11:00',
  `total_price` decimal(10,2) NOT NULL COMMENT '订单金额',
  `status` tinyint NOT NULL COMMENT '0待确认 1已预约 2授课中 3已完成 4已取消 5已拒绝',
  `pay_status` tinyint NOT NULL DEFAULT '0' COMMENT '支付状态：0未支付 1已支付',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '下单时间',
  `active_flag` tinyint GENERATED ALWAYS AS ((case when (`status` in (0,1,2)) then 1 else NULL end)) STORED COMMENT '有效占位标记（生成列）',
  `remind_count` int NOT NULL DEFAULT '0' COMMENT '已提醒次数',
  `last_remind_time` datetime DEFAULT NULL COMMENT '最近一次提醒时间',
  `cancel_reason` varchar(20) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '取消来源：student/timeout/admin',
  `cancel_note` varchar(255) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '取消说明/理由',
  `start_time` datetime DEFAULT NULL COMMENT '老师实际开始授课时间',
  `finish_time` datetime DEFAULT NULL COMMENT '确认完成/自动完成时间',
  `finish_source` varchar(20) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT 'student' COMMENT '完成来源：student学生确认/timeout系统超时自动确认/admin管理员代确认',
  `finish_remind_count` int NOT NULL DEFAULT '0' COMMENT '授课超时确认提醒阶段计数：0未提醒/1已提醒学生/2已转管理员/3系统自动完成',
  `finish_last_remind_time` datetime DEFAULT NULL COMMENT '最近一次授课超时提醒时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_order_no` (`order_no`),
  UNIQUE KEY `uk_slot_active` (`tutor_id`,`appoint_date`,`time_slot`,`active_flag`),
  KEY `idx_student` (`student_id`),
  KEY `idx_tutor` (`tutor_id`),
  KEY `idx_status_create` (`status`,`create_time`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='预约订单表';

DROP TABLE IF EXISTS `complaint`;
CREATE TABLE `complaint` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `complainant_id` bigint NOT NULL COMMENT '投诉人 user.id',
  `tutor_id` bigint NOT NULL COMMENT '被投诉老师 user.id',
  `order_id` bigint DEFAULT NULL COMMENT '关联订单 appointment.id',
  `type` tinyint NOT NULL COMMENT '1爽约 2私改价格 3骚扰辱骂 4虚假信息 5其他',
  `content` varchar(500) NOT NULL COMMENT '投诉描述',
  `evidence_url` varchar(255) DEFAULT NULL COMMENT '证据材料路径（复用证明材料接口）',
  `status` tinyint NOT NULL DEFAULT '0' COMMENT '0待处理 1成立 2驳回',
  `handler_id` bigint DEFAULT NULL COMMENT '处理管理员',
  `handle_note` varchar(255) DEFAULT NULL COMMENT '处理说明',
  `handler_time` datetime DEFAULT NULL,
  `deduct_score` int NOT NULL DEFAULT '0' COMMENT '成立时扣减信用分',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `pending_flag` tinyint GENERATED ALWAYS AS ((case when (`status` = 0) then 1 else NULL end)) STORED,
  `order_key` bigint GENERATED ALWAYS AS (ifnull(`order_id`,0)) STORED COMMENT '投诉去重键：order_id 为空按 0',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_complaint_pending_v2` (`complainant_id`,`tutor_id`,`order_key`,`pending_flag`),
  KEY `idx_status` (`status`),
  KEY `idx_tutor` (`tutor_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='投诉举报';

DROP TABLE IF EXISTS `evaluation`;
CREATE TABLE `evaluation` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '评价ID',
  `order_id` bigint NOT NULL COMMENT '所属订单 appointment.id',
  `student_id` bigint NOT NULL COMMENT '评价学生 user.id',
  `tutor_id` bigint NOT NULL COMMENT '被评老师 user.id',
  `score` tinyint NOT NULL COMMENT '评分1-5',
  `content` varchar(500) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '评价内容',
  `reply` varchar(500) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '老师回复（对应 EvaluationEntity.reply）',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '评价时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_order_student` (`order_id`,`student_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='评价表';

DROP TABLE IF EXISTS `favorite`;
CREATE TABLE `favorite` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '收藏ID',
  `student_id` bigint NOT NULL COMMENT '学生 user.id',
  `tutor_id` bigint NOT NULL COMMENT '家教信息 tutor.id',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '收藏时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_student_tutor` (`student_id`,`tutor_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='收藏表';

DROP TABLE IF EXISTS `message`;
CREATE TABLE `message` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '消息ID',
  `from_id` bigint DEFAULT NULL COMMENT '发送用户 user.id，系统消息为空',
  `to_id` bigint NOT NULL COMMENT '接收用户 user.id',
  `type` tinyint NOT NULL DEFAULT '3' COMMENT '消息类型：1预约 2订单 3系统',
  `content` varchar(500) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '消息内容',
  `is_read` tinyint NOT NULL DEFAULT '0' COMMENT '是否已读：0未读 1已读',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '发送时间',
  `recalled` tinyint NOT NULL DEFAULT '0' COMMENT '0正常 1已撤回',
  `recalled_time` datetime DEFAULT NULL COMMENT '撤回时间',
  `deleted_from` tinyint NOT NULL DEFAULT '0' COMMENT '发送方是否删除',
  `deleted_to` tinyint NOT NULL DEFAULT '0' COMMENT '接收方是否删除',
  PRIMARY KEY (`id`),
  KEY `idx_to_read` (`to_id`,`is_read`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='消息表';

DROP TABLE IF EXISTS `reschedule`;
CREATE TABLE `reschedule` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '调课申请ID',
  `order_id` bigint NOT NULL COMMENT '订单 appointment.id',
  `student_id` bigint NOT NULL COMMENT '发起申请的 student user.id',
  `old_date` date DEFAULT NULL COMMENT '原预约日期',
  `old_slot` varchar(20) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '原时间段',
  `new_date` date DEFAULT NULL COMMENT '申请的新日期',
  `new_slot` varchar(20) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '申请的新时间段',
  `status` tinyint NOT NULL DEFAULT '0' COMMENT '0待同意 1已同意 2已拒绝',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '申请时间',
  `handle_time` datetime DEFAULT NULL COMMENT '处理时间',
  `reject_reason` varchar(255) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '拒绝原因',
  `pending_flag` tinyint GENERATED ALWAYS AS ((case when (`status` = 0) then 1 else NULL end)) STORED,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_reschedule_pending` (`order_id`,`pending_flag`),
  KEY `idx_order` (`order_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='调课申请表';

DROP TABLE IF EXISTS `slot_waitlist`;
CREATE TABLE `slot_waitlist` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `student_id` bigint NOT NULL COMMENT '学生 user.id',
  `tutor_id` bigint NOT NULL COMMENT '老师 user.id（与 appointment.tutor_id 同口径）',
  `appoint_date` date NOT NULL,
  `time_slot` varchar(20) COLLATE utf8mb4_unicode_ci NOT NULL,
  `status` tinyint NOT NULL DEFAULT '0' COMMENT '0等待中 1已通知 2已转化 3已取消 4已过期',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `notified_at` datetime DEFAULT NULL,
  `expire_time` datetime DEFAULT NULL COMMENT '已通知后的截止时间',
  `active_flag` tinyint GENERATED ALWAYS AS ((case when (`status` in (0,1)) then 1 else NULL end)) STORED,
  `notified_flag` tinyint GENERATED ALWAYS AS ((case when (`status` = 1) then 1 else NULL end)) STORED,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_wait_student_slot` (`student_id`,`tutor_id`,`appoint_date`,`time_slot`,`active_flag`),
  UNIQUE KEY `uk_waitlist_notified` (`tutor_id`,`appoint_date`,`time_slot`,`notified_flag`),
  KEY `idx_wait_slot` (`tutor_id`,`appoint_date`,`time_slot`,`status`,`create_time`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='时段候补队列表';

DROP TABLE IF EXISTS `study_report`;
CREATE TABLE `study_report` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '报告ID',
  `order_id` bigint NOT NULL COMMENT '订单 appointment.id',
  `teacher_id` bigint NOT NULL COMMENT '填写老师 user.id',
  `student_id` bigint NOT NULL COMMENT '学生 user.id',
  `content` text COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '报告内容',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '提交时间',
  `update_time` datetime DEFAULT NULL COMMENT '更新时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_order` (`order_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='学习报告表';

DROP TABLE IF EXISTS `subject`;
CREATE TABLE `subject` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '分类ID',
  `name` varchar(50) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '科目名称',
  `parent_id` bigint DEFAULT '0' COMMENT '父分类ID，0为顶级',
  `sort` int DEFAULT '0' COMMENT '排序号',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_name` (`name`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='科目分类表';

DROP TABLE IF EXISTS `tutor`;
CREATE TABLE `tutor` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '家教信息ID',
  `user_id` bigint NOT NULL COMMENT '所属老师 user.id',
  `subject_id` bigint NOT NULL COMMENT '授课科目 subject.id',
  `grade` varchar(50) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '辅导学段',
  `price` decimal(10,2) NOT NULL COMMENT '每小时资费（元）',
  `introduce` text COLLATE utf8mb4_unicode_ci COMMENT '老师简介',
  `rating` decimal(3,2) NOT NULL DEFAULT '5.00' COMMENT '综合评分',
  `status` tinyint NOT NULL DEFAULT '0' COMMENT '0待审核 1已上架 2已下架 3未通过',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '发布时间',
  `school` varchar(100) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '就读院校',
  `major` varchar(100) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '专业',
  `grade_level` varchar(20) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '年级',
  `cert_status` tinyint NOT NULL DEFAULT '0' COMMENT '认证状态 0未提交 1待审 2已认证 3驳回',
  `cert_time` datetime DEFAULT NULL COMMENT '认证通过时间',
  `edu_email` varchar(100) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '校园邮箱',
  `credit_score` int NOT NULL DEFAULT '100' COMMENT '信用分，100 满分，违规扣分、完成订单加分',
  `violation_count` int NOT NULL DEFAULT '0' COMMENT '违规累计次数',
  `city` varchar(50) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT '' COMMENT '所在城市',
  `restrict_until` datetime DEFAULT NULL COMMENT '违规限制接单截止时间',
  `penalty_period` char(7) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '最近一次处罚所属月份 yyyy-MM',
  `penalty_level` tinyint NOT NULL DEFAULT '0' COMMENT '当月已执行处罚等级：0无 1限制接单 2冻结 3封禁',
  `penalty_offline` tinyint NOT NULL DEFAULT '0' COMMENT '1=因处罚被强制下架，解冻/启用时仅恢复此类',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_tutor_user` (`user_id`),
  KEY `idx_status_subject` (`status`,`subject_id`),
  KEY `idx_user` (`user_id`),
  KEY `idx_cert_status` (`cert_status`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='家教信息表';

DROP TABLE IF EXISTS `tutor_cert`;
CREATE TABLE `tutor_cert` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '认证记录ID',
  `tutor_id` bigint NOT NULL COMMENT '老师 user.id',
  `school` varchar(100) NOT NULL COMMENT '就读院校',
  `major` varchar(100) NOT NULL COMMENT '专业',
  `grade_level` varchar(20) NOT NULL COMMENT '年级',
  `cert_type` tinyint NOT NULL COMMENT '证明类型 1学生证 2学信网报告 3校园卡 4校园邮箱 5其他',
  `cert_no` varchar(64) DEFAULT NULL COMMENT '证明编号',
  `cert_url` varchar(255) DEFAULT NULL COMMENT '证明文件路径',
  `note` varchar(500) DEFAULT NULL COMMENT '补充说明',
  `status` tinyint NOT NULL DEFAULT '0' COMMENT '0待审 1通过 2驳回',
  `reviewer_id` bigint DEFAULT NULL COMMENT '审核管理员',
  `review_note` varchar(255) DEFAULT NULL COMMENT '驳回理由',
  `review_time` datetime DEFAULT NULL COMMENT '审核时间',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '提交时间',
  `pending_flag` tinyint GENERATED ALWAYS AS ((case when (`status` = 0) then 1 else NULL end)) STORED COMMENT '待审占位标记',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_cert_pending` (`tutor_id`,`pending_flag`),
  KEY `idx_tutor` (`tutor_id`),
  KEY `idx_status` (`status`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='老师资格认证记录表';

DROP TABLE IF EXISTS `tutor_violation`;
CREATE TABLE `tutor_violation` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `tutor_id` bigint NOT NULL COMMENT '老师 user.id',
  `type` tinyint NOT NULL COMMENT '1投诉成立 2超时未确认 3频繁拒绝',
  `ref_type` varchar(20) DEFAULT NULL COMMENT '关联单据类型，如 complaint/appointment',
  `ref_id` bigint DEFAULT NULL COMMENT '关联单据 id',
  `deduct` int NOT NULL DEFAULT '10' COMMENT '扣减信用分',
  `reason` varchar(255) DEFAULT NULL,
  `operator_id` bigint DEFAULT NULL COMMENT '操作管理员 user.id（系统执行为 NULL）',
  `status` tinyint NOT NULL DEFAULT '1' COMMENT '1有效 0已撤销',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  KEY `idx_tutor_time` (`tutor_id`,`create_time`),
  KEY `idx_ref` (`ref_type`,`ref_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='老师违规记录';

DROP TABLE IF EXISTS `user`;
CREATE TABLE `user` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '用户ID',
  `username` varchar(50) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '登录用户名',
  `password` varchar(100) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT 'BCrypt加密密码',
  `role` tinyint NOT NULL DEFAULT '1' COMMENT '角色：1学生 2老师 3管理员',
  `real_name` varchar(50) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '真实姓名',
  `phone` varchar(20) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '手机号（可空，注册不再要求）',
  `avatar` varchar(255) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '头像地址',
  `status` tinyint NOT NULL DEFAULT '1' COMMENT '状态：0禁用 1正常',
  `freeze_until` datetime DEFAULT NULL COMMENT '违规冻结截止时间',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '注册时间',
  `region` varchar(64) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '所在地区/城市',
  `grade_stage` varchar(20) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '学生当前年级',
  `learning_subject` varchar(50) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '学生辅导科目',
  `learning_goal` varchar(200) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '学生学习需求/目标',
  `security_question` varchar(100) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '密保问题',
  `security_answer` varchar(100) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '密保答案（BCrypt 哈希，答案不区分英文大小写）',
  `token_version` int NOT NULL DEFAULT '0' COMMENT 'JWT 令牌版本，改密/找回/管理员重置后自增，使旧 token 失效',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_username` (`username`),
  UNIQUE KEY `uk_phone` (`phone`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='用户表';

CREATE TABLE `tutor_availability_rule` (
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

CREATE TABLE `tutor_schedule_exception` (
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

-- 种子数据：科目分类（演示账号由后端 DataInitializer 首次启动自动创建，密码 123456）
INSERT INTO `subject` (`name`, `parent_id`, `sort`) VALUES
('语文', 0, 1), ('数学', 0, 2), ('英语', 0, 3), ('物理', 0, 4), ('化学', 0, 5), ('编程', 0, 6);
