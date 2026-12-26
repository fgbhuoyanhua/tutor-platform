package com.tutor.platform.service.impl;

import com.tutor.platform.common.CacheEvictor;
import com.tutor.platform.config.OrderTimeoutProperties;
import com.tutor.platform.entity.AppointmentEntity;
import com.tutor.platform.mapper.AppointmentMapper;
import com.tutor.platform.mapper.SubjectMapper;
import com.tutor.platform.mapper.UserMapper;
import com.tutor.platform.service.GovernanceService;
import com.tutor.platform.service.MessageService;
import com.tutor.platform.service.WaitlistService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class OrderTimeoutGapTest {

    private AppointmentMapper appointmentMapper;
    private UserMapper userMapper;
    private SubjectMapper subjectMapper;
    private MessageService messageService;
    private GovernanceService governanceService;
    private CacheEvictor cacheEvictor;
    private OrderTimeoutProperties props;
    private WaitlistService waitlistService;
    private OrderTimeoutServiceImpl service;

    @BeforeEach
    void setUp() {
        appointmentMapper = mock(AppointmentMapper.class);
        userMapper = mock(UserMapper.class);
        subjectMapper = mock(SubjectMapper.class);
        messageService = mock(MessageService.class);
        governanceService = mock(GovernanceService.class);
        cacheEvictor = mock(CacheEvictor.class);
        waitlistService = mock(WaitlistService.class);
        props = new OrderTimeoutProperties();
        props.setEnabled(true);
        props.setT1(Duration.ofMinutes(30));
        props.setT2(Duration.ofHours(2));
        props.setT3(Duration.ofHours(6));
        props.setT4(Duration.ofHours(24));
        props.setBatchSize(50);
        service = new OrderTimeoutServiceImpl(appointmentMapper, userMapper, subjectMapper,
                messageService, governanceService, cacheEvictor, props, waitlistService);
    }

    @Test
    @DisplayName("scheduledScan：scanOnce 意外抛出异常时由定时入口吞掉，避免调度线程终止")
    void scheduledScanSwallowsUncaughtScanException() {
        OrderTimeoutServiceImpl spyService = spy(service);
        doThrow(new IllegalStateException("unexpected scanner crash"))
                .when(spyService).scanOnce(any(LocalDateTime.class));

        assertDoesNotThrow(spyService::scheduledScan);
        verify(spyService).scanOnce(any(LocalDateTime.class));
    }

    @Test
    @DisplayName("remindByAdmin：待确认订单 createTime 为 null 时跳过 T3 时间判断，允许管理员介入")
    void remindByAdminAllowsPendingOrderWithoutCreateTime() {
        AppointmentEntity order = new AppointmentEntity();
        order.setId(88L);
        order.setOrderNo("T20261205000088");
        order.setStudentId(4L);
        order.setTutorId(2L);
        order.setStatus(0);
        order.setCreateTime(null);
        when(appointmentMapper.selectById(88L)).thenReturn(order);
        when(appointmentMapper.markAdminRemind(eq(88L), any(LocalDateTime.class))).thenReturn(1);

        service.remindByAdmin(88L, 1L);

        verify(appointmentMapper).markAdminRemind(eq(88L), any(LocalDateTime.class));
        verify(messageService).send(eq(0L), eq(2L), eq(3), contains("管理员再次提醒"));
    }
}