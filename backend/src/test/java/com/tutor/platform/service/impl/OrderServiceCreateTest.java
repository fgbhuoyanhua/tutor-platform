package com.tutor.platform.service.impl;

import com.tutor.platform.common.BizException;
import com.tutor.platform.common.CacheEvictor;
import com.tutor.platform.dto.AppointmentCreateDTO;
import com.tutor.platform.entity.AppointmentEntity;
import com.tutor.platform.entity.TutorEntity;
import com.tutor.platform.entity.UserEntity;
import com.tutor.platform.mapper.AppointmentMapper;
import com.tutor.platform.mapper.RescheduleMapper;
import com.tutor.platform.mapper.SubjectMapper;
import com.tutor.platform.mapper.TutorMapper;
import com.tutor.platform.mapper.UserMapper;
import com.tutor.platform.service.GovernanceService;
import com.tutor.platform.service.MessageService;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.math.BigDecimal;
import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 预约下单核心校验单元测试：家教状态、自我预约、时段冲突、并发唯一键冲突兜底。
 */
class OrderServiceCreateTest {

    private AppointmentMapper appointmentMapper;
    private TutorMapper tutorMapper;
    private UserMapper userMapper;
    private SubjectMapper subjectMapper;
    private MessageService messageService;
    private RescheduleMapper rescheduleMapper;
    private GovernanceService governanceService;
    private com.tutor.platform.service.WaitlistService waitlistService;
    private com.tutor.platform.service.TutorAvailabilityService tutorAvailabilityService;
    private OrderServiceImpl orderService;

    @BeforeEach
    void setUp() {
        appointmentMapper = mock(AppointmentMapper.class);
        tutorMapper = mock(TutorMapper.class);
        userMapper = mock(UserMapper.class);
        subjectMapper = mock(SubjectMapper.class);
        messageService = mock(MessageService.class);
        rescheduleMapper = mock(RescheduleMapper.class);
        governanceService = mock(GovernanceService.class);
        waitlistService = mock(com.tutor.platform.service.WaitlistService.class);
        tutorAvailabilityService = mock(com.tutor.platform.service.TutorAvailabilityService.class);
        // 默认老师可授课（未配置排班默认 true）；不可授课分支由专门用例覆盖
        org.mockito.Mockito.lenient().when(
                tutorAvailabilityService.isAvailable(anyLong(), any(LocalDate.class), anyString())).thenReturn(true);
        orderService = new OrderServiceImpl(
                appointmentMapper, tutorMapper, userMapper, subjectMapper,
                messageService, rescheduleMapper,
                mock(StringRedisTemplate.class), new ObjectMapper(),
                mock(CacheEvictor.class), governanceService, waitlistService,
                tutorAvailabilityService);
        // 默认老师账号正常：各用例只关心 tutor.status / 冲突等分支，
        // 需要验证账号异常的用例再覆盖 userMapper.selectById 的返回值
        when(userMapper.selectById(anyLong())).thenReturn(user(2L, 1));
    }

    private UserEntity user(long id, int status) {
        UserEntity u = new UserEntity();
        u.setId(id);
        u.setStatus(status);
        return u;
    }

    private TutorEntity tutor(long userId, Integer status) {
        TutorEntity t = new TutorEntity();
        t.setId(1L);
        t.setUserId(userId);
        t.setStatus(status);
        t.setPrice(new BigDecimal("120.00"));
        return t;
    }

    private AppointmentCreateDTO dto() {
        AppointmentCreateDTO d = new AppointmentCreateDTO();
        d.setTutorId(1L);
        d.setSubjectId(2L);
        d.setAppointDate(com.tutor.platform.common.BookingRules.today().plusDays(3));
        d.setTimeSlot("09:00-11:00");
        return d;
    }

    @Test
    @DisplayName("家教不存在或未上架：拒绝下单")
    void rejectWhenTutorNotAvailable() {
        when(tutorMapper.selectById(1L)).thenReturn(null);
        BizException e = assertThrows(BizException.class, () -> orderService.create(10L, dto()));
        assertEquals("家教信息不存在或未上架", e.getMessage());
    }

    @Test
    @DisplayName("家教状态为待审核（0）：拒绝下单")
    void rejectWhenTutorNotApproved() {
        when(tutorMapper.selectById(1L)).thenReturn(tutor(2L, 0));
        assertThrows(BizException.class, () -> orderService.create(10L, dto()));
    }

    @Test
    @DisplayName("家教状态为 null（脏数据）：拒绝下单并提示未上架，不抛 NPE")
    void rejectWhenTutorStatusNull() {
        when(tutorMapper.selectById(1L)).thenReturn(tutor(2L, null));
        BizException e = assertThrows(BizException.class, () -> orderService.create(10L, dto()));
        assertEquals("家教信息不存在或未上架", e.getMessage());
        verify(appointmentMapper, never()).insert(any(AppointmentEntity.class));
    }

    @Test
    @DisplayName("不能预约自己发布的家教")
    void rejectSelfBooking() {
        when(tutorMapper.selectById(1L)).thenReturn(tutor(10L, 1));
        BizException e = assertThrows(BizException.class, () -> orderService.create(10L, dto()));
        assertEquals("不能预约自己的家教信息", e.getMessage());
    }

    @Test
    @DisplayName("时段冲突：同一老师同期已有订单则拒绝")
    void rejectSlotConflict() {
        when(tutorMapper.selectById(1L)).thenReturn(tutor(2L, 1));
        when(appointmentMapper.countConflict(eq(2L), any(), eq("09:00-11:00"))).thenReturn(1L);
        BizException e = assertThrows(BizException.class, () -> orderService.create(10L, dto()));
        assertEquals("该时段已被预约，请选择其他时段", e.getMessage());
        verify(appointmentMapper, never()).insert(any(AppointmentEntity.class));
    }

    @Test
    @DisplayName("学生自身时段冲突：同一时段已有其他课程则拒绝")
    void rejectWhenStudentSlotConflict() {
        AppointmentCreateDTO d = dto();
        when(tutorMapper.selectById(1L)).thenReturn(tutor(2L, 1));
        when(appointmentMapper.countConflict(anyLong(), any(), anyString())).thenReturn(0L);
        when(appointmentMapper.countStudentConflict(
                eq(10L), eq(d.getAppointDate()), eq(d.getTimeSlot()), isNull())).thenReturn(1L);

        BizException e = assertThrows(BizException.class, () -> orderService.create(10L, d));

        assertEquals("你在这个时段已有其他课程，请选择其他时间", e.getMessage());
        assertEquals(400, e.getCode());
        verify(appointmentMapper, never()).insert(any(AppointmentEntity.class));
    }

    @Test
    @DisplayName("学生自身时段空闲：不同时段允许下单")
    void allowWhenStudentSlotFree() {
        AppointmentCreateDTO d = dto();
        when(tutorMapper.selectById(1L)).thenReturn(tutor(2L, 1));
        when(appointmentMapper.countConflict(anyLong(), any(), anyString())).thenReturn(0L);
        when(appointmentMapper.countStudentConflict(
                eq(10L), eq(d.getAppointDate()), eq(d.getTimeSlot()), isNull())).thenReturn(0L);

        orderService.create(10L, d);

        verify(appointmentMapper).countStudentConflict(
                eq(10L), eq(d.getAppointDate()), eq(d.getTimeSlot()), isNull());
        verify(appointmentMapper).insert(any(AppointmentEntity.class));
    }

    @Test
    @DisplayName("正常下单：写入订单并通知老师")
    void createSuccess() {
        when(tutorMapper.selectById(1L)).thenReturn(tutor(2L, 1));
        when(appointmentMapper.countConflict(anyLong(), any(), anyString())).thenReturn(0L);

        orderService.create(10L, dto());

        ArgumentCaptor<AppointmentEntity> captor = ArgumentCaptor.forClass(AppointmentEntity.class);
        verify(appointmentMapper).insert(captor.capture());
        AppointmentEntity saved = captor.getValue();

        assertEquals(10L, saved.getStudentId());
        assertEquals(2L, saved.getTutorId());
        assertEquals(2L, saved.getSubjectId());
        assertEquals(0, saved.getStatus(), "新订单应为待确认(0)");
        assertEquals(0, saved.getPayStatus());
        assertEquals(0, new BigDecimal("120.00").compareTo(saved.getTotalPrice()), "金额取家教资费");
        assertTrue(saved.getOrderNo().length() >= 14, "订单号应为时间戳+随机后缀");

        verify(messageService).send(eq(10L), eq(2L), any(Integer.class), anyString());
    }

    @Test
    @DisplayName("并发防重：下单先锁学生行再锁家教行，同学生并发请求串行化后由冲突校验拦住第二单")
    void createLocksStudentThenTutor() {
        when(tutorMapper.selectById(1L)).thenReturn(tutor(2L, 1));
        when(appointmentMapper.countConflict(anyLong(), any(), anyString())).thenReturn(0L);

        orderService.create(10L, dto());

        org.mockito.InOrder inOrder = inOrder(userMapper, tutorMapper);
        inOrder.verify(userMapper).lockById(10L);
        inOrder.verify(tutorMapper).lockById(1L);
    }

    @Test
    @DisplayName("信用分低于 60（D 级受限）：拒绝下单")
    void rejectWhenTutorCreditRestricted() {
        TutorEntity t = tutor(2L, 1);
        t.setCreditScore(55);
        when(tutorMapper.selectById(1L)).thenReturn(t);
        BizException e = assertThrows(BizException.class, () -> orderService.create(10L, dto()));
        assertTrue(e.getMessage().contains("信用分受限"), e.getMessage());
        assertEquals(403, e.getCode());
        verify(appointmentMapper, never()).insert(any(AppointmentEntity.class));
    }

    @Test
    @DisplayName("信用分刚好 60（C 级）：允许下单")
    void allowWhenTutorCreditAtThreshold() {
        TutorEntity t = tutor(2L, 1);
        t.setCreditScore(60);
        when(tutorMapper.selectById(1L)).thenReturn(t);
        when(appointmentMapper.countConflict(anyLong(), any(), anyString())).thenReturn(0L);
        orderService.create(10L, dto());
        verify(appointmentMapper).insert(any(AppointmentEntity.class));
    }

    @Test
    @DisplayName("老师账号被冻结/禁用（user.status=0）：即使家教信息未下架也拒绝下单")
    void rejectWhenTutorUserDisabled() {
        when(tutorMapper.selectById(1L)).thenReturn(tutor(2L, 1));
        when(userMapper.selectById(2L)).thenReturn(user(2L, 0));

        BizException e = assertThrows(BizException.class, () -> orderService.create(10L, dto()));

        assertEquals(400, e.getCode());
        assertEquals("该老师账号当前不可用，暂不可预约", e.getMessage());
        verify(appointmentMapper, never()).insert(any(AppointmentEntity.class));
    }

    @Test
    @DisplayName("老师账号不存在：同样拒绝下单，避免把订单挂到无效账号")
    void rejectWhenTutorUserMissing() {
        when(tutorMapper.selectById(1L)).thenReturn(tutor(2L, 1));
        when(userMapper.selectById(2L)).thenReturn(null);

        BizException e = assertThrows(BizException.class, () -> orderService.create(10L, dto()));

        assertEquals(400, e.getCode());
        assertEquals("该老师账号当前不可用，暂不可预约", e.getMessage());
    }

    @Test
    @DisplayName("教师可授课时间（二期）：不可授课时段拒绝下单400，不插入订单/不转化候补/不发通知")
    void rejectWhenTutorUnavailable() {
        AppointmentCreateDTO d = dto();
        when(tutorMapper.selectById(1L)).thenReturn(tutor(2L, 1));
        when(tutorAvailabilityService.isAvailable(2L, d.getAppointDate(), "09:00-11:00")).thenReturn(false);

        BizException e = assertThrows(BizException.class, () -> orderService.create(10L, d));

        assertEquals(400, e.getCode());
        assertEquals("老师在该时段不可授课，请选择其他时间", e.getMessage());
        // 使用老师 user.id（2L）而不是 tutor 表主键（1L）校验
        verify(tutorAvailabilityService).isAvailable(2L, d.getAppointDate(), "09:00-11:00");
        verify(appointmentMapper, never()).countConflict(anyLong(), any(), anyString());
        verify(appointmentMapper, never()).insert(any(AppointmentEntity.class));
        verify(waitlistService, never()).onOrderCreated(anyLong(), anyLong(), any(), anyString());
        verify(messageService, never()).send(anyLong(), anyLong(), anyInt(), anyString());
    }

    @Test
    @DisplayName("教师可授课时间（二期）：可用 true 时继续原下单流程并通知老师")
    void allowWhenTutorAvailable() {
        AppointmentCreateDTO d = dto();
        when(tutorMapper.selectById(1L)).thenReturn(tutor(2L, 1));
        when(tutorAvailabilityService.isAvailable(2L, d.getAppointDate(), "09:00-11:00")).thenReturn(true);
        when(appointmentMapper.countConflict(2L, d.getAppointDate(), "09:00-11:00")).thenReturn(0L);

        orderService.create(10L, d);

        verify(tutorAvailabilityService).isAvailable(2L, d.getAppointDate(), "09:00-11:00");
        verify(appointmentMapper).insert(any(AppointmentEntity.class));
        verify(messageService).send(eq(10L), eq(2L), eq(1), anyString());
    }

    @Test
    @DisplayName("并发时段冲突：唯一索引 uk_slot 冲突转友好提示")
    void handleUniqueSlotConflict() {
        when(tutorMapper.selectById(1L)).thenReturn(tutor(2L, 1));
        when(appointmentMapper.countConflict(anyLong(), any(), anyString())).thenReturn(0L);
        when(appointmentMapper.insert(any(AppointmentEntity.class)))
                .thenThrow(new DuplicateKeyException("Duplicate entry for key 'uk_slot'"));

        BizException e = assertThrows(BizException.class, () -> orderService.create(10L, dto()));
        assertEquals("该时段已被预约，请选择其他时间", e.getMessage());
    }

    /**
     * DEFECT-2 回归：修复后唯一索引改名为 uk_slot_active（生成列 active_flag），
     * 冲突提示逻辑必须同样识别新索引名，否则会误报「下单过于频繁」。
     */
    @Test
    @DisplayName("并发时段冲突：新唯一索引 uk_slot_active 冲突同样转友好提示")
    void handleUniqueSlotActiveConflict() {
        when(tutorMapper.selectById(1L)).thenReturn(tutor(2L, 1));
        when(appointmentMapper.countConflict(anyLong(), any(), anyString())).thenReturn(0L);
        when(appointmentMapper.insert(any(AppointmentEntity.class)))
                .thenThrow(new DuplicateKeyException(
                        "Duplicate entry '2-2026-10-26-08:00-10:00-1' for key 'appointment.uk_slot_active'"));

        BizException e = assertThrows(BizException.class, () -> orderService.create(10L, dto()));
        assertEquals("该时段已被预约，请选择其他时间", e.getMessage());
    }
}
