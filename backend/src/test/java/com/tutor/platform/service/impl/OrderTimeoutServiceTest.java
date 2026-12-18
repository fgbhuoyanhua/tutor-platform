package com.tutor.platform.service.impl;

import com.tutor.platform.common.CacheEvictor;
import com.tutor.platform.config.OrderTimeoutProperties;
import com.tutor.platform.entity.AppointmentEntity;
import com.tutor.platform.mapper.AppointmentMapper;
import com.tutor.platform.mapper.SubjectMapper;
import com.tutor.platform.mapper.UserMapper;
import com.tutor.platform.service.GovernanceService;
import com.tutor.platform.service.MessageService;
import com.tutor.platform.service.OrderTimeoutService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 超时扫描单测：T1/T2/T3/T4 动作、同阶段幂等（重复扫描只提醒一次）、自动关闭只执行一次。
 */
class OrderTimeoutServiceTest {

    private AppointmentMapper appointmentMapper;
    private MessageService messageService;
    private CacheEvictor cacheEvictor;
    private OrderTimeoutProperties props;
    private OrderTimeoutServiceImpl service;

    private final LocalDateTime NOW = LocalDateTime.of(2026, 12, 5, 12, 0);

    @BeforeEach
    void setUp() {
        appointmentMapper = mock(AppointmentMapper.class);
        messageService = mock(MessageService.class);
        cacheEvictor = mock(CacheEvictor.class);
        props = new OrderTimeoutProperties();
        props.setT1(Duration.ofMinutes(30));
        props.setT2(Duration.ofHours(2));
        props.setT3(Duration.ofHours(6));
        props.setT4(Duration.ofHours(24));
        service = new OrderTimeoutServiceImpl(
                appointmentMapper,
                mock(UserMapper.class),
                mock(SubjectMapper.class),
                messageService,
                mock(GovernanceService.class),
                cacheEvictor,
                props,
                mock(com.tutor.platform.service.WaitlistService.class));
    }

    private AppointmentEntity order(int minutesAgo, int remindCount) {
        AppointmentEntity o = new AppointmentEntity();
        o.setId(88L);
        o.setOrderNo("T20261205000001");
        o.setStudentId(4L);
        o.setTutorId(2L);
        o.setSubjectId(1L);
        o.setAppointDate(LocalDate.of(2027, 1, 1));
        o.setTimeSlot("09:00-11:00");
        o.setStatus(0);
        o.setCreateTime(NOW.minusMinutes(minutesAgo));
        o.setRemindCount(remindCount);
        return o;
    }

    private void scanReturns(AppointmentEntity o) {
        when(appointmentMapper.selectPendingBefore(any(), anyInt())).thenReturn(List.of(o));
    }

    @Test
    @DisplayName("T1：超过30分钟首次提醒老师，remind_count 推进到1")
    void remindT1Once() {
        AppointmentEntity o = order(31, 0);
        scanReturns(o);
        // 模拟数据库条件更新：成功时把实体阶段也推进，后续扫描便不会重复触发
        when(appointmentMapper.markRemindIfLower(eq(88L), eq(1), eq(NOW))).thenAnswer(inv -> {
            o.setRemindCount(1);
            return 1;
        });

        OrderTimeoutService.ScanResult first = service.scanOnce(NOW);
        OrderTimeoutService.ScanResult second = service.scanOnce(NOW);

        assertEquals(1, first.remindedT1());
        assertEquals(0, second.remindedT1(), "第二次扫描不应重复提醒同一阶段");
        verify(messageService, times(1)).send(eq(0L), eq(2L), eq(3), contains("请尽快接单或拒绝"));
    }

    @Test
    @DisplayName("T2：超过2小时二次提醒，内容带“二次提醒”")
    void remindT2() {
        AppointmentEntity o = order(121, 1);
        scanReturns(o);
        when(appointmentMapper.markRemindIfLower(88L, 2, NOW)).thenReturn(1);

        OrderTimeoutService.ScanResult r = service.scanOnce(NOW);

        assertEquals(1, r.remindedT2());
        verify(messageService).send(eq(0L), eq(2L), eq(3), contains("二次提醒"));
    }

    @Test
    @DisplayName("T3：超过6小时提醒学生，进入待介入队列（扫描统计 T3=1）")
    void remindT3ToStudent() {
        AppointmentEntity o = order(361, 2);
        scanReturns(o);
        when(appointmentMapper.markRemindIfLower(88L, 3, NOW)).thenReturn(1);

        OrderTimeoutService.ScanResult r = service.scanOnce(NOW);

        assertEquals(1, r.remindedT3());
        verify(messageService).send(eq(0L), eq(4L), eq(3), contains("平台已介入"));
        verify(messageService, never()).send(eq(0L), eq(2L), anyInt(), anyString());
    }

    @Test
    @DisplayName("T4：超过24小时自动关闭，写 timeout 原因并通知双方")
    void autoCancelAtT4() {
        AppointmentEntity o = order(25 * 60, 3);
        scanReturns(o);
        when(appointmentMapper.cancelIfPending(88L, "timeout", "老师超时未确认，系统自动关闭")).thenReturn(1);

        OrderTimeoutService.ScanResult r = service.scanOnce(NOW);

        assertEquals(1, r.canceled());
        verify(messageService).send(eq(0L), eq(4L), eq(3), contains("自动关闭"));
        verify(messageService).send(eq(0L), eq(2L), eq(3), contains("自动关闭"));
        verify(cacheEvictor).evictDashboard(2L);
    }

    @Test
    @DisplayName("幂等：条件更新影响0行时不发消息（并发/重复扫描已被别的线程处理）")
    void noMessageWhenMarkFails() {
        AppointmentEntity o = order(31, 0);
        scanReturns(o);
        when(appointmentMapper.markRemindIfLower(anyLong(), anyInt(), any())).thenReturn(0);

        OrderTimeoutService.ScanResult r = service.scanOnce(NOW);

        assertEquals(0, r.remindedT1());
        verify(messageService, never()).send(anyLong(), anyLong(), anyInt(), anyString());
    }

    @Test
    @DisplayName("T4 幂等：自动关闭影响0行（已被学生/管理员取消）时不再发消息")
    void noMessageWhenCancelFails() {
        AppointmentEntity o = order(25 * 60, 3);
        scanReturns(o);
        when(appointmentMapper.cancelIfPending(anyLong(), anyString(), anyString())).thenReturn(0);

        OrderTimeoutService.ScanResult r = service.scanOnce(NOW);

        assertEquals(0, r.canceled());
        verify(messageService, never()).send(anyLong(), anyLong(), anyInt(), anyString());
    }

    @Test
    @DisplayName("尚未到T1：不提醒")
    void noRemindBeforeT1() {
        AppointmentEntity o = order(10, 0);
        scanReturns(o);

        OrderTimeoutService.ScanResult r = service.scanOnce(NOW);

        assertEquals(0, r.remindedT1() + r.remindedT2() + r.remindedT3());
        verify(messageService, never()).send(anyLong(), anyLong(), anyInt(), anyString());
    }
}
