package com.tutor.platform.mapper;

import com.tutor.platform.entity.AppointmentEntity;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 真实 MySQL 集成测试（@Transactional 自动回滚，绝不污染演示库）：
 * 验证 appointment 新 5 列与 updateStatusIf 原子写入、finish_remind_count 与 remind_count 隔离、
 * T3 / 管理员代确认 CAS 仅 status=2 生效且只能成功一次、候选查询按 COALESCE(start_time, create_time) 过滤与排序。
 */
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.NONE,
        properties = {
                "order.timeout.enabled=false",
                "order.teach-timeout.enabled=false",
                "spring.task.scheduling.enabled=false",
                "app.realtime.enabled=false"
        })
@Transactional
class TeachingTimeoutMapperIntegrationTest {

    private static final Long STUDENT_ID = 4L;
    private static final Long TUTOR_ID = 2L;
    private static final Long SUBJECT_ID = 1L;
    private static final String PREFIX = "IT-TTIME-";

    @Autowired
    private AppointmentMapper appointmentMapper;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private final AtomicInteger seq = new AtomicInteger(1);

    @BeforeEach
    void setUp() {
        cleanup();
    }

    @AfterEach
    void tearDown() {
        cleanup();
    }

    private void cleanup() {
        jdbcTemplate.update("DELETE FROM appointment WHERE order_no LIKE ?", PREFIX + "%");
    }

    /** 远期独立日期，避开 uk_slot_active 与真实/其他测试订单 */
    private long insertOrder(String suffix, int status, LocalDateTime createTime,
                             LocalDateTime startTime, int remindCount, int finishRemindCount) {
        int n = seq.getAndIncrement();
        LocalDate date = LocalDate.of(2036, 3, 1).plusDays(n);
        String orderNo = PREFIX + suffix + "-" + n;
        jdbcTemplate.update("INSERT INTO appointment " +
                        "(order_no, student_id, tutor_id, subject_id, appoint_date, time_slot, total_price, " +
                        "status, pay_status, create_time, start_time, remind_count, finish_remind_count) " +
                        "VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?)",
                orderNo, STUDENT_ID, TUTOR_ID, SUBJECT_ID, date, "08:00-10:00",
                new BigDecimal("100.00"), status, 1, createTime, startTime, remindCount, finishRemindCount);
        Long id = jdbcTemplate.queryForObject(
                "SELECT id FROM appointment WHERE order_no = ?", Long.class, orderNo);
        assertNotNull(id);
        return id;
    }

    private Integer activeFlag(long id) {
        return jdbcTemplate.queryForObject("SELECT active_flag FROM appointment WHERE id = ?",
                Integer.class, id);
    }

    @Test
    @DisplayName("updateStatusIf 同 SQL 原子写入：1→2 写 start_time，2→3 写 finish_time/source=student 且不动两套计数")
    void updateStatusIfWritesStartAndFinishAtomically() {
        LocalDateTime createTime = LocalDateTime.now().minusDays(1).truncatedTo(ChronoUnit.SECONDS);
        long id = insertOrder("FLOW", 1, createTime, null, 3, 0);

        // 非订单双方（999999L）调 updateStatusIf 不能流转
        assertEquals(0, appointmentMapper.updateStatusIf(id, 1, 2, 999999L));
        AppointmentEntity before = appointmentMapper.selectById(id);
        assertEquals(1, before.getStatus());
        assertNull(before.getStartTime());

        // 老师（tutor_id=2）1→2 开始授课：status=2、start_time 非空、finish_source 保持默认 student
        assertEquals(1, appointmentMapper.updateStatusIf(id, 1, 2, TUTOR_ID));
        AppointmentEntity started = appointmentMapper.selectById(id);
        assertEquals(2, started.getStatus());
        assertNotNull(started.getStartTime(), "CAS 1→2 成功后 start_time 必须写入");
        assertEquals(Integer.valueOf(1), activeFlag(id));
        assertEquals(Integer.valueOf(3), started.getRemindCount());
        assertEquals(Integer.valueOf(0), started.getFinishRemindCount());

        // 再次 1→2 CAS 返回 0 且 start_time 不被覆盖
        LocalDateTime firstStart = started.getStartTime();
        assertEquals(0, appointmentMapper.updateStatusIf(id, 1, 2, TUTOR_ID));
        assertEquals(firstStart, appointmentMapper.selectById(id).getStartTime());

        // 模拟此前授课提醒已到 T2（finish_remind_count=2），随后学生正常确认完成
        jdbcTemplate.update("UPDATE appointment SET finish_remind_count = 2 WHERE id = ?", id);
        assertEquals(1, appointmentMapper.updateStatusIf(id, 2, 3, STUDENT_ID));
        AppointmentEntity finished = appointmentMapper.selectById(id);
        assertEquals(3, finished.getStatus());
        assertNotNull(finished.getFinishTime(), "学生完成必须写 finish_time");
        assertEquals("student", finished.getFinishSource());
        assertEquals(Integer.valueOf(2), finished.getFinishRemindCount(), "finish_remind_count 不动");
        assertEquals(Integer.valueOf(3), finished.getRemindCount(), "remind_count 不动");
        assertNull(activeFlag(finished.getId()), "status=3 后 active_flag 应为 NULL 释放占位");

        // 已完成订单重复 finish CAS 返回 0
        assertEquals(0, appointmentMapper.updateStatusIf(id, 2, 3, STUDENT_ID));
    }

    @Test
    @DisplayName("非 start/finish 流转不写开始/完成时间（confirm 0→1、cancel 0→4 不影响新列）")
    void nonStartFinishTransitionsDoNotWriteNewTimes() {
        long id = insertOrder("NOFILL", 0, LocalDateTime.now(), null, 0, 0);
        assertEquals(1, appointmentMapper.updateStatusIf(id, 0, 1, TUTOR_ID));
        AppointmentEntity afterConfirm = appointmentMapper.selectById(id);
        assertEquals(1, afterConfirm.getStatus());
        assertNull(afterConfirm.getStartTime());
        assertNull(afterConfirm.getFinishTime());
        assertEquals("student", afterConfirm.getFinishSource()); // 仅默认列值，不写 finish_time

        long id2 = insertOrder("CANCEL", 0, LocalDateTime.now(), null, 0, 0);
        assertEquals(1, appointmentMapper.updateStatusIf(id2, 0, 4, STUDENT_ID));
        assertNull(appointmentMapper.selectById(id2).getFinishTime());
    }

    @Test
    @DisplayName("markFinishRemindIfLower 与 remind_count 完全隔离，只升不降且写 finish_last_remind_time")
    void finishRemindCountIndependentFromPendingRemindCount() {
        LocalDateTime base = LocalDateTime.now().minusDays(5).withNano(0);
        long id = insertOrder("REMIND", 2, base, base, 2, 0);

        // 首次置 1 成功
        LocalDateTime t1At = LocalDateTime.now().minusMinutes(2).withNano(0);
        assertEquals(1, appointmentMapper.markFinishRemindIfLower(id, 1, t1At));
        AppointmentEntity r1 = appointmentMapper.selectById(id);
        assertEquals(Integer.valueOf(1), r1.getFinishRemindCount());
        assertEquals(t1At, r1.getFinishLastRemindTime());
        assertEquals(Integer.valueOf(2), r1.getRemindCount(), "remind_count 不得被授课超时提醒修改");

        // 同阶段重复置 1 返回 0，时间不变
        assertEquals(0, appointmentMapper.markFinishRemindIfLower(id, 1, t1At.plusMinutes(5)));
        assertEquals(t1At, appointmentMapper.selectById(id).getFinishLastRemindTime());

        // 升阶段置 2 成功；再降回 1 返回 0
        LocalDateTime t2At = LocalDateTime.now().withNano(0);
        assertEquals(1, appointmentMapper.markFinishRemindIfLower(id, 2, t2At));
        assertEquals(0, appointmentMapper.markFinishRemindIfLower(id, 1, t2At.plusMinutes(5)));
        AppointmentEntity r2 = appointmentMapper.selectById(id);
        assertEquals(Integer.valueOf(2), r2.getFinishRemindCount());
        assertEquals(t2At, r2.getFinishLastRemindTime());
        assertEquals(Integer.valueOf(2), r2.getRemindCount());

        // 非 status=2（先改为已取消）不允许再更新
        jdbcTemplate.update("UPDATE appointment SET status = 4 WHERE id = ?", id);
        assertEquals(0, appointmentMapper.markFinishRemindIfLower(id, 3, t2At.plusHours(1)));
    }

    @Test
    @DisplayName("finishTeachingIfTimeout 与 finishTeachingIfAdmin 仅对 status=2 生效且只能成功一次，写入来源与时间正确")
    void timeoutAndAdminCasOnlyOnceOnTeaching() {
        LocalDateTime start = LocalDateTime.now().minusDays(16).withNano(0);
        long idT = insertOrder("CAS-T", 2, start, start, 0, 2);

        // 学生先完成（status=3）→ 超时 CAS 与代确认 CAS 都必须返回 0
        assertEquals(1, appointmentMapper.updateStatusIf(idT, 2, 3, STUDENT_ID));
        assertEquals(0, appointmentMapper.finishTeachingIfTimeout(idT, LocalDateTime.now()));
        assertEquals(0, appointmentMapper.finishTeachingIfAdmin(idT, LocalDateTime.now()));
        assertEquals("student", appointmentMapper.selectById(idT).getFinishSource());

        // 超时自动完成 CAS
        long idTimeout = insertOrder("CAS-TO", 2, start, start, 0, 2);
        LocalDateTime t3Now = LocalDateTime.now().withNano(0);
        assertEquals(1, appointmentMapper.finishTeachingIfTimeout(idTimeout, t3Now));
        assertEquals(0, appointmentMapper.finishTeachingIfTimeout(idTimeout, t3Now.plusMinutes(1)),
                "第二次超时 CAS 必须 0 行");
        assertEquals(0, appointmentMapper.finishTeachingIfAdmin(idTimeout, t3Now.plusMinutes(1)),
                "已超时完成不能再代确认");
        AppointmentEntity t = appointmentMapper.selectById(idTimeout);
        assertEquals(Integer.valueOf(3), t.getStatus());
        assertEquals("timeout", t.getFinishSource());
        assertEquals(Integer.valueOf(3), t.getFinishRemindCount());
        assertEquals(t3Now, t.getFinishTime());

        // 管理员代确认 CAS（先经过 T2 计数 2，完成后计数保留 2）
        long idAdmin = insertOrder("CAS-AD", 2, start, start, 0, 2);
        LocalDateTime adNow = LocalDateTime.now().withNano(0);
        assertEquals(1, appointmentMapper.finishTeachingIfAdmin(idAdmin, adNow));
        assertEquals(0, appointmentMapper.finishTeachingIfAdmin(idAdmin, adNow.plusMinutes(1)));
        assertEquals(0, appointmentMapper.finishTeachingIfTimeout(idAdmin, adNow.plusMinutes(1)));
        AppointmentEntity a = appointmentMapper.selectById(idAdmin);
        assertEquals(Integer.valueOf(3), a.getStatus());
        assertEquals("admin", a.getFinishSource());
        assertEquals(Integer.valueOf(2), a.getFinishRemindCount());
        assertEquals(adNow, a.getFinishTime());

        // 已预约 status=1 订单不能被超时或代确认 CAS 流转
        long idBooked = insertOrder("CAS-B1", 1, start, null, 0, 0);
        assertEquals(0, appointmentMapper.finishTeachingIfTimeout(idBooked, adNow));
        assertEquals(0, appointmentMapper.finishTeachingIfAdmin(idBooked, adNow));
        assertEquals(Integer.valueOf(1), appointmentMapper.selectById(idBooked).getStatus());
    }

    @Test
    @DisplayName("selectTeachingTimeoutBefore 按 COALESCE(start_time, create_time) 过滤与升序稳定排序并支持 limit")
    void selectTeachingTimeoutBeforeFiltersOrdersAndLimits() {
        LocalDateTime now = LocalDateTime.now().withNano(0);
        long oldest = insertOrder("OLD", 2, now.minusDays(11), now.minusDays(10), 0, 0);
        long nullStart = insertOrder("NULLST", 2, now.minusDays(5), null, 0, 0);
        long recent = insertOrder("RECENT", 2, now.minusDays(2), now.minusDays(2), 0, 0);
        long booked = insertOrder("BOOKED", 1, now.minusDays(8), null, 0, 0);
        List<Long> ourIds = List.of(oldest, nullStart, recent, booked);

        List<AppointmentEntity> dueT1 = appointmentMapper.selectTeachingTimeoutBefore(now.minusDays(3), 10);
        List<Long> ourDueIds = dueT1.stream()
                .map(AppointmentEntity::getId)
                .filter(ourIds::contains)
                .toList();
        assertEquals(List.of(oldest, nullStart), ourDueIds,
                "应按 COALESCE(start_time, create_time) 升序（10 天前在前、5 天前回退其次），排除未满 3 天与 status=1");

        List<AppointmentEntity> limited = appointmentMapper.selectTeachingTimeoutBefore(now.minusDays(3), 1);
        assertTrue(limited.size() <= 1, "SQL LIMIT 1 最多返回 1 行");
        List<Long> limitedOur = limited.stream()
                .map(AppointmentEntity::getId)
                .filter(ourIds::contains)
                .toList();
        assertEquals(List.of(oldest), limitedOur, "limit=1 时最早开始的订单优先被取出");
    }
}
