package com.tutor.platform.service;

import com.tutor.platform.common.BizException;
import com.tutor.platform.dto.AppointmentCreateDTO;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 2026-12-20 复核提示词第三节要求的「真实并发测试」：
 * 不使用 @Transactional 回滚（多线程各自走独立事务才能真正触发行锁/唯一索引），
 * 测试数据全部使用测试前缀与动态日期，并在 finally / @AfterEach 中精确清理，消息只删测试期间新增的行。
 *
 * <p>三个用例分别对应提示词 三.1 学生维度并发双订、三.2 调课并发重复 pending、三.3 候补并发同时通知。
 */
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.NONE,
        properties = {
                "order.timeout.enabled=false",
                "order.teach-timeout.enabled=false",
                "spring.task.scheduling.enabled=false",
                "app.waitlist.enabled=false",
                "app.realtime.enabled=false"
        })
class ConcurrencyIntegrationTest {

    private static final Long STUDENT_A = 4L;      // student01
    private static final Long STUDENT_B = 156L;    // student02
    private static final Long TUTOR1_ID = 1L;      // 王老师 tutor.id
    private static final Long TUTOR1_USER_ID = 2L; // 王老师 user.id
    private static final Long TUTOR2_ID = 2L;      // 李老师 tutor.id（基线 status=0，用例内临时上架）
    private static final Long SUBJECT1_ID = 2L;
    private static final Long SUBJECT2_ID = 6L;
    private static final String ORDER_PREFIX = "IT-CC-";

    @Autowired
    private OrderService orderService;
    @Autowired
    private WaitlistService waitlistService;
    @Autowired
    private JdbcTemplate jdbcTemplate;

    private Integer tutor2OriginalStatus;
    private int messageBaselineId;

    @AfterEach
    void cleanupAfterEach() {
        restoreTutor2Status();
        cleanupAllTestData();
    }

    // ------------------------------------------------------------------ 三.1 学生并发双订

    @Test
    @DisplayName("学生并发双订：同一学生同时段并发向两位在线老师下单，只有 1 单成功，另一单被学生课表冲突拦截")
    void concurrentCreateSameStudentOnlyOneSucceeds() throws Exception {
        LocalDate date = LocalDate.now().plusDays(20);
        String slot = "16:00-18:00";
        cleanupAllTestData();
        restoreTutor2Status();
        messageBaselineId = currentMaxMessageId();
        // 李老师基线是下架(0)，临时上架为 1，用例结束恢复原值
        tutor2OriginalStatus = jdbcTemplate.queryForObject("SELECT status FROM tutor WHERE id = ?", Integer.class, TUTOR2_ID);
        jdbcTemplate.update("UPDATE tutor SET status = 1 WHERE id = ?", TUTOR2_ID);

        List<Object> results = runConcurrently(
                () -> createOrder(STUDENT_A, TUTOR1_ID, SUBJECT1_ID, date, slot),
                () -> createOrder(STUDENT_A, TUTOR2_ID, SUBJECT2_ID, date, slot));

        long success = results.stream().filter(r -> r instanceof Long).count();
        assertEquals(1, success, "同一学生同一时段只允许 1 单成功，实际结果: " + results);
        Object failed = results.stream().filter(r -> !(r instanceof Long)).findFirst().orElse(null);
        BizException biz = assertInstanceOf(BizException.class, failed, "失败的一单应是业务异常而不是 500");
        assertEquals("你在这个时段已有其他课程，请选择其他时间", biz.getMessage());

        Integer active = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM appointment WHERE student_id = ? AND appoint_date = ? AND time_slot = ? " +
                        "AND status IN (0, 1, 2)", Integer.class, STUDENT_A, date, slot);
        assertEquals(1, active, "数据库中该学生该时段只能有 1 条有效订单");
    }

    // ------------------------------------------------------------------ 三.2 调课并发重复 pending

    @Test
    @DisplayName("调课并发重复申请：同一订单两个并发申请只产生 1 条 pending，另一条返回 409")
    void concurrentRescheduleRequestsOnlyOnePending() throws Exception {
        cleanupAllTestData();
        messageBaselineId = currentMaxMessageId();
        LocalDate oldDate = LocalDate.now().plusDays(21);
        String oldSlot = "09:00-11:00";
        LocalDate newDate = LocalDate.now().plusDays(22);
        String newSlot = "13:00-15:00";
        String orderNo = ORDER_PREFIX + "RS-" + System.nanoTime();
        jdbcTemplate.update(
                "INSERT INTO appointment (order_no, student_id, tutor_id, subject_id, appoint_date, time_slot, " +
                        "total_price, status, pay_status, create_time, remind_count) VALUES (?, ?, ?, ?, ?, ?, 100.00, 1, 0, NOW(), 0)",
                orderNo, STUDENT_A, TUTOR1_USER_ID, SUBJECT1_ID, oldDate, oldSlot);
        Long orderId = jdbcTemplate.queryForObject("SELECT id FROM appointment WHERE order_no = ?", Long.class, orderNo);
        assertNotNull(orderId);
        String newDateStr = newDate.toString();

        List<Object> results = runConcurrently(
                () -> requestReschedule(orderId, STUDENT_A, newDateStr, newSlot),
                () -> requestReschedule(orderId, STUDENT_A, newDateStr, newSlot));

        long success = results.stream().filter(r -> Boolean.TRUE.equals(r)).count();
        assertEquals(1, success, "同一订单并发调课申请只允许 1 条成功，实际结果: " + results);
        BizException biz = results.stream()
                .filter(r -> r instanceof BizException).map(r -> (BizException) r).findFirst().orElse(null);
        assertNotNull(biz, "另一个并发请求应被 409 拦截: " + results);
        assertEquals(409, biz.getCode());
        assertEquals("已有待处理的调课申请，请等待老师回复", biz.getMessage());

        Integer pending = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM reschedule WHERE order_id = ? AND status = 0", Integer.class, orderId);
        assertEquals(1, pending, "数据库中该订单只能有 1 条待处理调课申请");
    }

    // ------------------------------------------------------------------ 三.3 候补并发通知

    @Test
    @DisplayName("候补并发释放：同一时段两个并发释放只通知 1 人；随后被他人抢先下单时，已通知记录失效不再显示去下单")
    void concurrentSlotReleasedNotifiesOnlyOneAndSupersededByOtherOrder() throws Exception {
        cleanupAllTestData();
        messageBaselineId = currentMaxMessageId();
        LocalDate date = LocalDate.now().plusDays(23);
        String slot = "19:00-21:00";
        jdbcTemplate.update(
                "INSERT INTO slot_waitlist (student_id, tutor_id, appoint_date, time_slot, status, create_time) " +
                        "VALUES (?, ?, ?, ?, 0, NOW())", STUDENT_A, TUTOR1_USER_ID, date, slot);
        jdbcTemplate.update(
                "INSERT INTO slot_waitlist (student_id, tutor_id, appoint_date, time_slot, status, create_time) " +
                        "VALUES (?, ?, ?, ?, 0, NOW())", STUDENT_B, TUTOR1_USER_ID, date, slot);

        List<Object> results = runConcurrently(
                () -> { waitlistService.onSlotReleased(TUTOR1_USER_ID, date, slot); return Boolean.TRUE; },
                () -> { waitlistService.onSlotReleased(TUTOR1_USER_ID, date, slot); return Boolean.TRUE; });
        assertEquals(2, results.stream().filter(r -> Boolean.TRUE.equals(r)).count(), "并发释放调用不应抛异常: " + results);

        Integer notified = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM slot_waitlist WHERE tutor_id = ? AND appoint_date = ? AND time_slot = ? AND status = 1",
                Integer.class, TUTOR1_USER_ID, date, slot);
        assertEquals(1, notified, "同一时段只允许 1 条已通知候补（CAS + 唯一索引 uk_waitlist_notified 兜底）");
        Integer waiting = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM slot_waitlist WHERE tutor_id = ? AND appoint_date = ? AND time_slot = ? AND status = 0",
                Integer.class, TUTOR1_USER_ID, date, slot);
        assertEquals(1, waiting, "另一位候补应保持等待中，未被重复通知");

        Long notifiedStudent = jdbcTemplate.queryForObject(
                "SELECT student_id FROM slot_waitlist WHERE tutor_id = ? AND appoint_date = ? AND time_slot = ? AND status = 1",
                Long.class, TUTOR1_USER_ID, date, slot);
        Long otherStudent = STUDENT_A.equals(notifiedStudent) ? STUDENT_B : STUDENT_A;
        // 其他学生抢先下单后，已通知的候补必须失效，不能还显示“去下单”却必然失败
        waitlistService.onOrderCreated(otherStudent, TUTOR1_USER_ID, date, slot);
        Integer notifiedLeft = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM slot_waitlist WHERE tutor_id = ? AND appoint_date = ? AND time_slot = ? AND status = 1",
                Integer.class, TUTOR1_USER_ID, date, slot);
        assertEquals(0, notifiedLeft, "他人下单后该时段不应再保留已通知候补");
        Integer notifiedStudentStatus = jdbcTemplate.queryForObject(
                "SELECT status FROM slot_waitlist WHERE tutor_id = ? AND appoint_date = ? AND time_slot = ? AND student_id = ?",
                Integer.class, TUTOR1_USER_ID, date, slot, notifiedStudent);
        assertTrue(notifiedStudentStatus == 2 || notifiedStudentStatus == 4,
                "已通知记录应转为已转化(2)或已失效(4)，实际=" + notifiedStudentStatus);
    }

    // ------------------------------------------------------------------ helpers

    private Long createOrder(Long studentId, Long tutorId, Long subjectId, LocalDate date, String slot) throws Exception {
        AppointmentCreateDTO dto = new AppointmentCreateDTO();
        dto.setTutorId(tutorId);
        dto.setSubjectId(subjectId);
        dto.setAppointDate(date);
        dto.setTimeSlot(slot);
        return orderService.create(studentId, dto);
    }

    private Object requestReschedule(Long orderId, Long studentId, String newDate, String newSlot) {
        try {
            orderService.rescheduleRequest(orderId, studentId, newDate, newSlot);
            return Boolean.TRUE;
        } catch (Exception e) {
            return e;
        }
    }

    /**
     * 两个线程用 CountDownLatch 对齐起跑；异常作为结果返回而不是直接抛出，便于断言哪一方成功。
     * 第一个 Callable 若抛受检异常直接向外抛（由调用方处理），这里实际两个 Callable 都自行捕获业务异常。
     */
    private List<Object> runConcurrently(Callable<Object> a, Callable<Object> b) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        try {
            List<Future<Object>> futures = new ArrayList<>();
            for (Callable<Object> c : List.of(a, b)) {
                futures.add(pool.submit(() -> {
                    ready.countDown();
                    start.await(10, TimeUnit.SECONDS);
                    try {
                        return c.call();
                    } catch (Exception e) {
                        return e;
                    }
                }));
            }
            assertTrue(ready.await(10, TimeUnit.SECONDS), "并发线程未就绪");
            start.countDown();
            List<Object> results = new ArrayList<>();
            for (Future<Object> f : futures) {
                results.add(f.get(30, TimeUnit.SECONDS));
            }
            return results;
        } finally {
            pool.shutdownNow();
            pool.awaitTermination(10, TimeUnit.SECONDS);
        }
    }

    private int currentMaxMessageId() {
        Integer v = jdbcTemplate.queryForObject("SELECT COALESCE(MAX(id), 0) FROM message", Integer.class);
        return v == null ? 0 : v;
    }

    private void restoreTutor2Status() {
        if (tutor2OriginalStatus != null) {
            jdbcTemplate.update("UPDATE tutor SET status = ? WHERE id = ?", tutor2OriginalStatus, TUTOR2_ID);
            tutor2OriginalStatus = null;
        }
    }

    private void cleanupAllTestData() {
        // 只清理本测试前缀/动态日期造出的数据，不触碰业务样例
        LocalDate d20 = LocalDate.now().plusDays(20);
        LocalDate d21 = LocalDate.now().plusDays(21);
        LocalDate d22 = LocalDate.now().plusDays(22);
        LocalDate d23 = LocalDate.now().plusDays(23);
        jdbcTemplate.update("DELETE FROM reschedule WHERE order_id IN (SELECT id FROM appointment WHERE order_no LIKE ?)",
                ORDER_PREFIX + "%");
        jdbcTemplate.update("DELETE FROM slot_waitlist WHERE tutor_id = ? AND appoint_date IN (?, ?, ?, ?)",
                TUTOR1_USER_ID, d20, d21, d22, d23);
        jdbcTemplate.update("DELETE FROM appointment WHERE order_no LIKE ?", ORDER_PREFIX + "%");
        jdbcTemplate.update("DELETE FROM appointment WHERE student_id IN (?, ?) AND appoint_date IN (?, ?, ?, ?) " +
                        "AND time_slot IN ('16:00-18:00', '09:00-11:00', '13:00-15:00', '19:00-21:00')",
                STUDENT_A, STUDENT_B, d20, d21, d22, d23);
        if (messageBaselineId > 0) {
            jdbcTemplate.update("DELETE FROM message WHERE id > ?", messageBaselineId);
            messageBaselineId = 0;
        }
    }
}