package com.tutor.platform.service.impl;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.tutor.platform.common.BizException;
import com.tutor.platform.common.CacheEvictor;
import com.tutor.platform.domain.OrderDomain;
import com.tutor.platform.entity.AppointmentEntity;
import com.tutor.platform.mapper.AppointmentMapper;
import com.tutor.platform.mapper.RescheduleMapper;
import com.tutor.platform.mapper.SubjectMapper;
import com.tutor.platform.mapper.TutorMapper;
import com.tutor.platform.mapper.UserMapper;
import com.tutor.platform.service.GovernanceService;
import com.tutor.platform.service.MessageService;
import com.tutor.platform.service.WaitlistService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import org.mockito.Mockito;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 订单完成 → 信用分加分接线回归：
 * 加分只在「授课中(2) → 已完成(3)」真正成功的那一次调用，
 * 重复完成（库里已是 3）被状态机拦下，不会再加分。
 */
class OrderServiceFinishTest {

    private AppointmentMapper appointmentMapper;
    private GovernanceService governanceService;
    private WaitlistService waitlistService;
    private MessageService messageService;
    private OrderServiceImpl orderService;

    @BeforeEach
    void setUp() {
        appointmentMapper = mock(AppointmentMapper.class);
        governanceService = mock(GovernanceService.class);
        waitlistService = mock(WaitlistService.class);
        messageService = mock(MessageService.class);
        orderService = new OrderServiceImpl(
                appointmentMapper, mock(TutorMapper.class), mock(UserMapper.class), mock(SubjectMapper.class),
                messageService, mock(RescheduleMapper.class),
                mock(StringRedisTemplate.class), new ObjectMapper(),
                mock(CacheEvictor.class), governanceService, waitlistService,
                mock(com.tutor.platform.service.TutorAvailabilityService.class));
    }

    private AppointmentEntity order(int status) {
        AppointmentEntity a = new AppointmentEntity();
        a.setId(9L);
        a.setOrderNo("20261125090000001");
        a.setStudentId(10L);
        a.setTutorId(2L);
        a.setStatus(status);
        a.setAppointDate(LocalDate.of(2026, 12, 20));
        a.setTimeSlot("09:00-11:00");
        return a;
    }

    @Test
    @DisplayName("授课中确认完成：加 1 信用分，且只加一次")
    void finishAddsCreditOnce() {
        when(appointmentMapper.selectById(9L)).thenReturn(order(OrderDomain.TEACHING));
        when(appointmentMapper.updateStatusIf(eq(9L), eq(OrderDomain.TEACHING), eq(OrderDomain.FINISHED),
                eq(10L))).thenReturn(1);

        orderService.finish(9L, 10L);

        verify(governanceService).onOrderFinished(2L);
    }

    @Test
    @DisplayName("重复确认已完成订单：状态机拦截，不再加分")
    void cannotFinishTwice() {
        when(appointmentMapper.selectById(9L)).thenReturn(order(OrderDomain.FINISHED));

        assertThrows(BizException.class, () -> orderService.finish(9L, 10L));
        verify(governanceService, never()).onOrderFinished(anyLong());
    }

    @Test
    @DisplayName("条件更新失败（并发已变化）：抛异常且不加分")
    void noCreditWhenConditionalUpdateFails() {
        when(appointmentMapper.selectById(9L)).thenReturn(order(OrderDomain.TEACHING));
        when(appointmentMapper.updateStatusIf(anyLong(), anyInt(), anyInt(), anyLong())).thenReturn(0);

        assertThrows(BizException.class, () -> orderService.finish(9L, 10L));
        verify(governanceService, never()).onOrderFinished(anyLong());
    }

    @Test
    @DisplayName("确认完成不触发候补通知：课上完了，时段已是过去时")
    void finishDoesNotNotifyWaitlist() {
        when(appointmentMapper.selectById(9L)).thenReturn(order(OrderDomain.TEACHING));
        when(appointmentMapper.updateStatusIf(eq(9L), eq(OrderDomain.TEACHING), eq(OrderDomain.FINISHED),
                eq(10L))).thenReturn(1);

        orderService.finish(9L, 10L);

        verify(waitlistService, never()).onSlotReleased(anyLong(), any(), anyString());
    }

    @Test
    @DisplayName("学生取消仍触发候补通知：时段真正释放")
    void cancelStillNotifiesWaitlist() {
        when(appointmentMapper.selectById(9L)).thenReturn(order(OrderDomain.PENDING));
        when(appointmentMapper.updateStatusIf(eq(9L), eq(OrderDomain.PENDING), eq(OrderDomain.CANCELED),
                eq(10L))).thenReturn(1);

        orderService.cancel(9L, 10L);

        verify(waitlistService).onSlotReleased(eq(2L), any(), anyString());
    }

    @Test
    @DisplayName("老师拒绝仍触发候补通知：时段真正释放")
    void rejectStillNotifiesWaitlist() {
        when(appointmentMapper.selectById(9L)).thenReturn(order(OrderDomain.PENDING));
        when(appointmentMapper.updateStatusIf(eq(9L), eq(OrderDomain.PENDING), eq(OrderDomain.REJECTED),
                eq(2L))).thenReturn(1);

        orderService.reject(9L, 2L);

        verify(waitlistService).onSlotReleased(eq(2L), any(), anyString());
    }

    @Test
    @DisplayName("拒绝预约带超长原因：按 cancel_note varchar(255) 截断后再落库，256~300 字不再写库失败")
    void rejectWithOverlongReasonTruncatedTo255() {
        when(appointmentMapper.selectById(9L)).thenReturn(order(OrderDomain.PENDING));
        when(appointmentMapper.updateStatusIf(eq(9L), eq(OrderDomain.PENDING), eq(OrderDomain.REJECTED),
                eq(2L))).thenReturn(1);
        String longReason = "乙".repeat(300);

        orderService.reject(9L, 2L, longReason);

        verify(appointmentMapper).updateRejectNote(9L, "乙".repeat(255));
        verify(messageService).send(eq(2L), eq(10L), eq(2), org.mockito.ArgumentMatchers.contains("拒绝原因：" + "乙".repeat(255)));
    }

    @Test
    @DisplayName("接单、开始授课不加信用分")
    void otherActionsDoNotAddCredit() {
        when(appointmentMapper.selectById(9L)).thenReturn(order(OrderDomain.PENDING));
        when(appointmentMapper.updateStatusIf(anyLong(), anyInt(), anyInt(), anyLong())).thenReturn(1);

        orderService.confirm(9L, 2L);
        verify(governanceService, never()).onOrderFinished(anyLong());
    }

    @Test
    @DisplayName("非归属老师接单：403，且不进入状态机、不更新订单")
    void nonOwnerTutorCannotConfirm() {
        when(appointmentMapper.selectById(9L)).thenReturn(order(OrderDomain.PENDING));

        try (MockedStatic<OrderDomain> domain = Mockito.mockStatic(OrderDomain.class)) {
            BizException ex = assertThrows(BizException.class, () -> orderService.confirm(9L, 3L));

            assertEquals(403, ex.getCode());
            assertEquals("无权操作该订单", ex.getMessage());
            domain.verify(() -> OrderDomain.next(anyInt(), anyInt(), anyString()), never());
            verify(appointmentMapper, never()).updateStatusIf(anyLong(), anyInt(), anyInt(), anyLong());
        }
    }

    @Test
    @DisplayName("transition 传入学生 id 却声称老师身份：按订单真实字段判 403，不进入状态机")
    void transitionRejectsSpoofedOperatorType() {
        when(appointmentMapper.selectById(9L)).thenReturn(order(OrderDomain.PENDING));

        try (MockedStatic<OrderDomain> domain = Mockito.mockStatic(OrderDomain.class)) {
            BizException ex = assertThrows(BizException.class,
                    () -> orderService.transition(9L, 10L, OrderDomain.OP_TUTOR, "confirm",
                            OrderDomain.CONFIRMED));

            assertEquals(403, ex.getCode());
            assertEquals("无权操作该订单", ex.getMessage());
            domain.verify(() -> OrderDomain.next(anyInt(), anyInt(), anyString()), never());
            verify(appointmentMapper, never()).updateStatusIf(anyLong(), anyInt(), anyInt(), anyLong());
        }
    }
}
