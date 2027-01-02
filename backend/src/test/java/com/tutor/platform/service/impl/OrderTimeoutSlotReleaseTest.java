package com.tutor.platform.service.impl;

import com.tutor.platform.common.CacheEvictor;
import com.tutor.platform.config.OrderTimeoutProperties;
import com.tutor.platform.mapper.AppointmentMapper;
import com.tutor.platform.mapper.SubjectMapper;
import com.tutor.platform.mapper.UserMapper;
import com.tutor.platform.service.GovernanceService;
import com.tutor.platform.service.MessageService;
import com.tutor.platform.service.OrderTimeoutService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;

/**
 * 真实数据库集成断言：T4 自动关闭后，MySQL 生成列 active_flag 变 NULL，
 * 同一老师/日期/时段的唯一索引不再拦截，可以再次插入待确认订单。
 *
 * <p>必须在真实 MySQL 上跑：Mockito 无法验证生成列和 uk_slot_active。
 * 用 {@code @Transactional} 回滚测试数据，不污染演示库；测试订单统一使用
 * {@code IT-T4-} 前缀，异常中断时也可按前缀手工清理。
 */
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.NONE,
        properties = {
                "order.timeout.enabled=false",
                "order.teach-timeout.enabled=false",
                "order.timeout.batch-size=1",
                "spring.task.scheduling.enabled=false",
                "app.realtime.enabled=false"
        })
@Transactional
class OrderTimeoutSlotReleaseTest {

    private static final Long STUDENT_ID = 4L;
    private static final Long TUTOR_ID = 2L;
    private static final Long SUBJECT_ID = 1L;
    private static final LocalDate APPOINT_DATE = LocalDate.of(2029, 1, 15);
    private static final String TIME_SLOT = "03:00-05:00";
    private static final String ORDER_NO_PREFIX = "IT-T4-";

    @Autowired
    private AppointmentMapper appointmentMapper;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private OrderTimeoutServiceImpl service;

    @BeforeEach
    void setUp() {
        cleanupTestOrders();
        OrderTimeoutProperties props = new OrderTimeoutProperties();
        props.setEnabled(false);
        props.setBatchSize(1);
        props.setT1(Duration.ofMinutes(30));
        props.setT2(Duration.ofHours(2));
        props.setT3(Duration.ofHours(6));
        props.setT4(Duration.ofHours(24));
        service = new OrderTimeoutServiceImpl(
                appointmentMapper,
                mock(UserMapper.class),
                mock(SubjectMapper.class),
                mock(MessageService.class),
                mock(GovernanceService.class),
                mock(CacheEvictor.class),
                props,
                mock(com.tutor.platform.service.WaitlistService.class));
    }

    @AfterEach
    void tearDown() {
        cleanupTestOrders();
    }

    @Test
    @DisplayName("T4 自动关闭后 active_flag 变 NULL，同一时段可再次插入待确认订单")
    void t4ReleaseSlotAllowsReinsert() {
        long firstId = insertOrder(uniqueOrderNo("A"), LocalDateTime.of(1970, 1, 1, 0, 0));
        assertEquals(1, activeFlag(firstId), "待确认订单的 active_flag 应为 1");

        // 未关闭前，同一时段再插一条有效订单应被 uk_slot_active 拦截
        assertThrows(DataIntegrityViolationException.class,
                () -> insertOrder(uniqueOrderNo("B"), LocalDateTime.now()),
                "同一时段已存在有效订单时，唯一索引应拦截第二条");

        OrderTimeoutService.ScanResult result = service.scanOnce(LocalDateTime.now());
        assertEquals(1, result.scanned(), "只应扫描到本用例的待确认订单");
        assertEquals(1, result.canceled(), "T4 应自动关闭本用例订单");

        Map<String, Object> closed = jdbcTemplate.queryForMap(
                "SELECT status, cancel_reason, cancel_note, active_flag FROM appointment WHERE id = ?", firstId);
        assertEquals(4, ((Number) closed.get("status")).intValue());
        assertEquals("timeout", closed.get("cancel_reason"));
        assertEquals("老师超时未确认，系统自动关闭", closed.get("cancel_note"));
        assertNull(closed.get("active_flag"), "status 离开 0 后生成列必须自动变成 NULL");

        long secondId = insertOrder(uniqueOrderNo("C"), LocalDateTime.now());
        assertEquals(1, activeFlag(secondId),
                "同一老师/日期/时段在旧订单关闭后应能重新占用，active_flag 重新为 1");
    }

    private long insertOrder(String orderNo, LocalDateTime createTime) {
        jdbcTemplate.update(
                "INSERT INTO appointment " +
                        "(order_no, student_id, tutor_id, subject_id, appoint_date, time_slot, total_price, " +
                        " status, pay_status, create_time, remind_count) " +
                        "VALUES (?, ?, ?, ?, ?, ?, 100.00, 0, 0, ?, 3)",
                orderNo, STUDENT_ID, TUTOR_ID, SUBJECT_ID, APPOINT_DATE, TIME_SLOT, createTime);
        Long id = jdbcTemplate.queryForObject(
                "SELECT id FROM appointment WHERE order_no = ?", Long.class, orderNo);
        if (id == null) {
            throw new IllegalStateException("测试订单插入后未查到 id: " + orderNo);
        }
        return id;
    }

    private Integer activeFlag(long id) {
        Map<String, Object> row = jdbcTemplate.queryForMap(
                "SELECT active_flag FROM appointment WHERE id = ?", id);
        Object value = row.get("active_flag");
        return value == null ? null : ((Number) value).intValue();
    }

    private String uniqueOrderNo(String suffix) {
        return ORDER_NO_PREFIX + suffix + "-" + System.nanoTime();
    }

    private void cleanupTestOrders() {
        jdbcTemplate.update("DELETE FROM appointment WHERE order_no LIKE ?", ORDER_NO_PREFIX + "%");
    }
}
