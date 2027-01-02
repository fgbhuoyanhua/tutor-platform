package com.tutor.platform.mapper;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * 学生自身时段冲突 SQL 的真实库断言：
 * 只统计 status in (0,1,2)；已取消(4)不占用；调课时能排除当前订单。
 *
 * <p>@Transactional 回滚，不污染演示库；测试订单统一 IT-STU- 前缀，异常中断也可手工清理。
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
class AppointmentMapperStudentConflictTest {

    private static final Long STUDENT_ID = 4L;
    private static final Long TUTOR_ID = 2L;
    private static final Long OTHER_TUTOR_ID = 3L;
    private static final Long SUBJECT_ID = 1L;
    private static final LocalDate APPOINT_DATE = LocalDate.of(2031, 2, 10);
    private static final String TIME_SLOT = "03:00-05:00";
    private static final String ORDER_NO_PREFIX = "IT-STU-";

    @Autowired
    private AppointmentMapper appointmentMapper;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @BeforeEach
    void setUp() {
        cleanupTestOrders();
    }

    @AfterEach
    void tearDown() {
        cleanupTestOrders();
    }

    @Test
    @DisplayName("学生有效订单状态 0/1/2 计入冲突，取消状态 4 不占用时段")
    void countsActiveStatusesAndIgnoresCancelled() {
        long id = insertOrder("A", TUTOR_ID, 0);

        assertEquals(1, appointmentMapper.countStudentConflict(STUDENT_ID, APPOINT_DATE, TIME_SLOT, null));
        updateStatus(id, 1);
        assertEquals(1, appointmentMapper.countStudentConflict(STUDENT_ID, APPOINT_DATE, TIME_SLOT, null));
        updateStatus(id, 2);
        assertEquals(1, appointmentMapper.countStudentConflict(STUDENT_ID, APPOINT_DATE, TIME_SLOT, null));
        updateStatus(id, 4);
        assertEquals(0, appointmentMapper.countStudentConflict(STUDENT_ID, APPOINT_DATE, TIME_SLOT, null),
                "已取消订单 status=4 不占用学生时段");
    }

    @Test
    @DisplayName("调课排除当前订单：学生不会被自己的原订单拦下")
    void excludesSpecifiedOrder() {
        long id = insertOrder("B", TUTOR_ID, 1);

        assertEquals(1, appointmentMapper.countStudentConflict(STUDENT_ID, APPOINT_DATE, TIME_SLOT, null));
        assertEquals(0,
                appointmentMapper.countStudentConflict(STUDENT_ID, APPOINT_DATE, TIME_SLOT, id),
                "excludeId 指向当前订单时，只应排除它自己");
    }

    @Test
    @DisplayName("不同老师同一学生同一时段：两条有效订单都计入学生冲突")
    void countsOtherTutorOrderForSameStudent() {
        long first = insertOrder("C", TUTOR_ID, 1);
        insertOrder("D", OTHER_TUTOR_ID, 1);

        assertEquals(2, appointmentMapper.countStudentConflict(STUDENT_ID, APPOINT_DATE, TIME_SLOT, null));
        assertEquals(1,
                appointmentMapper.countStudentConflict(STUDENT_ID, APPOINT_DATE, TIME_SLOT, first),
                "排除第一笔后，另一老师的同段订单仍应计入");
    }

    private long insertOrder(String suffix, long tutorId, int status) {
        String orderNo = ORDER_NO_PREFIX + suffix + "-" + System.nanoTime();
        jdbcTemplate.update(
                "INSERT INTO appointment " +
                        "(order_no, student_id, tutor_id, subject_id, appoint_date, time_slot, total_price, " +
                        " status, pay_status, create_time, remind_count) " +
                        "VALUES (?, ?, ?, ?, ?, ?, 100.00, ?, 0, ?, 0)",
                orderNo, STUDENT_ID, tutorId, SUBJECT_ID, APPOINT_DATE, TIME_SLOT, status,
                LocalDateTime.of(2026, 12, 6, 10, 0));
        Long id = jdbcTemplate.queryForObject(
                "SELECT id FROM appointment WHERE order_no = ?", Long.class, orderNo);
        if (id == null) {
            throw new IllegalStateException("测试订单插入后未查到 id: " + orderNo);
        }
        return id;
    }

    /**
     * 走 MyBatis update 而不是 JdbcTemplate：既触发 active_flag 生成列更新，
     * 也清掉 MyBatis 一级缓存，避免同一个事务里 count 读到旧结果。
     */
    private void updateStatus(long id, int status) {
        var entity = appointmentMapper.selectById(id);
        entity.setStatus(status);
        appointmentMapper.updateById(entity);
    }

    private void cleanupTestOrders() {
        jdbcTemplate.update("DELETE FROM appointment WHERE order_no LIKE ?", ORDER_NO_PREFIX + "%");
    }
}
