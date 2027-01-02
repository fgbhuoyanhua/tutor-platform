package com.tutor.platform.mapper;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 并发兜底的数据库唯一约束与行锁 SQL 真实库验证。
 * @Transactional 回滚，不污染演示数据。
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
class ConcurrencyConstraintTest {

    @Autowired private UserMapper userMapper;
    @Autowired private AppointmentMapper appointmentMapper;
    @Autowired private JdbcTemplate jdbcTemplate;

    @Test
    @DisplayName("行锁语句可在事务中正常加锁并返回主键")
    void lockByIdWorks() {
        assertEquals(4L, userMapper.lockById(4L));
        assertEquals(1462L, appointmentMapper.lockById(1462L));
    }

    @Test
    @DisplayName("候补唯一约束：同老师同时段只允许一个已通知(status=1)，并发通知第二人由唯一索引兜底")
    void waitlistOnlyOneNotifiedPerSlot() {
        LocalDate date = LocalDate.of(2031, 3, 1);
        jdbcTemplate.update("INSERT INTO slot_waitlist(student_id,tutor_id,appoint_date,time_slot,status) VALUES(?,?,?,?,1)",
                901L, 2L, date, "09:00-11:00");
        assertThrows(DataIntegrityViolationException.class, () ->
                jdbcTemplate.update("INSERT INTO slot_waitlist(student_id,tutor_id,appoint_date,time_slot,status) VALUES(?,?,?,?,1)",
                        902L, 2L, date, "09:00-11:00"));
        // 已取消(3)不算活跃，同学生同老师同时间可再候补
        jdbcTemplate.update("INSERT INTO slot_waitlist(student_id,tutor_id,appoint_date,time_slot,status) VALUES(?,?,?,?,3)",
                901L, 2L, date, "09:00-11:00");
        // 已通知者置为已转化(2)后可通知下一位
        jdbcTemplate.update("UPDATE slot_waitlist SET status=2 WHERE student_id=901 AND tutor_id=2 AND appoint_date=? AND status=1", date);
        jdbcTemplate.update("INSERT INTO slot_waitlist(student_id,tutor_id,appoint_date,time_slot,status) VALUES(?,?,?,?,1)",
                903L, 2L, date, "09:00-11:00");
        Integer notified = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM slot_waitlist WHERE tutor_id=2 AND appoint_date=? AND time_slot='09:00-11:00' AND status=1",
                Integer.class, date);
        assertEquals(1, notified);
    }

    @Test
    @DisplayName("候补活跃唯一约束：同一学生同一老师同一时段不允许重复等待")
    void waitlistStudentUniqueActive() {
        LocalDate date = LocalDate.of(2031, 3, 2);
        jdbcTemplate.update("INSERT INTO slot_waitlist(student_id,tutor_id,appoint_date,time_slot,status) VALUES(?,?,?,?,0)",
                901L, 2L, date, "13:00-15:00");
        assertThrows(DataIntegrityViolationException.class, () ->
                jdbcTemplate.update("INSERT INTO slot_waitlist(student_id,tutor_id,appoint_date,time_slot,status) VALUES(?,?,?,?,0)",
                        901L, 2L, date, "13:00-15:00"));
    }

    @Test
    @DisplayName("调课待处理唯一约束：同一订单只允许一条待处理申请，已处理后可再次申请")
    void rescheduleOnlyOnePendingPerOrder() {
        Long orderId = 1462L;
        jdbcTemplate.update("INSERT INTO reschedule(order_id,student_id,old_date,old_slot,new_date,new_slot,status) VALUES(?,?,?,?,?,?,0)",
                orderId, 156L, LocalDate.of(2026, 12, 21), "09:00-11:00", LocalDate.of(2031, 3, 3), "13:00-15:00");
        assertThrows(DataIntegrityViolationException.class, () ->
                jdbcTemplate.update("INSERT INTO reschedule(order_id,student_id,old_date,old_slot,new_date,new_slot,status) VALUES(?,?,?,?,?,?,0)",
                        orderId, 156L, LocalDate.of(2026, 12, 21), "09:00-11:00", LocalDate.of(2031, 3, 4), "13:00-15:00"));
        // 处理掉待申请后可再次提交
        jdbcTemplate.update("UPDATE reschedule SET status=1, handle_time=NOW() WHERE order_id=? AND status=0", orderId);
        jdbcTemplate.update("INSERT INTO reschedule(order_id,student_id,old_date,old_slot,new_date,new_slot,status) VALUES(?,?,?,?,?,?,0)",
                orderId, 156L, LocalDate.of(2026, 12, 21), "09:00-11:00", LocalDate.of(2031, 3, 4), "13:00-15:00");
        Integer pending = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM reschedule WHERE order_id=? AND status=0", Integer.class, orderId);
        assertEquals(1, pending);
        assertTrue(orderId > 0);
    }
}