package com.tutor.platform.service.impl;

import com.tutor.platform.common.BizException;
import com.tutor.platform.common.CacheEvictor;
import com.tutor.platform.config.OrderTimeoutProperties;
import com.tutor.platform.entity.AppointmentEntity;
import com.tutor.platform.entity.SubjectEntity;
import com.tutor.platform.entity.UserEntity;
import com.tutor.platform.mapper.AppointmentMapper;
import com.tutor.platform.mapper.SubjectMapper;
import com.tutor.platform.mapper.UserMapper;
import com.tutor.platform.service.GovernanceService;
import com.tutor.platform.service.MessageService;
import com.tutor.platform.service.OrderTimeoutService;
import com.tutor.platform.service.WaitlistService;
import com.tutor.platform.vo.OrderVO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class OrderTimeoutCoverageTest {

    private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 5, 12, 0);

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
        props.setT1(Duration.ofMinutes(30));
        props.setT2(Duration.ofHours(2));
        props.setT3(Duration.ofHours(6));
        props.setT4(Duration.ofHours(24));
        props.setBatchSize(50);
        service = new OrderTimeoutServiceImpl(appointmentMapper, userMapper, subjectMapper,
                messageService, governanceService, cacheEvictor, props, waitlistService);
    }

    private AppointmentEntity order(int minutesAgo, Integer remindCount) {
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
        o.setTotalPrice(new BigDecimal("120.00"));
        return o;
    }

    @Test
    @DisplayName("scheduledScan：关闭时不扫描；启用时调用扫描并吞掉异常")
    void scheduledScanBranches() {
        props.setEnabled(false);
        service.scheduledScan();
        verifyNoInteractions(appointmentMapper);

        props.setEnabled(true);
        when(appointmentMapper.selectPendingBefore(any(), anyInt())).thenReturn(List.of());
        service.scheduledScan();
        verify(appointmentMapper).selectPendingBefore(any(), anyInt());

        when(appointmentMapper.selectPendingBefore(any(), anyInt())).thenThrow(new RuntimeException("db down"));
        service.scheduledScan();
        verify(appointmentMapper, times(2)).selectPendingBefore(any(), anyInt());
    }

    @Test
    @DisplayName("scanOnce：now 为 null 使用当前时间；查询异常返回 failed=1；null/空列表返回 empty")
    void scanOnceNullNowFailureAndEmpty() {
        when(appointmentMapper.selectPendingBefore(any(), anyInt())).thenReturn(List.of());
        OrderTimeoutService.ScanResult r = service.scanOnce(null);
        assertEquals(new OrderTimeoutService.ScanResult(0, 0, 0, 0, 0, 0), r);

        when(appointmentMapper.selectPendingBefore(any(), anyInt())).thenThrow(new RuntimeException("query fail"));
        OrderTimeoutService.ScanResult failed = service.scanOnce(NOW);
        assertEquals(1, failed.failed());

        doReturn(null).when(appointmentMapper).selectPendingBefore(any(), anyInt());
        assertEquals(OrderTimeoutService.ScanResult.empty(), service.scanOnce(NOW));
    }

    @Test
    @DisplayName("scanOnce：跳过非待确认/创建时间为空/未到阈值；提醒阶段用条件更新且只发对应消息")
    void scanOnceNextStageBranches() {
        AppointmentEntity noStatus = order(1, 0);
        noStatus.setStatus(null);
        AppointmentEntity notPending = order(1, 0);
        notPending.setStatus(1);
        AppointmentEntity noCreate = order(1, 0);
        noCreate.setCreateTime(null);
        AppointmentEntity notDue = order(10, 0);
        AppointmentEntity remindNull = order(31, null);
        when(appointmentMapper.selectPendingBefore(any(), anyInt()))
                .thenReturn(List.of(noStatus, notPending, noCreate, notDue, remindNull));
        when(appointmentMapper.markRemindIfLower(88L, 1, NOW)).thenReturn(1);

        OrderTimeoutService.ScanResult r = service.scanOnce(NOW);
        assertEquals(5, r.scanned());
        assertEquals(1, r.remindedT1());
        verify(messageService).send(0L, 2L, 3, "提醒：订单 T20261205000001（2027-01-01 09:00-11:00）已等待超过 30 分钟未确认，请尽快接单或拒绝，超时将自动关闭");
    }

    @Test
    @DisplayName("scanOnce：T2/T3 条件更新成功时推进统计并发送对应对象；already-reminded 最早阶段跳过")
    void scanOnceT2T3AndSkipBranches() {
        AppointmentEntity t2 = order(121, 1);
        t2.setId(2L);
        AppointmentEntity t3 = order(361, 2);
        t3.setId(3L);
        AppointmentEntity skipT3 = order(361, 3);
        skipT3.setId(4L);
        AppointmentEntity skipT2 = order(121, 2);
        skipT2.setId(5L);
        when(appointmentMapper.selectPendingBefore(any(), anyInt())).thenReturn(List.of(t2, t3, skipT3, skipT2));
        when(appointmentMapper.markRemindIfLower(2L, 2, NOW)).thenReturn(1);
        when(appointmentMapper.markRemindIfLower(3L, 3, NOW)).thenReturn(1);

        OrderTimeoutService.ScanResult r = service.scanOnce(NOW);
        assertEquals(1, r.remindedT2());
        assertEquals(1, r.remindedT3());
        assertEquals(0, r.remindedT1());
        verify(messageService).send(eq(0L), eq(2L), eq(3), contains("二次提醒"));
        verify(messageService).send(eq(0L), eq(4L), eq(3), contains("平台已介入"));
        verify(appointmentMapper, never()).markRemindIfLower(4L, 3, NOW);
        verify(appointmentMapper, never()).markRemindIfLower(5L, 2, NOW);
    }

    @Test
    @DisplayName("scanOnce：minutesText 覆盖小时/分钟/秒；T1=T2=T3 边界与秒级文案")
    void scanOnceMinutesTextVariants() {
        props.setT1(Duration.ofSeconds(45));
        props.setT2(Duration.ofMinutes(2));
        props.setT3(Duration.ofSeconds(3600));
        AppointmentEntity t1 = order(1, 0);
        t1.setId(1L);
        t1.setCreateTime(NOW.minusSeconds(45));
        AppointmentEntity t2 = order(1, 1);
        t2.setId(2L);
        t2.setCreateTime(NOW.minusSeconds(120));
        AppointmentEntity t3 = order(1, 2);
        t3.setId(3L);
        t3.setCreateTime(NOW.minusSeconds(3600));
        when(appointmentMapper.selectPendingBefore(any(), anyInt())).thenReturn(List.of(t1, t2, t3));
        when(appointmentMapper.markRemindIfLower(1L, 1, NOW)).thenReturn(1);
        when(appointmentMapper.markRemindIfLower(2L, 2, NOW)).thenReturn(1);
        when(appointmentMapper.markRemindIfLower(3L, 3, NOW)).thenReturn(1);

        OrderTimeoutService.ScanResult r = service.scanOnce(NOW);
        assertEquals(1, r.remindedT1());
        assertEquals(1, r.remindedT2());
        assertEquals(1, r.remindedT3());
        verify(messageService).send(eq(0L), eq(2L), eq(3), contains("45 秒"));
        verify(messageService).send(eq(0L), eq(2L), eq(3), contains("2 分钟"));
        verify(messageService).send(eq(0L), eq(4L), eq(3), contains("1 小时"));
    }

    @Test
    @DisplayName("scanOnce：T4 自动关闭成功通知双方、清缓存并释放候补；候补/消息异常被吞掉")
    void scanOnceT4WithDegradedNotifications() {
        AppointmentEntity o = order(25 * 60, 3);
        when(appointmentMapper.selectPendingBefore(any(), anyInt())).thenReturn(List.of(o));
        when(appointmentMapper.cancelIfPending(88L, "timeout", "老师超时未确认，系统自动关闭")).thenReturn(1);
        doThrow(new RuntimeException("msg fail")).when(messageService).send(anyLong(), anyLong(), anyInt(), anyString());
        doThrow(new RuntimeException("waitlist fail")).when(waitlistService).onSlotReleased(2L, o.getAppointDate(), "09:00-11:00");
        when(appointmentMapper.markRemindIfLower(anyLong(), anyInt(), any())).thenReturn(0);

        OrderTimeoutService.ScanResult r = service.scanOnce(NOW);
        assertEquals(1, r.canceled());
        assertEquals(0, r.failed());
        verify(cacheEvictor).evictDashboard(2L);
        verify(waitlistService).onSlotReleased(2L, o.getAppointDate(), "09:00-11:00");
    }

    @Test
    @DisplayName("scanOnce：单条订单异常计入 failed；T4 条件更新失败不计关闭；early T4 仍跳过其余阶段")
    void scanOnceFailureAndT4Idempotent() {
        AppointmentEntity ok = order(25 * 60, 3);
        ok.setId(1L);
        AppointmentEntity failing = order(31, 0);
        failing.setId(2L);
        when(appointmentMapper.selectPendingBefore(any(), anyInt())).thenReturn(List.of(ok, failing));
        when(appointmentMapper.cancelIfPending(1L, "timeout", "老师超时未确认，系统自动关闭")).thenReturn(0);
        when(appointmentMapper.markRemindIfLower(anyLong(), anyInt(), any())).thenReturn(0);
        when(appointmentMapper.markRemindIfLower(2L, 1, NOW)).thenThrow(new RuntimeException("update fail"));

        OrderTimeoutService.ScanResult r = service.scanOnce(NOW);
        assertEquals(2, r.scanned());
        assertEquals(0, r.canceled());
        assertEquals(1, r.failed());
        verify(cacheEvictor, never()).evictDashboard(anyLong());
    }

    @Test
    @DisplayName("pendingIntervention：limit 收敛 1..500（<=0 默认200），空结果安全，VO 映射缺失用户/科目")
    void pendingInterventionBranchesAndToVo() {
        when(appointmentMapper.selectPendingBefore(any(), anyInt())).thenReturn(null);
        assertTrue(service.pendingIntervention(0).isEmpty());
        verify(appointmentMapper).selectPendingBefore(any(), eq(200));

        AppointmentEntity full = order(400, 2);
        full.setCancelReason("timeout");
        full.setCancelNote("超时关闭");
        AppointmentEntity sparse = new AppointmentEntity();
        sparse.setId(99L);
        when(appointmentMapper.selectPendingBefore(any(), eq(500))).thenReturn(List.of(full, sparse));
        UserEntity student = new UserEntity();
        student.setId(4L); student.setRealName("张同学");
        UserEntity tutor = new UserEntity();
        tutor.setId(2L); tutor.setRealName("王老师");
        when(userMapper.selectById(4L)).thenReturn(student);
        when(userMapper.selectById(2L)).thenReturn(tutor);
        SubjectEntity subject = new SubjectEntity();
        subject.setId(1L); subject.setName("数学");
        when(subjectMapper.selectById(1L)).thenReturn(subject);

        List<OrderVO> list = service.pendingIntervention(999);
        assertEquals(2, list.size());
        OrderVO vo = list.get(0);
        assertEquals(88L, vo.getId());
        assertEquals("张同学", vo.getStudentName());
        assertEquals("王老师", vo.getTutorName());
        assertEquals("数学", vo.getSubjectName());
        assertEquals("待确认", vo.getStatusName());
        assertEquals("系统超时自动关闭", vo.getCancelReasonLabel());
        assertEquals("超时关闭", vo.getCancelNote());

        OrderVO emptyVO = list.get(1);
        assertNull(emptyVO.getStudentName());
        assertNull(emptyVO.getTutorName());
        assertNull(emptyVO.getSubjectName());
        assertNull(emptyVO.getStatusName());
        assertNull(emptyVO.getCancelReasonLabel());
    }

    @Test
    @DisplayName("pendingIntervention：正常 limit 透传，用户/科目查不到时 VO 对应名称为 null")
    void pendingInterventionNormalLimitMissingLookups() {
        AppointmentEntity o = order(400, 2);
        when(appointmentMapper.selectPendingBefore(any(), eq(10))).thenReturn(List.of(o));
        when(userMapper.selectById(4L)).thenReturn(null);
        when(userMapper.selectById(2L)).thenReturn(null);
        when(subjectMapper.selectById(1L)).thenReturn(null);
        List<OrderVO> list = service.pendingIntervention(10);
        assertEquals(1, list.size());
        assertNull(list.get(0).getStudentName());
        assertNull(list.get(0).getTutorName());
        assertNull(list.get(0).getSubjectName());
    }

    @Test
    @DisplayName("requireIntervention：null ID/不存在 404；状态 null/非待确认 400；未超 T3 400；超 T3 返回")
    void requireInterventionBranchesViaRemind() {
        assertEquals(404, assertThrows(BizException.class, () -> service.remindByAdmin(null, 1L)).getCode());
        when(appointmentMapper.selectById(9L)).thenReturn(null);
        assertEquals(404, assertThrows(BizException.class, () -> service.remindByAdmin(9L, 1L)).getCode());

        AppointmentEntity noStatus = order(400, 0);
        noStatus.setStatus(null);
        when(appointmentMapper.selectById(10L)).thenReturn(noStatus);
        assertEquals(400, assertThrows(BizException.class, () -> service.remindByAdmin(10L, 1L)).getCode());

        AppointmentEntity done = order(400, 0);
        done.setStatus(3);
        when(appointmentMapper.selectById(11L)).thenReturn(done);
        assertEquals(400, assertThrows(BizException.class, () -> service.remindByAdmin(11L, 1L)).getCode());

        AppointmentEntity fresh = order(1, 0);
        fresh.setCreateTime(LocalDateTime.now());
        when(appointmentMapper.selectById(12L)).thenReturn(fresh);
        assertEquals("该订单尚未超过 T3 阈值，暂不需要人工介入",
                assertThrows(BizException.class, () -> service.remindByAdmin(12L, 1L)).getMessage());
    }

    @Test
    @DisplayName("remindByAdmin：条件更新失败 400；成功发送管理员再次提醒给老师")
    void remindByAdminSuccessAndFailure() {
        AppointmentEntity o = order(400, 0);
        when(appointmentMapper.selectById(88L)).thenReturn(o);
        when(appointmentMapper.markAdminRemind(eq(88L), any())).thenReturn(0);
        assertEquals("订单状态已变化，无法再次提醒",
                assertThrows(BizException.class, () -> service.remindByAdmin(88L, 1L)).getMessage());

        when(appointmentMapper.markAdminRemind(eq(88L), any())).thenReturn(1);
        service.remindByAdmin(88L, 1L);
        verify(messageService).send(eq(0L), eq(2L), eq(3), contains("管理员再次提醒：订单 T20261205000001"));
    }

    @Test
    @DisplayName("cancelByAdmin：理由空/null/超长 400；条件更新失败 400；成功通知双方、清缓存并释放候补")
    void cancelByAdminBranches() {
        assertEquals("请填写代取消理由",
                assertThrows(BizException.class, () -> service.cancelByAdmin(1L, null, 1L)).getMessage());
        assertEquals("请填写代取消理由",
                assertThrows(BizException.class, () -> service.cancelByAdmin(1L, "   ", 1L)).getMessage());
        assertEquals("代取消理由不能超过200字",
                assertThrows(BizException.class, () -> service.cancelByAdmin(1L, "字".repeat(201), 1L)).getMessage());

        AppointmentEntity o = order(400, 0);
        when(appointmentMapper.selectById(88L)).thenReturn(o);
        when(appointmentMapper.cancelIfPending(88L, "admin", "管理员取消")).thenReturn(0);
        assertEquals("订单状态已变化，无法代取消",
                assertThrows(BizException.class, () -> service.cancelByAdmin(88L, " 管理员取消 ", 1L)).getMessage());

        when(appointmentMapper.cancelIfPending(88L, "admin", "管理员取消")).thenReturn(1);
        service.cancelByAdmin(88L, " 管理员取消 ", 1L);
        verify(messageService).send(eq(0L), eq(4L), eq(3), contains("管理员已代取消订单"));
        verify(messageService).send(eq(0L), eq(2L), eq(3), contains("管理员已代取消订单"));
        verify(cacheEvictor).evictDashboard(2L);
        verify(waitlistService).onSlotReleased(2L, o.getAppointDate(), "09:00-11:00");
    }

    @Test
    @DisplayName("cancelByAdmin：候补通知异常被吞掉；消息发送异常不影响状态流转")
    void cancelByAdminDegradedNotifications() {
        AppointmentEntity o = order(400, 0);
        when(appointmentMapper.selectById(88L)).thenReturn(o);
        when(appointmentMapper.cancelIfPending(88L, "admin", "取消")).thenReturn(1);
        doThrow(new RuntimeException("send fail")).when(messageService).send(anyLong(), anyLong(), anyInt(), anyString());
        doThrow(new RuntimeException("release fail")).when(waitlistService).onSlotReleased(2L, o.getAppointDate(), "09:00-11:00");
        service.cancelByAdmin(88L, "取消", 1L);
        verify(cacheEvictor).evictDashboard(2L);
    }

    @Test
    @DisplayName("recordViolationByAdmin：记录 type=2 超时违规警告，扣分 0，原因包含 T3 阈值文案")
    void recordViolationByAdminDelegates() {
        AppointmentEntity o = order(400, 0);
        when(appointmentMapper.selectById(88L)).thenReturn(o);
        service.recordViolationByAdmin(88L, 1L);
        verify(governanceService).recordViolation(2L, 2, "appointment", 88L, 0,
                "超时未确认（订单 T20261205000001，超过 6 小时未处理）", 1L);
    }
}