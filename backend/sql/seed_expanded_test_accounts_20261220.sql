-- 2026-12-20 扩展测试账号种子（可重复执行）
-- 新增：10 位老师（覆盖语文/数学/英语/物理/化学/编程全部 6 个学科，每人独立城市）
--       5 位学生（各自城市，苏州/南京/无锡/常州/上海均与至少一位老师同城）
--       1 位管理员 admin_t01
-- 所有新增账号密码与演示账号一致：123456

SET @pwd := (SELECT password FROM user WHERE username = 'student01');

-- ===== 用户 =====
INSERT INTO user (username, password, role, real_name, phone, status, region) VALUES
('tutor_t01', @pwd, 2, '陈老师', '13900000101', 1, '苏州'),
('tutor_t02', @pwd, 2, '刘老师', '13900000102', 1, '南京'),
('tutor_t03', @pwd, 2, '赵老师', '13900000103', 1, '无锡'),
('tutor_t04', @pwd, 2, '周老师', '13900000104', 1, '常州'),
('tutor_t05', @pwd, 2, '吴老师', '13900000105', 1, '上海'),
('tutor_t06', @pwd, 2, '孙老师', '13900000106', 1, '杭州'),
('tutor_t07', @pwd, 2, '郑老师', '13900000107', 1, '苏州'),
('tutor_t08', @pwd, 2, '冯老师', '13900000108', 1, '南京'),
('tutor_t09', @pwd, 2, '褚老师', '13900000109', 1, '苏州'),
('tutor_t10', @pwd, 2, '卫老师', '13900000110', 1, '无锡'),
('student_t01', @pwd, 1, '林同学', '13800000101', 1, '苏州'),
('student_t02', @pwd, 1, '黄同学', '13800000102', 1, '南京'),
('student_t03', @pwd, 1, '徐同学', '13800000103', 1, '无锡'),
('student_t04', @pwd, 1, '朱同学', '13800000104', 1, '常州'),
('student_t05', @pwd, 1, '高同学', '13800000105', 1, '上海'),
('admin_t01', @pwd, 3, '测试管理员', '13700000101', 1, '苏州')
ON DUPLICATE KEY UPDATE
  password = VALUES(password), role = VALUES(role), real_name = VALUES(real_name),
  phone = VALUES(phone), status = 1, region = VALUES(region), freeze_until = NULL;

-- ===== 老师家教信息 =====
INSERT INTO tutor (user_id, subject_id, grade, price, introduce, rating, status,
                   school, major, grade_level, cert_status, cert_time,
                   credit_score, violation_count, city)
SELECT u.id, x.subject_id, x.grade, x.price, x.introduce, x.rating, 1,
       x.school, x.major, x.grade_level, 2, NOW(), 100, 0, x.city
FROM (
  SELECT 'tutor_t01' AS uname, 2 AS subject_id, '初中' AS grade, 180.00 AS price, '【扩展测试账号】苏州大学数学专业，擅长初中数学同步与几何专项，耐心细致。' AS introduce, 4.80 AS rating, '苏州大学' AS school, '数学' AS major, '大三' AS grade_level, '苏州' AS city
  UNION ALL SELECT 'tutor_t02', 3, '高中', 200.00, '【扩展测试账号】南京大学英语专业，高考英语 138 分，擅长语法与阅读写作提分。', 4.75, '南京大学', '英语', '大四', '南京'
  UNION ALL SELECT 'tutor_t03', 4, '高中', 210.00, '【扩展测试账号】江南大学物理学研究生，擅长高中物理力学与电磁学专题突破。', 4.90, '江南大学', '物理学', '研一', '无锡'
  UNION ALL SELECT 'tutor_t04', 5, '初中', 190.00, '【扩展测试账号】常州大学应用化学专业，擅长初中化学方程式与实验题讲解。', 4.70, '常州大学', '应用化学', '大三', '常州'
  UNION ALL SELECT 'tutor_t05', 1, '小学', 160.00, '【扩展测试账号】上海师范大学汉语言文学专业，擅长小学语文阅读与作文启蒙。', 4.85, '上海师范大学', '汉语言文学', '大二', '上海'
  UNION ALL SELECT 'tutor_t06', 6, '大学/高中', 260.00, '【扩展测试账号】浙江大学软件工程研究生，擅长 Python/Java 编程入门与算法竞赛辅导。', 4.95, '浙江大学', '软件工程', '研二', '杭州'
  UNION ALL SELECT 'tutor_t07', 2, '高中', 220.00, '【扩展测试账号】苏州大学统计学专业，擅长高中数学函数、数列与压轴题思路梳理。', 4.88, '苏州大学', '统计学', '大四', '苏州'
  UNION ALL SELECT 'tutor_t08', 3, '初中', 170.00, '【扩展测试账号】南京师范大学英语专业，擅长初中英语词汇记忆与完形填空技巧。', 4.72, '南京师范大学', '英语', '大三', '南京'
  UNION ALL SELECT 'tutor_t09', 4, '初中', 185.00, '【扩展测试账号】苏州科技大学应用物理专业，擅长初中物理声光热与电路基础。', 4.78, '苏州科技大学', '应用物理', '大二', '苏州'
  UNION ALL SELECT 'tutor_t10', 6, '初中', 230.00, '【扩展测试账号】江南大学计算机科学专业，擅长青少年编程启蒙与信息学入门。', 4.82, '江南大学', '计算机科学', '大四', '无锡'
) AS x
JOIN user u ON u.username = x.uname
ON DUPLICATE KEY UPDATE
  subject_id = VALUES(subject_id), grade = VALUES(grade), price = VALUES(price),
  introduce = VALUES(introduce), status = 1, school = VALUES(school), major = VALUES(major),
  grade_level = VALUES(grade_level), cert_status = 2, cert_time = VALUES(cert_time),
  city = VALUES(city), penalty_offline = 0, restrict_until = NULL,
  penalty_level = 0, penalty_period = NULL;

-- ===== 已通过认证记录（每个新老师一条） =====
INSERT INTO tutor_cert (tutor_id, school, major, grade_level, cert_type, cert_no, cert_url, note,
                        status, reviewer_id, review_note, review_time)
SELECT t.id, t.school, t.major, t.grade_level, 1, NULL, NULL, '扩展测试账号种子',
       1, 1, '种子数据自动通过', NOW()
FROM tutor t
JOIN user u ON u.id = t.user_id
WHERE u.username LIKE 'tutor_t%'
  AND NOT EXISTS (SELECT 1 FROM tutor_cert c WHERE c.tutor_id = t.id);