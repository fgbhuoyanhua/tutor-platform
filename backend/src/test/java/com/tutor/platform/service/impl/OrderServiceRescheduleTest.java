package com.tutor.platform.service.impl;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.tutor.platform.common.BizException;
import com.tutor.platform.common.CacheEvictor;
import com.tutor.platform.entity.AppointmentEntity;
import com.tutor.platform.entity.RescheduleEntity;
import com.tutor.platform.mapper.AppointmentMapper;
import com.tutor.platform.mapper.RescheduleMapper;
import com.tutor.platform.mapper.SubjectMapper;
import com.tutor.platform.mapper.TutorMapper;
import com.tutor.platform.mapper.UserMapper;
import com.tutor.platform.service.GovernanceService;
import com.tutor.platform.service.MessageService;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.time.LocalDate;
import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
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
 * 调课三方法单元测试：学生申请、老师同意、老师拒绝。
 *
 * <p>本类故意手工 new OrderServiceImpl + Mockito，不启动 Spring；只验证 Service 分支逻辑，
 * 数据库唯一索引和跨老师学生冲突另见 2026-12-06 的只读/临时事务核查报告。
 */
class OrderServiceRescheduleTest {

    private AppointmentMapper appointmentMapper;
    private RescheduleMapper rescheduleMapper;
    private MessageService messageService;
    private CacheEvictor cacheEvictor;
    private com.tutor.platform.mapper.UserMapper userMapper;
    private TutorMapper tutorMapper;
    private com.tutor.platform.service.TutorAvailabilityService tutorAvailabilityService;
    private OrderServiceImpl orderService;

    private static final Long ORDER_ID = 1L;
    private static final Long STUDENT_ID = 10L;
    private static final Long TUTOR_ID = 2L;
    private static final LocalDate OLD_DATE = LocalDate.of(2027, 1, 10);
    private static final String OLD_SLOT = "09:00-11:00";
    private static final LocalDate NEW_DATE = java.time.LocalDate.now(com.tutor.platform.common.BookingRules.ZONE).plusDays(10);
    private static final String NEW_DATE_STR = NEW_DATE.toString();
    private static final String NEW_SLOT = "13:00-15:00";

    @BeforeAll
    static void initMybatisPlusLambdaCache() {
        // 纯 Mockito 测试里构造 LambdaQueryWrapper 需要实体元数据，否则报 can not find lambda cache
        TableInfoHelper.initTableInfo(
                new MapperBuilderAssistant(new MybatisConfiguration(), ""),
                RescheduleEntity.class);
    }

    @BeforeEach
    void setUp() {
        appointmentMapper = mock(AppointmentMapper.class);
        rescheduleMapper = mock(RescheduleMapper.class);
        messageService = mock(MessageService.class);
        cacheEvictor = mock(CacheEvictor.class);
        userMapper = mock(com.tutor.platform.mapper.UserMapper.class);
        tutorMapper = mock(TutorMapper.class);
        tutorAvailabilityService = mock(com.tutor.platform.service.TutorAvailabilityService.class);
        // 默认目标时段可授课；不可授课分支由专门用例覆盖
        org.mockito.Mockito.lenient().when(
                tutorAvailabilityService.isAvailable(anyLong(), any(LocalDate.class), anyString())).thenReturn(true);
        orderService = new OrderServiceImpl(
                appointmentMapper,
                tutorMapper,
                userMapper,
                mock(SubjectMapper.class),
                messageService,
                rescheduleMapper,
                mock(StringRedisTemplate.class),
                new ObjectMapper(),
                cacheEvictor,
                mock(GovernanceService.class),
                mock(com.tutor.platform.service.WaitlistService.class),
                tutorAvailabilityService);
    }

    private AppointmentEntity order(int status) {
        AppointmentEntity o = new AppointmentEntity();
        o.setId(ORDER_ID);
        o.setOrderNo("T20261206000001");
        o.setStudentId(STUDENT_ID);
        o.setTutorId(TUTOR_ID);
        o.setSubjectId(1L);
        o.setAppointDate(OLD_DATE);
        o.setTimeSlot(OLD_SLOT);
        o.setStatus(status);
        o.setCreateTime(LocalDateTime.of(2026, 12, 1, 10, 0));
        return o;
    }

    private RescheduleEntity pending() {
        RescheduleEntity r = new RescheduleEntity();
        r.setId(5L);
        r.setOrderId(ORDER_ID);
        r.setStudentId(STUDENT_ID);
        r.setOldDate(OLD_DATE);
        r.setOldSlot(OLD_SLOT);
        r.setNewDate(NEW_DATE);
        r.setNewSlot(NEW_SLOT);
        r.setStatus(0);
        r.setCreateTime(LocalDateTime.of(2026, 12, 6, 9, 0));
        return r;
    }

    private BizException assertBiz(String expected, Runnable action) {
        BizException e = assertThrows(BizException.class, action::run);
        assertEquals(expected, e.getMessage());
        return e;
    }

    @Test
    @DisplayName("学生申请调课：订单不存在 → 订单不存在或无权操作")
    void requestRejectsMissingOrder() {
        assertBiz("订单不存在或无权操作",
                () -> orderService.rescheduleRequest(ORDER_ID, STUDENT_ID, NEW_DATE_STR, NEW_SLOT));
    }

    @Test
    @DisplayName("学生申请调课：订单不属于该学生 → 订单不存在或无权操作")
    void requestRejectsOtherStudentsOrder() {
        AppointmentEntity o = order(1);
        o.setStudentId(11L);
        when(appointmentMapper.selectById(ORDER_ID)).thenReturn(o);

        assertBiz("订单不存在或无权操作",
                () -> orderService.rescheduleRequest(ORDER_ID, STUDENT_ID, NEW_DATE_STR, NEW_SLOT));
    }

    @Test
    @DisplayName("学生申请调课：订单不是已预约(1) → 仅已预约的订单可申请调课")
    void requestRejectsNonConfirmedOrder() {
        when(appointmentMapper.selectById(ORDER_ID)).thenReturn(order(0));

        assertBiz("仅已预约的订单可申请调课",
                () -> orderService.rescheduleRequest(ORDER_ID, STUDENT_ID, NEW_DATE_STR, NEW_SLOT));
    }

    @Test
    @DisplayName("学生申请调课：日期格式非法（斜杠） → 调课日期不合法")
    void requestRejectsInvalidDateFormat() {
        when(appointmentMapper.selectById(ORDER_ID)).thenReturn(order(1));

        assertBiz("调课日期不合法，不能早于今天",
                () -> orderService.rescheduleRequest(ORDER_ID, STUDENT_ID, "2026/12/10", NEW_SLOT));
    }

    @Test
    @DisplayName("学生申请调课：日期早于今天 → 调课日期不合法")
    void requestRejectsPastDate() {
        when(appointmentMapper.selectById(ORDER_ID)).thenReturn(order(1));
        String yesterday = LocalDate.now().minusDays(1).toString();

        assertBiz("调课日期不合法，不能早于今天",
                () -> orderService.rescheduleRequest(ORDER_ID, STUDENT_ID, yesterday, NEW_SLOT));
    }

    @Test
    @DisplayName("学生申请调课：时段格式非法（8:00） → 时间段格式不合法")
    void requestRejectsInvalidSlotFormat() {
        when(appointmentMapper.selectById(ORDER_ID)).thenReturn(order(1));

        assertBiz("时间段格式不合法",
                () -> orderService.rescheduleRequest(ORDER_ID, STUDENT_ID, NEW_DATE_STR, "8:00-10:00"));
    }

    @Test
    @DisplayName("学生申请调课：新时间与原时间完全相同 → 拒绝无意义调课")
    void requestRejectsSameTimeAsOriginal() {
        when(appointmentMapper.selectById(ORDER_ID)).thenReturn(order(1));

        assertBiz("新时间与原上课时间相同，无需申请调课",
                () -> orderService.rescheduleRequest(ORDER_ID, STUDENT_ID, OLD_DATE.toString(), OLD_SLOT));

        verify(rescheduleMapper, never()).insert(any(RescheduleEntity.class));
    }

    @Test
    @DisplayName("学生申请调课：目标时段老师不可授课 → 400 且不写调课申请、不发消息")
    void requestRejectsTutorUnavailableSlot() {
        when(appointmentMapper.selectById(ORDER_ID)).thenReturn(order(1));
        when(tutorAvailabilityService.isAvailable(TUTOR_ID, NEW_DATE, NEW_SLOT)).thenReturn(false);

        BizException e = assertBiz("老师在该时段不可授课，请选择其他时间",
                () -> orderService.rescheduleRequest(ORDER_ID, STUDENT_ID, NEW_DATE_STR, NEW_SLOT));

        assertEquals(400, e.getCode());
        verify(tutorAvailabilityService).isAvailable(TUTOR_ID, NEW_DATE, NEW_SLOT);
        verify(appointmentMapper, never()).countConflict(anyLong(), any(), anyString());
        verify(rescheduleMapper, never()).insert(any(RescheduleEntity.class));
        verify(messageService, never()).send(anyLong(), anyLong(), anyInt(), anyString());
    }

    @Test
    @DisplayName("学生申请调课：目标时段老师已被占用 → 申请时即拒绝")
    void requestRejectsTutorOccupiedSlot() {
        when(appointmentMapper.selectById(ORDER_ID)).thenReturn(order(1));
        when(appointmentMapper.countConflict(TUTOR_ID, NEW_DATE, NEW_SLOT)).thenReturn(1L);

        assertBiz("新时段已被其他预约占用，请选择其他时间",
                () -> orderService.rescheduleRequest(ORDER_ID, STUDENT_ID, NEW_DATE_STR, NEW_SLOT));

        verify(rescheduleMapper, never()).insert(any(RescheduleEntity.class));
    }

    @Test
    @DisplayName("学生申请调课：目标时段学生自己已有其他课 → 申请时即拒绝")
    void requestRejectsStudentOccupiedSlot() {
        when(appointmentMapper.selectById(ORDER_ID)).thenReturn(order(1));
        when(appointmentMapper.countConflict(TUTOR_ID, NEW_DATE, NEW_SLOT)).thenReturn(0L);
        when(appointmentMapper.countStudentConflict(STUDENT_ID, NEW_DATE, NEW_SLOT, ORDER_ID)).thenReturn(1L);

        assertBiz("你在这个时段已有其他课程，请选择其他时间",
                () -> orderService.rescheduleRequest(ORDER_ID, STUDENT_ID, NEW_DATE_STR, NEW_SLOT));

        verify(rescheduleMapper, never()).insert(any(RescheduleEntity.class));
    }

    @Test
    @DisplayName("老师开始授课：订单有待处理调课申请 → 先处理调课再开始")
    void startRejectsWhenPendingRescheduleExists() {
        when(appointmentMapper.selectById(ORDER_ID)).thenReturn(order(1));
        when(rescheduleMapper.selectCount(any())).thenReturn(1L);

        assertBiz("该订单有待处理的调课申请，请先同意或拒绝后再开始授课",
                () -> orderService.start(ORDER_ID, TUTOR_ID));

        verify(appointmentMapper, never()).updateStatusIf(anyLong(), anyInt(), anyInt(), anyLong());
    }

    @Test
    @DisplayName("学生申请调课：已有待处理申请 → 拒绝重复提交且不发消息")
    void requestRejectsWhenPendingExists() {
        when(appointmentMapper.selectById(ORDER_ID)).thenReturn(order(1));
        when(rescheduleMapper.selectCount(any())).thenReturn(1L);

        assertBiz("已有待处理的调课申请，请等待老师回复",
                () -> orderService.rescheduleRequest(ORDER_ID, STUDENT_ID, NEW_DATE_STR, NEW_SLOT));

        verify(rescheduleMapper, never()).insert(any(RescheduleEntity.class));
        verify(messageService, never()).send(anyLong(), anyLong(), anyInt(), anyString());
    }

    @Test
    @DisplayName("学生申请调课：正常申请 → insert 一次并向老师发一条消息")
    void requestSuccessInsertsAndNotifiesTutor() {
        when(appointmentMapper.selectById(ORDER_ID)).thenReturn(order(1));
        when(rescheduleMapper.selectCount(any())).thenReturn(0L);

        orderService.rescheduleRequest(ORDER_ID, STUDENT_ID, NEW_DATE_STR, NEW_SLOT);

        verify(rescheduleMapper, times(1)).insert(any(RescheduleEntity.class));
        verify(messageService, times(1)).send(
                eq(STUDENT_ID), eq(TUTOR_ID), eq(2), contains("学生申请调课"));
    }

    @Test
    @DisplayName("学生申请调课：insert 实体的新旧日期/时段取值正确")
    void requestSuccessCopiesOldAndNewValues() {
        AppointmentEntity o = order(1);
        when(appointmentMapper.selectById(ORDER_ID)).thenReturn(o);
        when(rescheduleMapper.selectCount(any())).thenReturn(0L);

        orderService.rescheduleRequest(ORDER_ID, STUDENT_ID, NEW_DATE_STR, NEW_SLOT);

        ArgumentCaptor<RescheduleEntity> captor = ArgumentCaptor.forClass(RescheduleEntity.class);
        verify(rescheduleMapper).insert(captor.capture());
        RescheduleEntity saved = captor.getValue();
        assertEquals(ORDER_ID, saved.getOrderId());
        assertEquals(STUDENT_ID, saved.getStudentId());
        assertEquals(o.getAppointDate(), saved.getOldDate());
        assertEquals(o.getTimeSlot(), saved.getOldSlot());
        assertEquals(NEW_DATE, saved.getNewDate());
        assertEquals(NEW_SLOT, saved.getNewSlot());
        assertEquals(0, saved.getStatus());
    }

    @Test
    @DisplayName("老师同意调课：订单不存在或不属于该老师 → 订单不存在或无权操作")
    void acceptRejectsMissingOrOtherTutorsOrder() {
        assertBiz("订单不存在或无权操作",
                () -> orderService.rescheduleAccept(ORDER_ID, TUTOR_ID));

        AppointmentEntity other = order(1);
        other.setTutorId(3L);
        when(appointmentMapper.selectById(ORDER_ID)).thenReturn(other);

        assertBiz("订单不存在或无权操作",
                () -> orderService.rescheduleAccept(ORDER_ID, TUTOR_ID));
    }

    @Test
    @DisplayName("老师同意调课：没有待处理申请 → 没有待处理的调课申请")
    void acceptRejectsWithoutPendingRequest() {
        when(appointmentMapper.selectById(ORDER_ID)).thenReturn(order(1));
        when(rescheduleMapper.selectOne(any())).thenReturn(null);

        assertBiz("没有待处理的调课申请",
                () -> orderService.rescheduleAccept(ORDER_ID, TUTOR_ID));
    }

    @Test
    @DisplayName("老师同意调课：新时段与老师已有订单冲突 → 新时段已被其他预约占用")
    void acceptRejectsTutorSlotConflict() {
        AppointmentEntity o = order(1);
        RescheduleEntity r = pending();
        when(appointmentMapper.selectById(ORDER_ID)).thenReturn(o);
        when(rescheduleMapper.selectOne(any())).thenReturn(r);
        when(appointmentMapper.countConflict(TUTOR_ID, r.getNewDate(), r.getNewSlot())).thenReturn(1L);

        assertBiz("新时段已被其他预约占用，请与学生协商其他时间",
                () -> orderService.rescheduleAccept(ORDER_ID, TUTOR_ID));

        verify(appointmentMapper, never()).updateById(any(AppointmentEntity.class));
        verify(rescheduleMapper, never()).updateById(any(RescheduleEntity.class));
        verify(messageService, never()).send(anyLong(), anyLong(), anyInt(), anyString());
    }

    @Test
    @DisplayName("老师同意调课：学生目标时段已有其他课程 → 拒绝且不改订单、不发消息")
    void acceptRejectsStudentSlotConflict() {
        AppointmentEntity o = order(1);
        RescheduleEntity r = pending();
        when(appointmentMapper.selectById(ORDER_ID)).thenReturn(o);
        when(rescheduleMapper.selectOne(any())).thenReturn(r);
        when(appointmentMapper.countConflict(TUTOR_ID, r.getNewDate(), r.getNewSlot())).thenReturn(0L);
        when(appointmentMapper.countStudentConflict(
                STUDENT_ID, r.getNewDate(), r.getNewSlot(), ORDER_ID)).thenReturn(1L);

        assertBiz("你在这个时段已有其他课程，请选择其他时间",
                () -> orderService.rescheduleAccept(ORDER_ID, TUTOR_ID));

        verify(appointmentMapper, never()).updateById(any(AppointmentEntity.class));
        verify(rescheduleMapper, never()).updateById(any(RescheduleEntity.class));
        verify(messageService, never()).send(anyLong(), anyLong(), anyInt(), anyString());
    }

    @Test
    @DisplayName("老师同意调课：目标时段申请后已不可授课 → 409 拒绝，不CAS/不改订单/不发消息/不清缓存")
    void acceptRejectsTutorUnavailableSlot() {
        AppointmentEntity o = order(1);
        RescheduleEntity r = pending();
        when(appointmentMapper.selectById(ORDER_ID)).thenReturn(o);
        when(rescheduleMapper.selectOne(any())).thenReturn(r);
        when(tutorAvailabilityService.isAvailable(TUTOR_ID, r.getNewDate(), r.getNewSlot())).thenReturn(false);

        BizException e = assertBiz("老师在该时段已不可授课，请驳回并与学生重新协商",
                () -> orderService.rescheduleAccept(ORDER_ID, TUTOR_ID));

        assertEquals(409, e.getCode());
        verify(tutorAvailabilityService).isAvailable(TUTOR_ID, r.getNewDate(), r.getNewSlot());
        verify(rescheduleMapper, never()).handleIfPending(anyLong(), anyInt(), any(), any());
        verify(rescheduleMapper, never()).updateById(any(RescheduleEntity.class));
        verify(appointmentMapper, never()).updateById(any(AppointmentEntity.class));
        verify(messageService, never()).send(anyLong(), anyLong(), anyInt(), anyString());
        verify(cacheEvictor, never()).evictDashboard(anyLong());
        assertEquals(OLD_DATE, o.getAppointDate());
        assertEquals(OLD_SLOT, o.getTimeSlot());
        assertEquals(0, r.getStatus());
    }

    @Test
    @DisplayName("老师同意调课：正常同意 → 改订单时间、申请置1、发消息、清看板缓存")
    void acceptSuccessUpdatesOrderAndNotifiesStudent() {
        AppointmentEntity o = order(1);
        RescheduleEntity r = pending();
        when(appointmentMapper.selectById(ORDER_ID)).thenReturn(o);
        when(rescheduleMapper.selectOne(any())).thenReturn(r);
        when(appointmentMapper.countConflict(TUTOR_ID, r.getNewDate(), r.getNewSlot())).thenReturn(0L);
        when(appointmentMapper.countStudentConflict(
                STUDENT_ID, r.getNewDate(), r.getNewSlot(), ORDER_ID)).thenReturn(0L);
        when(rescheduleMapper.handleIfPending(anyLong(), anyInt(), any(), any())).thenReturn(1);

        orderService.rescheduleAccept(ORDER_ID, TUTOR_ID);

        assertEquals(r.getNewDate(), o.getAppointDate());
        assertEquals(r.getNewSlot(), o.getTimeSlot());
        assertEquals(1, r.getStatus());
        verify(appointmentMapper).countStudentConflict(
                STUDENT_ID, r.getNewDate(), r.getNewSlot(), ORDER_ID);
        verify(appointmentMapper).updateById(o);
        verify(rescheduleMapper).updateById(r);
        verify(messageService).send(
                eq(TUTOR_ID), eq(STUDENT_ID), eq(2), contains("已同意"));
        verify(cacheEvictor).evictDashboard(TUTOR_ID);
    }

    @Test
    @DisplayName("老师拒绝调课：没有待处理申请 → 没有待处理的调课申请")
    void rejectRejectsWithoutPendingRequest() {
        when(appointmentMapper.selectById(ORDER_ID)).thenReturn(order(1));
        when(rescheduleMapper.selectOne(any())).thenReturn(null);

        assertBiz("没有待处理的调课申请",
                () -> orderService.rescheduleReject(ORDER_ID, TUTOR_ID));
    }

    @Test
    @DisplayName("老师拒绝调课：正常拒绝 → 申请置2、发消息，订单时间保持不变")
    void rejectSuccessKeepsOrderTime() {
        AppointmentEntity o = order(1);
        RescheduleEntity r = pending();
        when(appointmentMapper.selectById(ORDER_ID)).thenReturn(o);
        when(rescheduleMapper.selectOne(any())).thenReturn(r);
        when(rescheduleMapper.handleIfPending(anyLong(), anyInt(), any(), any())).thenReturn(1);

        orderService.rescheduleReject(ORDER_ID, TUTOR_ID);

        assertEquals(2, r.getStatus());
        assertEquals(OLD_DATE, o.getAppointDate(), "拒绝调课不得改订单日期");
        assertEquals(OLD_SLOT, o.getTimeSlot(), "拒绝调课不得改订单时段");
        assertNotEquals(r.getNewDate(), o.getAppointDate());
        verify(appointmentMapper, never()).updateById(any(AppointmentEntity.class));
        verify(rescheduleMapper).updateById(r);
        verify(messageService).send(
                eq(TUTOR_ID), eq(STUDENT_ID), eq(2), contains("被老师拒绝"));
    }

    @Test
    @DisplayName("并发防重：申请调课先锁订单行，同意调课在学生/老师冲突校验前依次锁订单、学生、老师行")
    void rescheduleLocksOrderAndStudent() {
        AppointmentEntity o = order(1);
        RescheduleEntity r = pending();
        when(appointmentMapper.selectById(ORDER_ID)).thenReturn(o);
        when(rescheduleMapper.selectCount(any())).thenReturn(0L);
        when(rescheduleMapper.selectOne(any())).thenReturn(r);
        when(appointmentMapper.countConflict(TUTOR_ID, r.getNewDate(), r.getNewSlot())).thenReturn(0L);
        when(appointmentMapper.countStudentConflict(
                STUDENT_ID, r.getNewDate(), r.getNewSlot(), ORDER_ID)).thenReturn(0L);
        when(rescheduleMapper.handleIfPending(anyLong(), anyInt(), any(), any())).thenReturn(1);

        orderService.rescheduleRequest(ORDER_ID, STUDENT_ID, NEW_DATE_STR, NEW_SLOT);
        org.mockito.InOrder reqOrder = org.mockito.Mockito.inOrder(appointmentMapper);
        reqOrder.verify(appointmentMapper).lockById(ORDER_ID);
        reqOrder.verify(appointmentMapper).selectById(ORDER_ID);

        orderService.rescheduleAccept(ORDER_ID, TUTOR_ID);
        org.mockito.InOrder acceptOrder = org.mockito.Mockito.inOrder(appointmentMapper, userMapper, tutorMapper);
        acceptOrder.verify(appointmentMapper).lockById(ORDER_ID);
        acceptOrder.verify(userMapper).lockById(STUDENT_ID);
        acceptOrder.verify(tutorMapper).lockByUserId(TUTOR_ID);
        acceptOrder.verify(appointmentMapper).countStudentConflict(
                STUDENT_ID, r.getNewDate(), r.getNewSlot(), ORDER_ID);
    }

    @Test
    @DisplayName("调课拒绝理由：落库到申请并随消息送达学生")
    void rejectWithReasonPersistsAndNotifies() {
        AppointmentEntity o = order(1);
        RescheduleEntity r = pending();
        when(appointmentMapper.selectById(ORDER_ID)).thenReturn(o);
        when(rescheduleMapper.selectOne(any())).thenReturn(r);
        when(rescheduleMapper.handleIfPending(anyLong(), anyInt(), any(), any())).thenReturn(1);

        orderService.rescheduleReject(ORDER_ID, TUTOR_ID, "当天已有其他安排");

        assertEquals("当天已有其他安排", r.getRejectReason());
        verify(rescheduleMapper).handleIfPending(eq(r.getId()), eq(2), any(), eq("当天已有其他安排"));
        verify(messageService).send(eq(TUTOR_ID), eq(STUDENT_ID), eq(2), contains("拒绝原因：当天已有其他安排"));
    }

    @Test
    @DisplayName("调课拒绝理由超长：按 reject_reason varchar(255) 截断为 255 字，不再出现 256~300 字写库失败")
    void rejectWithOverlongReasonTruncatedTo255() {
        AppointmentEntity o = order(1);
        RescheduleEntity r = pending();
        when(appointmentMapper.selectById(ORDER_ID)).thenReturn(o);
        when(rescheduleMapper.selectOne(any())).thenReturn(r);
        when(rescheduleMapper.handleIfPending(anyLong(), anyInt(), any(), any())).thenReturn(1);
        String longReason = "甲".repeat(300);

        orderService.rescheduleReject(ORDER_ID, TUTOR_ID, longReason);

        assertEquals(255, r.getRejectReason().length());
        verify(rescheduleMapper).handleIfPending(eq(r.getId()), eq(2), any(), eq("甲".repeat(255)));
    }
}
