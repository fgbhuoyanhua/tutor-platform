-- TutorPlatform demo baseline snapshot
-- 由隔离整理库 tutor_platform_demo_build 导出，仅包含虚构演示数据
-- anchor_time: 2026-12-27 09:00:00 (Asia/Shanghai)
-- 恢复后由 scripts/demo_reset.py 统一做日期重基准
SET FOREIGN_KEY_CHECKS=0;

/*!40101 SET @OLD_CHARACTER_SET_CLIENT=@@CHARACTER_SET_CLIENT */;
/*!40101 SET @OLD_CHARACTER_SET_RESULTS=@@CHARACTER_SET_RESULTS */;
/*!40101 SET @OLD_COLLATION_CONNECTION=@@COLLATION_CONNECTION */;
/*!50503 SET NAMES utf8mb4 */;
/*!40103 SET @OLD_TIME_ZONE=@@TIME_ZONE */;
/*!40103 SET TIME_ZONE='+00:00' */;
/*!40014 SET @OLD_UNIQUE_CHECKS=@@UNIQUE_CHECKS, UNIQUE_CHECKS=0 */;
/*!40014 SET @OLD_FOREIGN_KEY_CHECKS=@@FOREIGN_KEY_CHECKS, FOREIGN_KEY_CHECKS=0 */;
/*!40101 SET @OLD_SQL_MODE=@@SQL_MODE, SQL_MODE='NO_AUTO_VALUE_ON_ZERO' */;
/*!40111 SET @OLD_SQL_NOTES=@@SQL_NOTES, SQL_NOTES=0 */;
DROP TABLE IF EXISTS `admin_log`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `admin_log` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '日志ID',
  `admin_id` bigint NOT NULL COMMENT '操作管理员 user.id',
  `admin_name` varchar(50) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '管理员用户名',
  `action` varchar(50) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '操作类型',
  `target_type` varchar(20) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '操作对象类型',
  `target_id` bigint DEFAULT NULL COMMENT '操作对象ID',
  `detail` varchar(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '操作详情',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '操作时间',
  PRIMARY KEY (`id`),
  KEY `idx_admin_id` (`admin_id`),
  KEY `idx_create_time` (`create_time`)
) ENGINE=InnoDB AUTO_INCREMENT=234 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='管理员操作日志表';
/*!40101 SET character_set_client = @saved_cs_client */;

LOCK TABLES `admin_log` WRITE;
/*!40000 ALTER TABLE `admin_log` DISABLE KEYS */;
INSERT INTO `admin_log` VALUES (1,1,'admin','审核家教','tutor',602,'审核通过','2026-11-27 10:00:00'),(2,1,'admin','审核家教','tutor',603,'审核通过','2026-11-27 10:01:00'),(3,1,'admin','审核家教','tutor',604,'审核通过','2026-11-27 10:02:00'),(4,1,'admin','审核资格认证','tutor_cert',19,'审核通过','2026-12-02 11:00:00'),(5,1,'admin','处理投诉','complaint',2,'投诉成立，扣减信用分 10 分并记录违规','2026-12-22 11:00:00'),(6,1,'admin','待介入订单-代取消','appointment',1405,'老师超时未确认，管理员代取消并释放时段','2026-12-21 16:00:00'),(7,1,'admin','授课超时-代确认完成','appointment',14,'管理员代确认完成授课（授课超时兜底）','2026-11-05 09:05:00'),(8,1,'admin','公告管理-新增','announcement',1,'新增系统公告','2026-12-17 09:35:00'),(9,1,'admin','公告管理-新增','announcement',2,'新增系统公告','2026-12-22 10:05:00');
/*!40000 ALTER TABLE `admin_log` ENABLE KEYS */;
UNLOCK TABLES;
DROP TABLE IF EXISTS `announcement`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `announcement` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `title` varchar(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NOT NULL,
  `content` text CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NOT NULL,
  `status` tinyint NOT NULL DEFAULT '0' COMMENT '0草稿 1已发布',
  `pinned` tinyint NOT NULL DEFAULT '0' COMMENT '1置顶',
  `create_by` bigint DEFAULT NULL COMMENT '管理员 user.id',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `update_time` datetime DEFAULT NULL,
  PRIMARY KEY (`id`),
  KEY `idx_announcement_status` (`status`,`pinned`,`create_time`)
) ENGINE=InnoDB AUTO_INCREMENT=38 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='系统公告表';
/*!40101 SET character_set_client = @saved_cs_client */;

LOCK TABLES `announcement` WRITE;
/*!40000 ALTER TABLE `announcement` DISABLE KEYS */;
INSERT INTO `announcement` VALUES (1,'平台使用指南：预约与调课说明','欢迎使用家教预约平台！学生可在「找家教」筛选老师并提交预约，老师确认后订单进入「已预约」；如需调整时间，可在订单中发起调课申请。请在上课前及时确认完成授课。',1,1,1,'2026-12-17 09:30:00','2026-12-17 09:30:00'),(2,'寒假家教预约提醒','寒假临近，建议提前与老师沟通上课时间，合理安排学习计划。如遇老师未及时响应，平台会在超时后提醒并介入处理。',1,0,1,'2026-12-22 10:00:00','2026-12-22 10:00:00'),(3,'诚信履约与信用分说明','平台对爽约、私改价格等违规行为实行信用分管理：投诉成立将扣减信用分并记录违规，请师生双方诚信履约。',1,0,1,'2026-12-26 11:00:00','2026-12-26 11:00:00');
/*!40000 ALTER TABLE `announcement` ENABLE KEYS */;
UNLOCK TABLES;
DROP TABLE IF EXISTS `announcement_read`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `announcement_read` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `announcement_id` bigint NOT NULL,
  `user_id` bigint NOT NULL,
  `read_time` datetime NOT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_announcement_user` (`announcement_id`,`user_id`),
  KEY `idx_read_user` (`user_id`)
) ENGINE=InnoDB AUTO_INCREMENT=23 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='公告已读记录';
/*!40101 SET character_set_client = @saved_cs_client */;

LOCK TABLES `announcement_read` WRITE;
/*!40000 ALTER TABLE `announcement_read` DISABLE KEYS */;
INSERT INTO `announcement_read` VALUES (1,1,4,'2026-12-18 09:30:00'),(2,1,2,'2026-12-18 10:00:00'),(3,2,2,'2026-12-23 11:00:00');
/*!40000 ALTER TABLE `announcement_read` ENABLE KEYS */;
UNLOCK TABLES;
DROP TABLE IF EXISTS `appointment`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `appointment` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '订单ID',
  `order_no` varchar(32) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '订单编号',
  `student_id` bigint NOT NULL COMMENT '学生 user.id',
  `tutor_id` bigint NOT NULL COMMENT '家教老师 user.id',
  `subject_id` bigint NOT NULL COMMENT '授课科目 subject.id',
  `appoint_date` date NOT NULL COMMENT '预约日期',
  `time_slot` varchar(20) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '时间段，如 09:00-11:00',
  `total_price` decimal(10,2) NOT NULL COMMENT '订单金额',
  `status` tinyint NOT NULL COMMENT '0待确认 1已预约 2授课中 3已完成 4已取消 5已拒绝',
  `pay_status` tinyint NOT NULL DEFAULT '0' COMMENT '支付状态：0未支付 1已支付',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '下单时间',
  `active_flag` tinyint GENERATED ALWAYS AS ((case when (`status` in (0,1,2)) then 1 else NULL end)) STORED COMMENT '有效占位标记（生成列）',
  `remind_count` int NOT NULL DEFAULT '0' COMMENT '已提醒次数',
  `last_remind_time` datetime DEFAULT NULL COMMENT '最近一次提醒时间',
  `cancel_reason` varchar(20) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '取消来源：student/timeout/admin',
  `cancel_note` varchar(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '取消说明/理由',
  `start_time` datetime DEFAULT NULL COMMENT '老师实际开始授课时间',
  `finish_time` datetime DEFAULT NULL COMMENT '确认完成/自动完成时间',
  `finish_source` varchar(20) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT 'student' COMMENT '完成来源：student学生确认/timeout系统超时自动确认/admin管理员代确认',
  `finish_remind_count` int NOT NULL DEFAULT '0' COMMENT '授课超时确认提醒阶段计数：0未提醒/1已提醒学生/2已转管理员/3系统自动完成',
  `finish_last_remind_time` datetime DEFAULT NULL COMMENT '最近一次授课超时提醒时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_order_no` (`order_no`),
  UNIQUE KEY `uk_slot_active` (`tutor_id`,`appoint_date`,`time_slot`,`active_flag`),
  KEY `idx_student` (`student_id`),
  KEY `idx_tutor` (`tutor_id`),
  KEY `idx_status_create` (`status`,`create_time`)
) ENGINE=InnoDB AUTO_INCREMENT=1907 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='预约订单表';
/*!40101 SET character_set_client = @saved_cs_client */;

LOCK TABLES `appointment` WRITE;
/*!40000 ALTER TABLE `appointment` DISABLE KEYS */;
INSERT INTO `appointment` (`id`, `order_no`, `student_id`, `tutor_id`, `subject_id`, `appoint_date`, `time_slot`, `total_price`, `status`, `pay_status`, `create_time`, `remind_count`, `last_remind_time`, `cancel_reason`, `cancel_note`, `start_time`, `finish_time`, `finish_source`, `finish_remind_count`, `finish_last_remind_time`) VALUES (1,'20261026190325907145',4,2,2,'2026-10-26','09:00-11:00',120.00,3,0,'2026-10-26 19:03:25',0,NULL,NULL,NULL,NULL,NULL,'student',0,NULL),(2,'20261026190343907713',4,2,2,'2026-10-31','13:00-15:00',120.00,3,0,'2026-10-26 19:03:44',0,NULL,NULL,NULL,NULL,NULL,'student',0,NULL),(9,'20261026190406677291',4,2,2,'2026-10-27','09:00-11:00',120.00,3,0,'2026-10-26 19:04:06',0,NULL,NULL,NULL,NULL,NULL,'student',0,NULL),(12,'20261026201240432984',4,3,6,'2026-10-28','09:00-11:00',150.00,4,0,'2026-10-26 20:12:40',0,NULL,'student',NULL,NULL,NULL,'student',0,NULL),(13,'20261026201326867138',4,2,2,'2026-10-28','09:00-11:00',120.00,3,0,'2026-10-26 20:13:27',0,NULL,NULL,NULL,'2026-10-28 09:00:00','2026-11-11 09:00:00','timeout',3,'2026-11-11 09:00:00'),(14,'20261026201406330848',4,2,2,'2026-10-29','09:00-11:00',120.00,3,0,'2026-10-26 20:14:07',0,NULL,NULL,NULL,'2026-10-29 09:00:00','2026-11-05 09:00:00','admin',2,'2026-11-05 09:00:00'),(20,'20261026201447831840',4,2,2,'2026-10-30','09:00-11:00',120.00,3,0,'2026-10-26 20:14:48',0,NULL,NULL,NULL,NULL,NULL,'student',0,NULL),(26,'20261026232406539071',4,2,2,'2026-12-23','16:00-18:00',120.00,4,0,'2026-10-26 23:24:07',0,NULL,'timeout','历史时段调整，系统自动取消',NULL,NULL,'student',0,NULL),(1403,'20261219204213430330',4,2,2,'2026-12-19','13:00-15:00',120.00,4,0,'2026-12-19 20:42:14',1,'2026-12-19 21:15:58','timeout','历史时段调整，系统自动取消',NULL,NULL,'student',0,NULL),(1404,'20261219214700987688',4,2,2,'2026-12-24','09:00-11:00',500.00,4,0,'2026-12-19 14:47:08',3,'2026-12-19 21:50:59','timeout','历史时段调整，系统自动取消',NULL,NULL,'student',0,NULL),(1405,'20261219214702848266',4,2,2,'2026-12-25','09:00-11:00',500.00,4,0,'2026-12-19 14:47:08',0,NULL,'admin','老师超时未确认，管理员代取消并释放时段',NULL,NULL,'student',0,NULL),(1406,'20261219215328278547',156,2,2,'2026-12-26','09:00-11:00',500.00,4,0,'2026-12-19 21:53:28',3,'2026-12-20 10:10:21','timeout','历史时段调整，系统自动取消',NULL,NULL,'student',0,NULL),(1407,'20261219215330768467',156,2,2,'2026-12-27','09:00-11:00',500.00,4,0,'2026-12-19 21:53:30',0,NULL,'student',NULL,NULL,NULL,'student',0,NULL),(1408,'20261219215332372492',156,2,2,'2026-12-28','09:00-11:00',500.00,4,0,'2026-12-19 21:53:33',3,'2026-12-20 10:10:21','timeout','历史时段调整，系统自动取消',NULL,NULL,'student',0,NULL),(1409,'20261219215334199862',156,2,2,'2026-12-29','09:00-11:00',500.00,4,0,'2026-12-19 21:53:35',3,'2026-12-20 10:10:21','timeout','历史时段调整，系统自动取消',NULL,NULL,'student',0,NULL),(1410,'20261219215521387316',4,2,2,'2026-12-27','09:00-11:00',500.00,5,0,'2026-12-19 21:55:22',0,NULL,NULL,NULL,NULL,NULL,'student',0,NULL),(1411,'20261219220109676861',4,2,2,'2026-12-19','16:00-18:00',500.00,4,0,'2026-12-19 22:01:10',0,NULL,'timeout','历史时段调整，系统自动取消',NULL,NULL,'student',0,NULL),(1462,'20261220102029679659',156,2,2,'2026-12-28','09:00-11:00',500.00,1,0,'2026-12-20 10:20:29',0,NULL,NULL,NULL,NULL,NULL,'student',0,NULL),(1463,'20261220102029873141',156,2,2,'2026-12-29','16:00-18:00',500.00,1,0,'2026-12-20 10:20:29',0,NULL,NULL,NULL,NULL,NULL,'student',0,NULL),(1464,'20261220102029351306',156,2,2,'2026-12-18','19:00-21:00',500.00,3,0,'2026-12-20 10:20:29',0,NULL,NULL,NULL,NULL,NULL,'student',0,NULL),(1465,'20261220102029506560',156,2,2,'2026-12-30','09:00-11:00',500.00,1,0,'2026-12-20 10:20:29',0,NULL,NULL,NULL,NULL,NULL,'student',0,NULL),(1466,'20261220102047160406',4,2,2,'2026-12-31','09:00-11:00',500.00,1,0,'2026-12-20 10:20:47',0,NULL,NULL,NULL,NULL,NULL,'student',0,NULL),(1586,'20261220212853004666',4,2,2,'2027-01-02','13:00-15:00',500.00,1,0,'2026-12-20 21:28:53',0,NULL,NULL,NULL,NULL,NULL,'student',0,NULL),(1659,'20261226164715772355',4,2,2,'2026-12-29','13:00-15:00',500.00,0,0,'2026-12-27 08:52:00',0,NULL,NULL,NULL,NULL,NULL,'student',0,NULL),(1660,'20261226165425602760',4,2,2,'2026-12-30','16:00-18:00',500.00,0,0,'2026-12-27 08:44:00',0,NULL,NULL,NULL,NULL,NULL,'student',0,NULL),(1661,'20261227080000000001',4,2,2,'2026-12-27','16:00-18:00',120.00,2,0,'2026-12-27 08:00:00',0,NULL,NULL,NULL,'2026-12-27 08:05:00',NULL,'student',0,NULL);
/*!40000 ALTER TABLE `appointment` ENABLE KEYS */;
UNLOCK TABLES;
DROP TABLE IF EXISTS `complaint`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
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
) ENGINE=InnoDB AUTO_INCREMENT=48 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='投诉举报';
/*!40101 SET character_set_client = @saved_cs_client */;

LOCK TABLES `complaint` WRITE;
/*!40000 ALTER TABLE `complaint` DISABLE KEYS */;
INSERT INTO `complaint` (`id`, `complainant_id`, `tutor_id`, `order_id`, `type`, `content`, `evidence_url`, `status`, `handler_id`, `handle_note`, `handler_time`, `deduct_score`, `create_time`) VALUES (1,4,2,NULL,1,'预约了周六上午的课程，老师临时未到且未提前说明，希望平台核实处理。',NULL,0,NULL,NULL,NULL,0,'2026-12-26 10:00:00'),(2,156,2,NULL,2,'老师课后提出需要额外收取资料费，与平台标价不一致。',NULL,1,1,'已核实，按平台规则扣减信用分并记录违规。','2026-12-22 11:00:00',10,'2026-12-21 15:00:00'),(3,4,3,NULL,1,'约定时间未能联系上老师，申请核实。',NULL,2,1,'经核实老师已提前告知调课，证据不足，予以驳回。','2026-12-24 11:00:00',0,'2026-12-23 12:00:00');
/*!40000 ALTER TABLE `complaint` ENABLE KEYS */;
UNLOCK TABLES;
DROP TABLE IF EXISTS `evaluation`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `evaluation` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '评价ID',
  `order_id` bigint NOT NULL COMMENT '所属订单 appointment.id',
  `student_id` bigint NOT NULL COMMENT '评价学生 user.id',
  `tutor_id` bigint NOT NULL COMMENT '被评老师 user.id',
  `score` tinyint NOT NULL COMMENT '评分1-5',
  `content` varchar(500) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '评价内容',
  `reply` varchar(500) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '老师回复（对应 EvaluationEntity.reply）',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '评价时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_order_student` (`order_id`,`student_id`)
) ENGINE=InnoDB AUTO_INCREMENT=17 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='评价表';
/*!40101 SET character_set_client = @saved_cs_client */;

LOCK TABLES `evaluation` WRITE;
/*!40000 ALTER TABLE `evaluation` DISABLE KEYS */;
INSERT INTO `evaluation` VALUES (1,1,4,2,4,'老师讲解细致，例题步骤清楚，孩子能跟上节奏。',NULL,'2026-10-26 19:03:36'),(2,9,4,2,4,'课堂氛围很好，老师会耐心解答疑问。',NULL,'2026-10-26 19:04:17'),(3,13,4,2,4,'知识点梳理得很有条理，课后练习也有针对性。','谢谢认可，课后有问题随时沟通。','2026-10-26 20:13:38'),(4,14,4,2,4,'老师反馈及时，作业批改认真。','感谢评价，孩子最近进步很明显！','2026-10-26 20:14:18'),(5,20,4,2,4,'整体体验不错，希望下次继续巩固薄弱环节。','好的，下次课我们重点复习函数部分。','2026-10-26 20:14:59'),(16,1464,156,2,5,NULL,'谢谢支持，继续加油！','2026-12-20 10:21:28');
/*!40000 ALTER TABLE `evaluation` ENABLE KEYS */;
UNLOCK TABLES;
DROP TABLE IF EXISTS `favorite`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `favorite` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '收藏ID',
  `student_id` bigint NOT NULL COMMENT '学生 user.id',
  `tutor_id` bigint NOT NULL COMMENT '家教信息 tutor.id',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '收藏时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_student_tutor` (`student_id`,`tutor_id`)
) ENGINE=InnoDB AUTO_INCREMENT=35 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='收藏表';
/*!40101 SET character_set_client = @saved_cs_client */;

LOCK TABLES `favorite` WRITE;
/*!40000 ALTER TABLE `favorite` DISABLE KEYS */;
INSERT INTO `favorite` VALUES (34,4,604,'2026-12-20 21:28:15');
/*!40000 ALTER TABLE `favorite` ENABLE KEYS */;
UNLOCK TABLES;
DROP TABLE IF EXISTS `message`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `message` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '消息ID',
  `from_id` bigint DEFAULT NULL COMMENT '发送用户 user.id，系统消息为空',
  `to_id` bigint NOT NULL COMMENT '接收用户 user.id',
  `type` tinyint NOT NULL DEFAULT '3' COMMENT '消息类型：1预约 2订单 3系统',
  `content` varchar(500) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '消息内容',
  `is_read` tinyint NOT NULL DEFAULT '0' COMMENT '是否已读：0未读 1已读',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '发送时间',
  `recalled` tinyint NOT NULL DEFAULT '0' COMMENT '0正常 1已撤回',
  `recalled_time` datetime DEFAULT NULL COMMENT '撤回时间',
  `deleted_from` tinyint NOT NULL DEFAULT '0' COMMENT '发送方是否删除',
  `deleted_to` tinyint NOT NULL DEFAULT '0' COMMENT '接收方是否删除',
  PRIMARY KEY (`id`),
  KEY `idx_to_read` (`to_id`,`is_read`)
) ENGINE=InnoDB AUTO_INCREMENT=3473 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='消息表';
/*!40101 SET character_set_client = @saved_cs_client */;

LOCK TABLES `message` WRITE;
/*!40000 ALTER TABLE `message` DISABLE KEYS */;
INSERT INTO `message` VALUES (1,0,4,3,'欢迎使用家教预约平台，请完善个人资料并选择心仪的老师。',1,'2026-10-28 11:00:00',0,NULL,0,0),(2,4,2,2,'学生已确认完成授课，订单号：20261026190325907145，可查看评价',1,'2026-10-28 11:10:00',0,NULL,0,0),(3,4,2,3,'学生给您的授课打了4分，评价：老师讲解细致，例题步骤清楚，孩子能跟上节奏。',1,'2026-10-28 11:15:00',0,NULL,0,0),(4,0,4,3,'管理员已代确认完成授课（订单 20261026201406330848），请查看评价与课时账单。',1,'2026-11-05 09:10:00',0,NULL,0,0),(5,0,2,3,'订单 20261026201406330848 已由管理员代确认完成，课时收入已计入您的账单。',1,'2026-11-05 09:10:00',0,NULL,0,0),(6,0,4,3,'您预约的课程已由系统超时自动确认完成（订单 20261026201326867138），请及时评价并查看课时账单。',1,'2026-11-11 09:05:00',0,NULL,0,0),(7,0,2,3,'订单 20261026201326867138 已超时自动确认完成，课时收入已计入您的账单。',1,'2026-11-11 09:05:00',0,NULL,0,0),(8,0,2,3,'您的资格认证已通过，主页将展示已认证标识与院校信息',1,'2026-11-22 10:05:00',0,NULL,0,0),(9,0,3,3,'您的资格认证已通过，主页将展示已认证标识与院校信息',0,'2026-11-27 10:05:00',0,NULL,0,0),(10,0,156,3,'您提交的投诉已处理：成立，已扣减老师信用分 10 分。',0,'2026-12-22 11:05:00',0,NULL,0,0),(11,0,2,3,'经平台核实，您被投诉「私改价格」成立，已扣减信用分 10 分并记录违规，请规范授课服务。',0,'2026-12-22 11:05:00',0,NULL,0,0),(12,156,2,1,'您有新的预约订单，订单号：20261220102029679659，预约时间：2026-12-28 09:00-11:00',1,'2026-12-25 10:20:00',0,NULL,0,0),(13,2,156,2,'您的预约已接单，订单号：20261220102029679659，请按时赴约',1,'2026-12-25 10:25:00',0,NULL,0,0),(14,156,2,1,'您有新的预约订单，订单号：20261220102029873141，预约时间：2026-12-29 16:00-18:00',1,'2026-12-25 10:26:00',0,NULL,0,0),(15,2,156,2,'您的预约已接单，订单号：20261220102029873141，请按时赴约',1,'2026-12-25 10:28:00',0,NULL,0,0),(16,156,2,1,'您有新的预约订单，订单号：20261220102029506560，预约时间：2026-12-30 09:00-11:00',1,'2026-12-25 10:29:00',0,NULL,0,0),(17,2,156,2,'您的预约已接单，订单号：20261220102029506560，请按时赴约',1,'2026-12-25 10:31:00',0,NULL,0,0),(18,156,2,2,'学生申请调课，订单号：20261220102029873141，原时间：2026-12-28 13:00-15:00，希望改为：2026-12-29 16:00-18:00，请及时处理',1,'2026-12-25 10:35:00',0,NULL,0,0),(19,2,156,2,'您的调课申请已同意，新课程时间：2026-12-29 16:00-18:00',1,'2026-12-25 10:40:00',0,NULL,0,0),(20,4,2,1,'您有新的预约订单，订单号：20261220102047160406，预约时间：2026-12-31 09:00-11:00',1,'2026-12-26 10:20:00',0,NULL,0,0),(21,2,4,2,'您的预约已接单，订单号：20261220102047160406，请按时赴约',1,'2026-12-26 10:25:00',0,NULL,0,0),(22,4,2,1,'您有新的预约订单，订单号：20261220212853004666，预约时间：2027-01-02 13:00-15:00',1,'2026-12-26 10:28:00',0,NULL,0,0),(23,2,4,2,'您的预约已接单，订单号：20261220212853004666，请按时赴约',1,'2026-12-26 10:30:00',0,NULL,0,0),(24,4,2,4,'王老师您好，我想咨询一下初中数学辅导，孩子目前初二。',1,'2026-12-26 12:00:00',0,NULL,0,0),(25,2,4,4,'您好，请问想辅导哪个年级和科目？方便说一下目前的学习情况吗？',1,'2026-12-26 12:02:00',0,NULL,0,0),(26,4,2,4,'主要是函数和几何部分比较薄弱，想系统巩固一下。',1,'2026-12-26 12:05:00',0,NULL,0,0),(27,2,4,4,'可以预约体验一节课，时间您来选。',0,'2026-12-26 12:08:00',0,NULL,0,0),(28,4,2,4,'好的，谢谢老师！',1,'2026-12-26 12:12:00',0,NULL,0,0),(29,2,4,4,'收到，谢谢！',0,'2026-12-26 12:15:00',0,NULL,0,0),(30,4,2,2,'学生申请调课，订单号：20261220212853004666，原时间：2027-01-02 13:00-15:00，希望改为：2027-01-03 09:00-11:00，请及时处理',0,'2026-12-27 07:00:00',0,NULL,0,0),(31,4,2,1,'您有新的预约订单，订单号：20261227080000000001，预约时间：2026-12-27 16:00-18:00',1,'2026-12-27 08:00:00',0,NULL,0,0),(32,2,4,2,'您的预约已接单，订单号：20261227080000000001，请按时赴约',1,'2026-12-27 08:02:00',0,NULL,0,0),(33,2,4,2,'老师已开始授课，订单号：20261227080000000001，请按时参加',0,'2026-12-27 08:05:00',0,NULL,0,0),(34,4,2,1,'您有新的预约订单，订单号：20261226165425602760，预约时间：2026-12-30 16:00-18:00',0,'2026-12-27 08:44:00',0,NULL,0,0),(35,4,2,1,'您有新的预约订单，订单号：20261226164715772355，预约时间：2026-12-29 13:00-15:00',0,'2026-12-27 08:52:00',0,NULL,0,0);
/*!40000 ALTER TABLE `message` ENABLE KEYS */;
UNLOCK TABLES;
DROP TABLE IF EXISTS `reschedule`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `reschedule` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '调课申请ID',
  `order_id` bigint NOT NULL COMMENT '订单 appointment.id',
  `student_id` bigint NOT NULL COMMENT '发起申请的 student user.id',
  `old_date` date DEFAULT NULL COMMENT '原预约日期',
  `old_slot` varchar(20) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '原时间段',
  `new_date` date DEFAULT NULL COMMENT '申请的新日期',
  `new_slot` varchar(20) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '申请的新时间段',
  `status` tinyint NOT NULL DEFAULT '0' COMMENT '0待同意 1已同意 2已拒绝',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '申请时间',
  `handle_time` datetime DEFAULT NULL COMMENT '处理时间',
  `reject_reason` varchar(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '拒绝原因',
  `pending_flag` tinyint GENERATED ALWAYS AS ((case when (`status` = 0) then 1 else NULL end)) STORED,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_reschedule_pending` (`order_id`,`pending_flag`),
  KEY `idx_order` (`order_id`)
) ENGINE=InnoDB AUTO_INCREMENT=178 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='调课申请表';
/*!40101 SET character_set_client = @saved_cs_client */;

LOCK TABLES `reschedule` WRITE;
/*!40000 ALTER TABLE `reschedule` DISABLE KEYS */;
INSERT INTO `reschedule` (`id`, `order_id`, `student_id`, `old_date`, `old_slot`, `new_date`, `new_slot`, `status`, `create_time`, `handle_time`, `reject_reason`) VALUES (19,1463,156,'2026-12-28','13:00-15:00','2026-12-29','16:00-18:00',1,'2026-12-25 10:20:00','2026-12-25 10:31:00',NULL),(20,1586,4,'2027-01-02','13:00-15:00','2027-01-03','09:00-11:00',0,'2026-12-27 07:00:00',NULL,NULL);
/*!40000 ALTER TABLE `reschedule` ENABLE KEYS */;
UNLOCK TABLES;
DROP TABLE IF EXISTS `slot_waitlist`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `slot_waitlist` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `student_id` bigint NOT NULL COMMENT '学生 user.id',
  `tutor_id` bigint NOT NULL COMMENT '老师 user.id（与 appointment.tutor_id 同口径）',
  `appoint_date` date NOT NULL,
  `time_slot` varchar(20) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NOT NULL,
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
) ENGINE=InnoDB AUTO_INCREMENT=331 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='时段候补队列表';
/*!40101 SET character_set_client = @saved_cs_client */;

LOCK TABLES `slot_waitlist` WRITE;
/*!40000 ALTER TABLE `slot_waitlist` DISABLE KEYS */;
INSERT INTO `slot_waitlist` (`id`, `student_id`, `tutor_id`, `appoint_date`, `time_slot`, `status`, `create_time`, `notified_at`, `expire_time`) VALUES (1,4,2,'2026-12-28','09:00-11:00',0,'2026-12-15 09:00:00',NULL,NULL),(2,170,2,'2026-12-28','09:00-11:00',0,'2026-12-17 09:00:00',NULL,NULL),(3,171,2,'2026-12-29','16:00-18:00',1,'2026-12-19 09:00:00','2026-12-27 08:50:00','2026-12-27 09:20:00'),(4,4,2,'2026-12-25','09:00-11:00',4,'2026-12-23 09:00:00','2026-12-24 09:00:00','2026-12-24 09:30:00');
/*!40000 ALTER TABLE `slot_waitlist` ENABLE KEYS */;
UNLOCK TABLES;
DROP TABLE IF EXISTS `study_report`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `study_report` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '报告ID',
  `order_id` bigint NOT NULL COMMENT '订单 appointment.id',
  `teacher_id` bigint NOT NULL COMMENT '填写老师 user.id',
  `student_id` bigint NOT NULL COMMENT '学生 user.id',
  `content` text CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '报告内容',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '提交时间',
  `update_time` datetime DEFAULT NULL COMMENT '更新时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_order` (`order_id`)
) ENGINE=InnoDB AUTO_INCREMENT=13 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='学习报告表';
/*!40101 SET character_set_client = @saved_cs_client */;

LOCK TABLES `study_report` WRITE;
/*!40000 ALTER TABLE `study_report` DISABLE KEYS */;
INSERT INTO `study_report` VALUES (1,1,2,4,'本节复习了有理数运算与整式加减，课堂练习正确率较高，建议每天坚持 10 分钟口算训练。','2026-10-26 19:03:39',NULL),(2,9,2,4,'本节讲解一元一次方程的解法，重点练习去分母与移项，课后完成练习册第 12-15 页。','2026-10-26 19:04:20',NULL),(3,13,2,4,'本节梳理函数的概念与图像，学生理解较好，建议整理错题并完成 3 道图像判断题。','2026-10-26 20:13:42',NULL),(4,14,2,4,'本节讲解一次函数与方程的关系，课堂互动积极，课后请复习例题并完成配套练习。','2026-10-26 20:14:21',NULL),(5,20,2,4,'本节系统复习了函数单调性与导数应用，重点讲解含参函数的分类讨论方法。\n课堂表现：能够主动提问，例题完成度较高，计算准确率约 85%。\n课后建议：1. 整理本节错题并标注错因；2. 完成导数综合练习 5 题；3. 预习下一章三角函数基础概念，下次课前用 5 分钟回顾。','2026-10-26 20:15:02','2026-10-28 11:00:00'),(12,1464,2,156,'本节课学习了 Python 循环与列表推导式，能够独立完成基础练习。\n课后建议：复习 for/while 循环语法，完成 3 道编程小题，下节课进行小测。','2026-12-20 10:20:29','2026-12-20 11:57:00');
/*!40000 ALTER TABLE `study_report` ENABLE KEYS */;
UNLOCK TABLES;
DROP TABLE IF EXISTS `subject`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `subject` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '分类ID',
  `name` varchar(50) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '科目名称',
  `parent_id` bigint DEFAULT '0' COMMENT '父分类ID，0为顶级',
  `sort` int DEFAULT '0' COMMENT '排序号',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_name` (`name`)
) ENGINE=InnoDB AUTO_INCREMENT=23 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='科目分类表';
/*!40101 SET character_set_client = @saved_cs_client */;

LOCK TABLES `subject` WRITE;
/*!40000 ALTER TABLE `subject` DISABLE KEYS */;
INSERT INTO `subject` VALUES (1,'语文',0,1),(2,'数学',0,2),(3,'英语',0,3),(4,'物理',0,4),(5,'化学',0,5),(6,'编程',0,6);
/*!40000 ALTER TABLE `subject` ENABLE KEYS */;
UNLOCK TABLES;
DROP TABLE IF EXISTS `tutor`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `tutor` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '家教信息ID',
  `user_id` bigint NOT NULL COMMENT '所属老师 user.id',
  `subject_id` bigint NOT NULL COMMENT '授课科目 subject.id',
  `grade` varchar(50) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '辅导学段',
  `price` decimal(10,2) NOT NULL COMMENT '每小时资费（元）',
  `introduce` text CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci COMMENT '老师简介',
  `rating` decimal(3,2) NOT NULL DEFAULT '5.00' COMMENT '综合评分',
  `status` tinyint NOT NULL DEFAULT '0' COMMENT '0待审核 1已上架 2已下架 3未通过',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '发布时间',
  `school` varchar(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '就读院校',
  `major` varchar(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '专业',
  `grade_level` varchar(20) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '年级',
  `cert_status` tinyint NOT NULL DEFAULT '0' COMMENT '认证状态 0未提交 1待审 2已认证 3驳回',
  `cert_time` datetime DEFAULT NULL COMMENT '认证通过时间',
  `edu_email` varchar(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '校园邮箱',
  `credit_score` int NOT NULL DEFAULT '100' COMMENT '信用分，100 满分，违规扣分、完成订单加分',
  `violation_count` int NOT NULL DEFAULT '0' COMMENT '违规累计次数',
  `city` varchar(50) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT '' COMMENT '所在城市',
  `restrict_until` datetime DEFAULT NULL COMMENT '违规限制接单截止时间',
  `penalty_period` char(7) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '最近一次处罚所属月份 yyyy-MM',
  `penalty_level` tinyint NOT NULL DEFAULT '0' COMMENT '当月已执行处罚等级：0无 1限制接单 2冻结 3封禁',
  `penalty_offline` tinyint NOT NULL DEFAULT '0' COMMENT '1=因处罚被强制下架，解冻/启用时仅恢复此类',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_tutor_user` (`user_id`),
  KEY `idx_status_subject` (`status`,`subject_id`),
  KEY `idx_user` (`user_id`),
  KEY `idx_cert_status` (`cert_status`)
) ENGINE=InnoDB AUTO_INCREMENT=621 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='家教信息表';
/*!40101 SET character_set_client = @saved_cs_client */;

LOCK TABLES `tutor` WRITE;
/*!40000 ALTER TABLE `tutor` DISABLE KEYS */;
INSERT INTO `tutor` VALUES (1,2,2,'初中',120.00,'苏州大学软件工程专业，数学基础扎实，擅长初中数学同步辅导与思维训练，耐心细致。',4.17,1,'2026-10-26 19:02:58','苏州大学','软件工程','大二',2,'2026-11-22 10:00:00',NULL,90,1,'苏州',NULL,NULL,0,0),(2,3,6,'大学/高中',150.00,'苏州大学计算机科学与技术专业，Python/Java 入门辅导，善于用项目实例讲解编程基础。',4.90,0,'2026-10-26 19:02:58','苏州大学','计算机科学与技术','大三',2,'2026-11-22 10:00:00',NULL,100,0,'苏州',NULL,NULL,0,0),(602,160,2,'初中',180.00,'苏州大学数学专业，擅长初中数学同步与几何专项，耐心细致。',4.80,1,'2026-12-20 16:39:27','苏州大学','数学','大三',2,'2026-11-27 10:00:00',NULL,100,0,'苏州',NULL,NULL,0,0),(603,161,3,'高中',200.00,'南京大学英语专业，高考英语 138 分，擅长语法与阅读写作提分。',4.75,1,'2026-12-20 16:39:27','南京大学','英语','大四',2,'2026-11-27 10:00:00',NULL,100,0,'南京',NULL,NULL,0,0),(604,162,4,'高中',210.00,'江南大学物理学研究生，擅长高中物理力学与电磁学专题突破。',4.90,1,'2026-12-20 16:39:27','江南大学','物理学','研一',2,'2026-11-27 10:00:00',NULL,100,0,'无锡',NULL,NULL,0,0),(605,163,5,'初中',190.00,'常州大学应用化学专业，擅长初中化学方程式与实验题讲解。',4.70,1,'2026-12-20 16:39:27','常州大学','应用化学','大三',2,'2026-11-27 10:00:00',NULL,100,0,'常州',NULL,NULL,0,0),(606,164,1,'小学',160.00,'上海师范大学汉语言文学专业，擅长小学语文阅读与作文启蒙。',4.85,1,'2026-12-20 16:39:27','上海师范大学','汉语言文学','大二',2,'2026-11-27 10:00:00',NULL,100,0,'上海',NULL,NULL,0,0),(607,165,6,'大学/高中',260.00,'浙江大学软件工程研究生，擅长 Python/Java 编程入门与算法竞赛辅导。',4.95,1,'2026-12-20 16:39:27','浙江大学','软件工程','研二',1,'2026-11-27 10:00:00',NULL,100,0,'杭州',NULL,NULL,0,0),(608,166,2,'高中',220.00,'苏州大学统计学专业，擅长高中数学函数、数列与压轴题思路梳理。',4.88,1,'2026-12-20 16:39:27','苏州大学','统计学','大四',2,'2026-11-27 10:00:00',NULL,100,0,'苏州',NULL,NULL,0,0),(609,167,3,'初中',170.00,'南京师范大学英语专业，擅长初中英语词汇记忆与完形填空技巧。',4.72,1,'2026-12-20 16:39:27','南京师范大学','英语','大三',2,'2026-11-27 10:00:00',NULL,100,0,'南京',NULL,NULL,0,0),(610,168,4,'初中',185.00,'苏州科技大学应用物理专业，擅长初中物理声光热与电路基础。',4.78,1,'2026-12-20 16:39:27','苏州科技大学','应用物理','大二',2,'2026-11-27 10:00:00',NULL,100,0,'苏州',NULL,NULL,0,0),(611,169,6,'初中',230.00,'江南大学计算机科学专业，擅长青少年编程启蒙与信息学入门。',4.82,1,'2026-12-20 16:39:27','江南大学','计算机科学','大四',2,'2026-11-27 10:00:00',NULL,100,0,'无锡',NULL,NULL,0,0);
/*!40000 ALTER TABLE `tutor` ENABLE KEYS */;
UNLOCK TABLES;
DROP TABLE IF EXISTS `tutor_availability_rule`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `tutor_availability_rule` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键',
  `tutor_id` bigint NOT NULL COMMENT '老师用户ID（user.id，与 appointment.tutor_id 一致）',
  `weekday` tinyint NOT NULL COMMENT '星期：1=周一 … 7=周日（ISO-8601）',
  `time_slot` varchar(20) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '固定时段：09:00-11:00/13:00-15:00/16:00-18:00/19:00-21:00',
  `enabled` tinyint(1) NOT NULL DEFAULT '1' COMMENT '1可授课 0不可授课',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_tutor_weekday_slot` (`tutor_id`,`weekday`,`time_slot`),
  KEY `idx_tutor_availability_rule_tutor` (`tutor_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='老师周可授课模板（存在任意行=已配置；保存时按老师整表28行替换）';
/*!40101 SET character_set_client = @saved_cs_client */;

DROP TABLE IF EXISTS `tutor_cert`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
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
) ENGINE=InnoDB AUTO_INCREMENT=35 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='老师资格认证记录表';
/*!40101 SET character_set_client = @saved_cs_client */;

LOCK TABLES `tutor_cert` WRITE;
/*!40000 ALTER TABLE `tutor_cert` DISABLE KEYS */;
INSERT INTO `tutor_cert` (`id`, `tutor_id`, `school`, `major`, `grade_level`, `cert_type`, `cert_no`, `cert_url`, `note`, `status`, `reviewer_id`, `review_note`, `review_time`, `create_time`) VALUES (7,2,'苏州大学','软件工程','大二',1,NULL,NULL,'学生证认证材料（示例）',1,1,'审核通过','2026-11-22 10:00:00','2026-11-21 10:00:00'),(8,3,'苏州科技大学','数学','大三',2,'XH20261125001',NULL,'学信网在线验证报告（示例）',2,1,'报告图片不清晰，请重新上传','2026-11-17 10:00:00','2026-11-16 10:00:00'),(10,2,'苏州大学','软件工程','大二',1,NULL,NULL,'学信网在线验证报告（示例）',1,1,'审核通过','2026-11-22 10:00:00','2026-11-21 10:00:00'),(18,3,'苏州大学','计算机科学与技术','大三',1,NULL,NULL,'学生证认证材料（示例）',1,1,'审核通过','2026-11-27 10:00:00','2026-11-26 10:00:00'),(19,160,'苏州大学','数学','大三',1,NULL,NULL,'演示认证材料（示例）',1,1,'审核通过','2026-12-02 10:00:00','2026-12-01 10:00:00'),(20,161,'南京大学','英语','大四',1,NULL,NULL,'演示认证材料（示例）',1,1,'审核通过','2026-12-02 10:00:00','2026-12-01 10:00:00'),(21,162,'江南大学','物理学','研一',1,NULL,NULL,'演示认证材料（示例）',1,1,'审核通过','2026-12-02 10:00:00','2026-12-01 10:00:00'),(22,163,'常州大学','应用化学','大三',1,NULL,NULL,'演示认证材料（示例）',1,1,'审核通过','2026-12-02 10:00:00','2026-12-01 10:00:00'),(23,164,'上海师范大学','汉语言文学','大二',1,NULL,NULL,'演示认证材料（示例）',1,1,'审核通过','2026-12-02 10:00:00','2026-12-01 10:00:00'),(24,165,'浙江大学','软件工程','研二',1,NULL,NULL,'演示认证材料（示例）',1,1,'审核通过','2026-12-02 10:00:00','2026-12-01 10:00:00'),(25,166,'苏州大学','统计学','大四',1,NULL,NULL,'演示认证材料（示例）',1,1,'审核通过','2026-12-02 10:00:00','2026-12-01 10:00:00'),(26,167,'南京师范大学','英语','大三',1,NULL,NULL,'演示认证材料（示例）',1,1,'审核通过','2026-12-02 10:00:00','2026-12-01 10:00:00'),(27,168,'苏州科技大学','应用物理','大二',1,NULL,NULL,'演示认证材料（示例）',1,1,'审核通过','2026-12-02 10:00:00','2026-12-01 10:00:00'),(28,169,'江南大学','计算机科学','大四',1,NULL,NULL,'演示认证材料（示例）',1,1,'审核通过','2026-12-02 10:00:00','2026-12-01 10:00:00'),(34,165,'浙江大学','软件工程','研二',2,'XH202612200165',NULL,'学信网在线验证报告（示例）',0,NULL,NULL,NULL,'2026-12-26 14:00:00');
/*!40000 ALTER TABLE `tutor_cert` ENABLE KEYS */;
UNLOCK TABLES;
DROP TABLE IF EXISTS `tutor_schedule_exception`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `tutor_schedule_exception` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键',
  `tutor_id` bigint NOT NULL COMMENT '老师用户ID（user.id，与 appointment.tutor_id 一致）',
  `exception_date` date NOT NULL COMMENT '例外日期（Asia/Shanghai）',
  `time_slot` varchar(20) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '固定时段',
  `available` tinyint(1) NOT NULL COMMENT '1临时加开 0停课/请假',
  `note` varchar(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '备注（≤100字，可空）',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_tutor_exception_slot` (`tutor_id`,`exception_date`,`time_slot`),
  KEY `idx_tutor_exception_date` (`tutor_id`,`exception_date`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='老师日期例外（优先于周模板；仅设置/展示今天起30天）';
/*!40101 SET character_set_client = @saved_cs_client */;

DROP TABLE IF EXISTS `tutor_violation`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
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
) ENGINE=InnoDB AUTO_INCREMENT=46 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='老师违规记录';
/*!40101 SET character_set_client = @saved_cs_client */;

LOCK TABLES `tutor_violation` WRITE;
/*!40000 ALTER TABLE `tutor_violation` DISABLE KEYS */;
INSERT INTO `tutor_violation` VALUES (1,2,1,'complaint',2,10,'私改价格：老师课后提出额外收取资料费，与平台标价不一致。',1,1,'2026-12-22 11:00:00');
/*!40000 ALTER TABLE `tutor_violation` ENABLE KEYS */;
UNLOCK TABLES;
DROP TABLE IF EXISTS `user`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `user` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '用户ID',
  `username` varchar(50) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '登录用户名',
  `password` varchar(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NOT NULL COMMENT 'BCrypt加密密码',
  `role` tinyint NOT NULL DEFAULT '1' COMMENT '角色：1学生 2老师 3管理员',
  `real_name` varchar(50) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '真实姓名',
  `phone` varchar(20) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '手机号（可空，注册不再要求）',
  `avatar` varchar(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '头像地址',
  `status` tinyint NOT NULL DEFAULT '1' COMMENT '状态：0禁用 1正常',
  `freeze_until` datetime DEFAULT NULL COMMENT '违规冻结截止时间',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '注册时间',
  `region` varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '所在地区/城市',
  `grade_stage` varchar(20) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '学生当前年级',
  `learning_subject` varchar(50) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '学生辅导科目',
  `learning_goal` varchar(200) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '学生学习需求/目标',
  `security_question` varchar(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '密保问题',
  `security_answer` varchar(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '密保答案（BCrypt 哈希，答案不区分英文大小写）',
  `token_version` int NOT NULL DEFAULT '0' COMMENT 'JWT 令牌版本，改密/找回/管理员重置后自增，使旧 token 失效',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_username` (`username`),
  UNIQUE KEY `uk_phone` (`phone`)
) ENGINE=InnoDB AUTO_INCREMENT=192 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='用户表';
/*!40101 SET character_set_client = @saved_cs_client */;

LOCK TABLES `user` WRITE;
/*!40000 ALTER TABLE `user` DISABLE KEYS */;
INSERT INTO `user` VALUES (1,'admin','$2a$10$QG5jypcMSgi1BrWlYHq5IeD96rduAOw/HnYosPX3iJfPzXkrb10UC',3,'平台管理员','13800000001',NULL,1,NULL,'2026-10-26 19:02:57',NULL,NULL,NULL,NULL,'你就读的小学名称','$2a$10$KXri7KCRbBQQaB7uLchlxuoy8L5iOU7XdwKOFGqsTwKkxT.YwbWVS',0),(2,'tutor01','$2a$10$QG5jypcMSgi1BrWlYHq5IeD96rduAOw/HnYosPX3iJfPzXkrb10UC',2,'王老师','13800000002',NULL,1,NULL,'2026-10-26 19:02:57',NULL,NULL,NULL,NULL,'你就读的小学名称','$2a$10$KXri7KCRbBQQaB7uLchlxuoy8L5iOU7XdwKOFGqsTwKkxT.YwbWVS',0),(3,'tutor02','$2a$10$QG5jypcMSgi1BrWlYHq5IeD96rduAOw/HnYosPX3iJfPzXkrb10UC',2,'李老师','13800000003',NULL,1,NULL,'2026-10-26 19:02:58',NULL,NULL,NULL,NULL,NULL,NULL,0),(4,'student01','$2a$10$QG5jypcMSgi1BrWlYHq5IeD96rduAOw/HnYosPX3iJfPzXkrb10UC',1,'张同学','13800000004',NULL,1,NULL,'2026-10-26 19:02:58',NULL,NULL,NULL,NULL,'你就读的小学名称','$2a$10$KXri7KCRbBQQaB7uLchlxuoy8L5iOU7XdwKOFGqsTwKkxT.YwbWVS',0),(156,'student02','$2a$10$YbqlsVY8R7lgzlQNx43jP.qDxu2A0n6MzHy76WKakceR/eaESqFum',1,'周同学','13800000005',NULL,1,NULL,'2026-12-19 21:53:21','苏州',NULL,NULL,NULL,NULL,NULL,0),(160,'tutor_t01','$2a$10$QG5jypcMSgi1BrWlYHq5IeD96rduAOw/HnYosPX3iJfPzXkrb10UC',2,'陈老师','13900000101',NULL,1,NULL,'2026-12-20 16:39:27','苏州',NULL,NULL,NULL,NULL,NULL,0),(161,'tutor_t02','$2a$10$QG5jypcMSgi1BrWlYHq5IeD96rduAOw/HnYosPX3iJfPzXkrb10UC',2,'刘老师','13900000102',NULL,1,NULL,'2026-12-20 16:39:27','南京',NULL,NULL,NULL,NULL,NULL,0),(162,'tutor_t03','$2a$10$QG5jypcMSgi1BrWlYHq5IeD96rduAOw/HnYosPX3iJfPzXkrb10UC',2,'赵老师','13900000103',NULL,1,NULL,'2026-12-20 16:39:27','无锡',NULL,NULL,NULL,NULL,NULL,0),(163,'tutor_t04','$2a$10$QG5jypcMSgi1BrWlYHq5IeD96rduAOw/HnYosPX3iJfPzXkrb10UC',2,'周老师','13900000104',NULL,1,NULL,'2026-12-20 16:39:27','常州',NULL,NULL,NULL,NULL,NULL,0),(164,'tutor_t05','$2a$10$QG5jypcMSgi1BrWlYHq5IeD96rduAOw/HnYosPX3iJfPzXkrb10UC',2,'吴老师','13900000105',NULL,1,NULL,'2026-12-20 16:39:27','上海',NULL,NULL,NULL,NULL,NULL,0),(165,'tutor_t06','$2a$10$QG5jypcMSgi1BrWlYHq5IeD96rduAOw/HnYosPX3iJfPzXkrb10UC',2,'孙老师','13900000106',NULL,1,NULL,'2026-12-20 16:39:27','杭州',NULL,NULL,NULL,NULL,NULL,0),(166,'tutor_t07','$2a$10$QG5jypcMSgi1BrWlYHq5IeD96rduAOw/HnYosPX3iJfPzXkrb10UC',2,'郑老师','13900000107',NULL,1,NULL,'2026-12-20 16:39:27','苏州',NULL,NULL,NULL,NULL,NULL,0),(167,'tutor_t08','$2a$10$QG5jypcMSgi1BrWlYHq5IeD96rduAOw/HnYosPX3iJfPzXkrb10UC',2,'冯老师','13900000108',NULL,1,NULL,'2026-12-20 16:39:27','南京',NULL,NULL,NULL,NULL,NULL,0),(168,'tutor_t09','$2a$10$QG5jypcMSgi1BrWlYHq5IeD96rduAOw/HnYosPX3iJfPzXkrb10UC',2,'褚老师','13900000109',NULL,1,NULL,'2026-12-20 16:39:27','苏州',NULL,NULL,NULL,NULL,NULL,0),(169,'tutor_t10','$2a$10$QG5jypcMSgi1BrWlYHq5IeD96rduAOw/HnYosPX3iJfPzXkrb10UC',2,'卫老师','13900000110',NULL,1,NULL,'2026-12-20 16:39:27','无锡',NULL,NULL,NULL,NULL,NULL,0),(170,'student_t01','$2a$10$QG5jypcMSgi1BrWlYHq5IeD96rduAOw/HnYosPX3iJfPzXkrb10UC',1,'林同学','13800000101',NULL,1,NULL,'2026-12-20 16:39:27','苏州',NULL,NULL,NULL,NULL,NULL,0),(171,'student_t02','$2a$10$QG5jypcMSgi1BrWlYHq5IeD96rduAOw/HnYosPX3iJfPzXkrb10UC',1,'黄同学','13800000102',NULL,1,NULL,'2026-12-20 16:39:27','南京',NULL,NULL,NULL,NULL,NULL,0),(172,'student_t03','$2a$10$QG5jypcMSgi1BrWlYHq5IeD96rduAOw/HnYosPX3iJfPzXkrb10UC',1,'徐同学','13800000103',NULL,1,NULL,'2026-12-20 16:39:27','无锡',NULL,NULL,NULL,NULL,NULL,0),(173,'student_t04','$2a$10$QG5jypcMSgi1BrWlYHq5IeD96rduAOw/HnYosPX3iJfPzXkrb10UC',1,'朱同学','13800000104',NULL,1,NULL,'2026-12-20 16:39:27','常州',NULL,NULL,NULL,NULL,NULL,0),(174,'student_t05','$2a$10$QG5jypcMSgi1BrWlYHq5IeD96rduAOw/HnYosPX3iJfPzXkrb10UC',1,'高同学','13800000105',NULL,1,NULL,'2026-12-20 16:39:27','上海',NULL,NULL,NULL,NULL,NULL,0),(175,'admin_t01','$2a$10$QG5jypcMSgi1BrWlYHq5IeD96rduAOw/HnYosPX3iJfPzXkrb10UC',3,'运营管理员','13700000101',NULL,1,NULL,'2026-12-20 16:39:27','苏州',NULL,NULL,NULL,NULL,NULL,0);
/*!40000 ALTER TABLE `user` ENABLE KEYS */;
UNLOCK TABLES;
/*!40103 SET TIME_ZONE=@OLD_TIME_ZONE */;

/*!40101 SET SQL_MODE=@OLD_SQL_MODE */;
/*!40014 SET FOREIGN_KEY_CHECKS=@OLD_FOREIGN_KEY_CHECKS */;
/*!40014 SET UNIQUE_CHECKS=@OLD_UNIQUE_CHECKS */;
/*!40101 SET CHARACTER_SET_CLIENT=@OLD_CHARACTER_SET_CLIENT */;
/*!40101 SET CHARACTER_SET_RESULTS=@OLD_CHARACTER_SET_RESULTS */;
/*!40101 SET COLLATION_CONNECTION=@OLD_COLLATION_CONNECTION */;
/*!40111 SET SQL_NOTES=@OLD_SQL_NOTES */;


SET FOREIGN_KEY_CHECKS=1;
