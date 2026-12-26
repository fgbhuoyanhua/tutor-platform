package com.tutor.platform.service.impl;

import com.tutor.platform.common.BizException;
import com.tutor.platform.common.CacheEvictor;
import com.tutor.platform.config.TeachTimeoutProperties;
import com.tutor.platform.entity.AppointmentEntity;
import com.tutor.platform.entity.SubjectEntity;
import com.tutor.platform.entity.UserEntity;
import com.tutor.platform.mapper.AppointmentMapper;
import com.tutor.platform.mapper.SubjectMapper;
import com.tutor.platform.mapper.UserMapper;
import com.tutor.platform.service.GovernanceService;
import com.tutor.platform.service.MessageService;
import com.tutor.platform.vo.OrderVO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * 管理员「授课超时待确认列表」与「代确认完成」服务单测。
 */
class AdminTeachingFinishServiceTest {

    private static final Long ORDER_ID = 8801L;
    private static final Long STUDENT_ID = 4L;
    private static final Long TUTOR_ID = 2L;
    private static final Long ADMIN_ID = 1L;
    private static final String ORDER_NO = "20261226880001";

    private AppointmentMapper appointmentMapper;
    private UserMapper userMapper;
    private SubjectMapper subjectMapper;
    private MessageService messageService;
    private GovernanceService governanceService;
    private CacheEvictor cacheEvictor;
    private TeachTimeoutProperties props;
    private TeachingTimeoutServiceImpl service;

    @BeforeEach
    void setUp() {
        appointmentMapper = mock(AppointmentMapper.class);
        userMapper = mock(UserMapper.class);
        subjectMapper = mock(SubjectMapper.class);
        messageService = mock(MessageService.class);
        governanceService = mock(GovernanceService.class);
        cacheEvictor = mock(CacheEvictor.class);
        props = new TeachTimeoutProperties(); // 默认 intervention-after = 7d
        service = new TeachingTimeoutServiceImpl(appointmentMapper, userMapper, subjectMapper,
                messageService, governanceService, cacheEvictor, props);
    }

    private AppointmentEntity teachingOrder(LocalDateTime start, LocalDateTime createTime) {
        AppointmentEntity o = new AppointmentEntity();
        o.setId(ORDER_ID);
        o.setOrderNo(ORDER_NO);
        o.setStudentId(STUDENT_ID);
        o.setTutorId(TUTOR_ID);
        o.setSubjectId(1L);
        o.setAppointDate(LocalDate.of(2026, 12, 18));
        o.setTimeSlot("09:00-11:00");
        o.setTotalPrice(new BigDecimal("200.00"));
        o.setStatus(2);
        o.setStatus(o.getStatus());
        o.setStartTime(start);
        o.setCreateTime(createTime);
        o.setFinishRemindCount(2);
        o.setFinishLastRemindTime(LocalDateTime.of(2026, 12, 25, 10, 0));
        o.setFinishSource("student");
        o.setRemindCount(0);
        return o;
    }

    // ==================== teachingPending ====================

    @Test
    @DisplayName("teachingPending：limit 收敛（<=0 默认 200、超 500 截到 500、正常值原样），查询满 intervention-after 的 status=2")
    void teachingPendingLimitConvergenceAndWindow() {
        when(appointmentMapper.selectTeachingTimeoutBefore(any(), anyInt())).thenReturn(new ArrayList<>());

        LocalDateTime before = LocalDateTime.now();
        service.teachingPending(0);
        service.teachingPending(-5);
        service.teachingPending(999);
        service.teachingPending(50);
        service.teachingPending(1);
        LocalDateTime after = LocalDateTime.now();

        ArgumentCaptor<LocalDateTime> deadlineCap = ArgumentCaptor.forClass(LocalDateTime.class);
        ArgumentCaptor<Integer> limitCap = ArgumentCaptor.forClass(Integer.class);
        verify(appointmentMapper, times(5)).selectTeachingTimeoutBefore(deadlineCap.capture(), limitCap.capture());

        assertEquals(List.of(200, 200, 500, 50, 1), limitCap.getAllValues());
        for (LocalDateTime deadline : deadlineCap.getAllValues()) {
            assertTrue(!deadline.isBefore(before.minus(props.getInterventionAfter())));
            assertTrue(!deadline.isAfter(after.minus(props.getInterventionAfter())));
        }
    }

    @Test
    @DisplayName("teachingPending：mapper 返回 null 或含 null 行时返回非空安全列表")
    void teachingPendingNullAndNullRowsSafe() {
        when(appointmentMapper.selectTeachingTimeoutBefore(any(), anyInt())).thenReturn(null);
        assertNotNull(service.teachingPending(10));
        assertTrue(service.teachingPending(10).isEmpty());

        when(appointmentMapper.selectTeachingTimeoutBefore(any(), anyInt()))
                .thenReturn(Arrays.asList((AppointmentEntity) null));
        assertTrue(service.teachingPending(10).isEmpty());
    }

    @Test
    @DisplayName("teachingPending：toVO 完整回填 startTime/finishTime/finishSource/label/提醒字段与老师学生科目名")
    void teachingPendingToVoFullMapping() {
        AppointmentEntity o = teachingOrder(LocalDateTime.now().minusDays(8), LocalDateTime.now().minusDays(9));
        o.setFinishSource("timeout");
        when(appointmentMapper.selectTeachingTimeoutBefore(any(), anyInt())).thenReturn(List.of(o));

        UserEntity stu = new UserEntity();
        stu.setRealName("张学生");
        UserEntity tut = new UserEntity();
        tut.setRealName("王老师");
        SubjectEntity sub = new SubjectEntity();
        sub.setName("数学");
        when(userMapper.selectById(STUDENT_ID)).thenReturn(stu);
        when(userMapper.selectById(TUTOR_ID)).thenReturn(tut);
        when(subjectMapper.selectById(1L)).thenReturn(sub);

        List<OrderVO> list = service.teachingPending(200);
        assertEquals(1, list.size());
        OrderVO vo = list.get(0);
        assertEquals(ORDER_ID, vo.getId());
        assertEquals(ORDER_NO, vo.getOrderNo());
        assertEquals("张学生", vo.getStudentName());
        assertEquals("王老师", vo.getTutorName());
        assertEquals("数学", vo.getSubjectName());
        assertEquals(LocalDate.of(2026, 12, 18), vo.getAppointDate());
        assertEquals("09:00-11:00", vo.getTimeSlot());
        assertEquals(Integer.valueOf(2), vo.getStatus());
        assertEquals("授课中", vo.getStatusName());
        assertEquals(o.getStartTime(), vo.getStartTime());
        assertEquals(o.getFinishTime(), vo.getFinishTime());
        assertEquals("timeout", vo.getFinishSource());
        assertEquals("系统超时自动确认", vo.getFinishSourceLabel());
        assertEquals(Integer.valueOf(2), vo.getFinishRemindCount());
        assertEquals(o.getFinishLastRemindTime(), vo.getFinishLastRemindTime());
    }

    @Test
    @DisplayName("teachingPending：toVO 所有 null 分支安全（null id / mapper 查不到 / status null / 未知 finishSource）")
    void teachingPendingToVoNullBranches() {
        // 场景 A：所有外键 id 为 null、status 为 null
        AppointmentEntity a = teachingOrder(null, null);
        a.setStudentId(null);
        a.setTutorId(null);
        a.setSubjectId(null);
        a.setStatus(null);
        a.setFinishSource("admin");

        // 场景 B：外键非 null 但查不到实体、finishSource 未知
        AppointmentEntity b = teachingOrder(LocalDateTime.now().minusDays(9), LocalDateTime.now().minusDays(10));
        b.setFinishSource("mystery");

        when(appointmentMapper.selectTeachingTimeoutBefore(any(), anyInt())).thenReturn(List.of(a, b));
        when(userMapper.selectById(STUDENT_ID)).thenReturn(null);
        when(userMapper.selectById(TUTOR_ID)).thenReturn(null);
        when(subjectMapper.selectById(1L)).thenReturn(null);

        List<OrderVO> list = service.teachingPending(200);
        assertEquals(2, list.size());
        OrderVO va = list.get(0);
        assertNull(va.getStudentName());
        assertNull(va.getTutorName());
        assertNull(va.getSubjectName());
        assertNull(va.getStatusName());
        assertNull(va.getStartTime());
        assertEquals("管理员代确认", va.getFinishSourceLabel());
        verify(userMapper, times(2)).selectById(anyLong()); // 只有 b 触发两次查询，a 不触发

        OrderVO vb = list.get(1);
        assertNull(vb.getStudentName());
        assertNull(vb.getTutorName());
        assertNull(vb.getSubjectName());
        assertNull(vb.getFinishSourceLabel()); // 未知 finishSource 返回 null
    }

    // ==================== finishTeachingByAdmin ====================

    @Test
    @DisplayName("代确认：公开两参入口可用，start_time 满 intervention-after 后 CAS 成功写 admin，信用+1/清缓存/通知双方各一次")
    void adminFinishPublicMethodSuccess() {
        AppointmentEntity o = teachingOrder(LocalDateTime.now().minusDays(8), LocalDateTime.now().minusDays(9));
        when(appointmentMapper.selectById(ORDER_ID)).thenReturn(o);
        when(appointmentMapper.finishTeachingIfAdmin(eq(ORDER_ID), any())).thenReturn(1);

        service.finishTeachingByAdmin(ORDER_ID, ADMIN_ID);

        ArgumentCaptor<LocalDateTime> nowCap = ArgumentCaptor.forClass(LocalDateTime.class);
        verify(appointmentMapper, times(1)).finishTeachingIfAdmin(eq(ORDER_ID), nowCap.capture());
        assertNotNull(nowCap.getValue());
        verify(governanceService, times(1)).onOrderFinished(TUTOR_ID);
        verify(cacheEvictor, times(1)).evictDashboard(TUTOR_ID);

        ArgumentCaptor<String> stuCap = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<String> tutCap = ArgumentCaptor.forClass(String.class);
        verify(messageService, times(1)).send(eq(0L), eq(STUDENT_ID), eq(3), stuCap.capture());
        verify(messageService, times(1)).send(eq(0L), eq(TUTOR_ID), eq(3), tutCap.capture());
        assertTrue(stuCap.getValue().contains("订单号：" + ORDER_NO));
        assertTrue(stuCap.getValue().contains("管理员代确认完成"));
        assertTrue(stuCap.getValue().contains("评价"));
        assertTrue(stuCap.getValue().contains("申诉") || stuCap.getValue().contains("联系管理员"));
        assertTrue(tutCap.getValue().contains("订单号：" + ORDER_NO));
        assertTrue(tutCap.getValue().contains("管理员代确认"));
        // 不释放候补、不记违规：governanceService 仅有 onOrderFinished 一次调用
        verify(governanceService, times(1)).onOrderFinished(anyLong());
        org.mockito.Mockito.verifyNoMoreInteractions(governanceService);
    }

    @Test
    @DisplayName("代确认：订单不存在（含 id=null）→ 404，不做任何写操作")
    void adminFinishNotFound404() {
        when(appointmentMapper.selectById(999L)).thenReturn(null);
        BizException e1 = assertThrows(BizException.class, () -> service.finishTeachingByAdmin(999L, ADMIN_ID));
        assertEquals(404, e1.getCode());

        BizException e2 = assertThrows(BizException.class, () -> service.finishTeachingByAdmin(null, ADMIN_ID));
        assertEquals(404, e2.getCode());
        verify(appointmentMapper, never()).finishTeachingIfAdmin(any(), any());
        verifyNoInteractions(governanceService, cacheEvictor, messageService);
    }

    @Test
    @DisplayName("代确认：状态非 2 拒绝（已完成给专属文案、其他状态给明确提示、null 状态安全）")
    void adminFinishNonTeachingRejected() {
        AppointmentEntity finished = teachingOrder(LocalDateTime.now().minusDays(8), LocalDateTime.now().minusDays(9));
        finished.setStatus(3);
        when(appointmentMapper.selectById(ORDER_ID)).thenReturn(finished);
        BizException eFinished = assertThrows(BizException.class,
                () -> service.finishTeachingByAdmin(ORDER_ID, ADMIN_ID));
        assertEquals(400, eFinished.getCode());
        assertTrue(eFinished.getMessage().contains("已完成"));

        finished.setStatus(1);
        BizException eBooked = assertThrows(BizException.class,
                () -> service.finishTeachingByAdmin(ORDER_ID, ADMIN_ID));
        assertEquals(400, eBooked.getCode());
        assertTrue(eBooked.getMessage().contains("仅授课中"));

        finished.setStatus(0);
        assertEquals(400, assertThrows(BizException.class,
                () -> service.finishTeachingByAdmin(ORDER_ID, ADMIN_ID)).getCode());

        finished.setStatus(null);
        assertEquals(400, assertThrows(BizException.class,
                () -> service.finishTeachingByAdmin(ORDER_ID, ADMIN_ID)).getCode());

        verify(appointmentMapper, never()).finishTeachingIfAdmin(any(), any());
        verifyNoInteractions(governanceService, cacheEvictor, messageService);
    }

    @Test
    @DisplayName("代确认：start_time/create_time 全空返回 400 安全提示，不执行 CAS")
    void adminFinishNullTimesRejected() {
        AppointmentEntity o = teachingOrder(null, null);
        when(appointmentMapper.selectById(ORDER_ID)).thenReturn(o);
        BizException e = assertThrows(BizException.class,
                () -> service.finishTeachingByAdmin(ORDER_ID, ADMIN_ID, LocalDateTime.now()));
        assertEquals(400, e.getCode());
        assertTrue(e.getMessage().contains("开始授课时间"));
        verify(appointmentMapper, never()).finishTeachingIfAdmin(any(), any());
    }

    @Test
    @DisplayName("代确认阈值精确边界：start_time 满 intervention-after 恰好允许、早 1 秒 400、晚 1 秒允许；start_time null 回退 create_time")
    void adminFinishThresholdBoundaryAndFallback() {
        LocalDateTime now = LocalDateTime.of(2026, 12, 26, 12, 0, 0);
        LocalDateTime start = now.minus(props.getInterventionAfter()); // 恰好满 7 天
        AppointmentEntity o = teachingOrder(start, start.minusDays(1));
        when(appointmentMapper.selectById(ORDER_ID)).thenReturn(o);
        when(appointmentMapper.finishTeachingIfAdmin(eq(ORDER_ID), any())).thenReturn(1);

        // 早 1 秒：400 尚未达到介入时限
        BizException early = assertThrows(BizException.class,
                () -> service.finishTeachingByAdmin(ORDER_ID, ADMIN_ID, now.minusSeconds(1)));
        assertEquals(400, early.getCode());
        assertTrue(early.getMessage().contains("尚未达到管理员介入时限"));
        verify(appointmentMapper, never()).finishTeachingIfAdmin(any(), any());

        // 恰好满：成功，CAS 时间参数就是传入的 now
        service.finishTeachingByAdmin(ORDER_ID, ADMIN_ID, now);
        verify(appointmentMapper, times(1)).finishTeachingIfAdmin(ORDER_ID, now);

        // 晚 1 秒：同样允许
        service.finishTeachingByAdmin(ORDER_ID, ADMIN_ID, now.plusSeconds(1));
        verify(appointmentMapper, times(1)).finishTeachingIfAdmin(ORDER_ID, now.plusSeconds(1));

        // start_time 为 null 时按 create_time 判断（create_time 满 7 天 -> 允许；不足 7 天 -> 400）
        AppointmentEntity fallback = teachingOrder(null, now.minus(props.getInterventionAfter()).minusSeconds(5));
        when(appointmentMapper.selectById(ORDER_ID)).thenReturn(fallback);
        service.finishTeachingByAdmin(ORDER_ID, ADMIN_ID, now);
        assertEquals(400, assertThrows(BizException.class,
                () -> service.finishTeachingByAdmin(ORDER_ID, ADMIN_ID, now.minusSeconds(6))).getCode());
    }

    @Test
    @DisplayName("代确认：CAS 返回 0（并发已完成）抛 400，不加分不重复发消息；随后查询已变为 status=3 也拒绝")
    void adminFinishConcurrentDuplicateNotDoubleCredited() {
        LocalDateTime now = LocalDateTime.of(2026, 12, 26, 12, 0, 0);
        AppointmentEntity o = teachingOrder(now.minusDays(8), now.minusDays(9));
        when(appointmentMapper.selectById(ORDER_ID)).thenReturn(o);
        // 第一次并发只有一个 CAS 成功，第二个返回 0
        when(appointmentMapper.finishTeachingIfAdmin(eq(ORDER_ID), any()))
                .thenReturn(1)
                .thenReturn(0);

        service.finishTeachingByAdmin(ORDER_ID, ADMIN_ID, now);
        BizException second = assertThrows(BizException.class,
                () -> service.finishTeachingByAdmin(ORDER_ID, ADMIN_ID, now));
        assertEquals(400, second.getCode());
        assertTrue(second.getMessage().contains("订单状态已变化"));

        // 再模拟数据库已是 status=3 后的第三次调用
        o.setStatus(3);
        assertThrows(BizException.class, () -> service.finishTeachingByAdmin(ORDER_ID, ADMIN_ID, now));

        verify(governanceService, times(1)).onOrderFinished(TUTOR_ID);
        verify(cacheEvictor, times(1)).evictDashboard(TUTOR_ID);
        verify(messageService, times(2)).send(anyLong(), anyLong(), anyInt(), anyString());
    }
}
