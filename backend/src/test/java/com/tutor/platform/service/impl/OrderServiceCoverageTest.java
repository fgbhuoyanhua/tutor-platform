package com.tutor.platform.service.impl;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.tutor.platform.common.BizException;
import com.tutor.platform.common.BookingRules;
import com.tutor.platform.common.CacheEvictor;
import com.tutor.platform.domain.OrderDomain;
import com.tutor.platform.dto.AppointmentCreateDTO;
import com.tutor.platform.entity.AppointmentEntity;
import com.tutor.platform.entity.RescheduleEntity;
import com.tutor.platform.entity.SubjectEntity;
import com.tutor.platform.entity.TutorEntity;
import com.tutor.platform.entity.UserEntity;
import com.tutor.platform.mapper.AppointmentMapper;
import com.tutor.platform.mapper.RescheduleMapper;
import com.tutor.platform.mapper.SubjectMapper;
import com.tutor.platform.mapper.TutorMapper;
import com.tutor.platform.mapper.UserMapper;
import com.tutor.platform.service.GovernanceService;
import com.tutor.platform.service.MessageService;
import com.tutor.platform.service.WaitlistService;
import com.tutor.platform.vo.IncomeVO;
import com.tutor.platform.vo.MyStudentVO;
import com.tutor.platform.vo.OrderVO;
import com.tutor.platform.vo.TutorDashboardVO;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * OrderServiceImpl 覆盖率补强：看板、我的学生、收入统计、管理端订单、筛选与状态流转分支。
 */
class OrderServiceCoverageTest {

    private AppointmentMapper appointmentMapper;
    private TutorMapper tutorMapper;
    private UserMapper userMapper;
    private SubjectMapper subjectMapper;
    private MessageService messageService;
    private RescheduleMapper rescheduleMapper;
    private StringRedisTemplate redisTemplate;
    private ValueOperations<String, String> valueOps;
    private CacheEvictor cacheEvictor;
    private GovernanceService governanceService;
    private WaitlistService waitlistService;
    private com.tutor.platform.service.TutorAvailabilityService tutorAvailabilityService;
    private ObjectMapper objectMapper;
    private OrderServiceImpl service;

    private static final Long ORDER_ID = 9L;
    private static final Long STUDENT_ID = 10L;
    private static final Long TUTOR_ID = 2L;
    private static final LocalDate OLD_DATE = LocalDate.of(2027, 1, 10);
    private static final String OLD_SLOT = "09:00-11:00";
    private static final LocalDate NEW_DATE = BookingRules.today().plusDays(10);
    private static final String NEW_SLOT = "13:00-15:00";

    @BeforeAll
    static void initLambdaCache() {
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), ""), AppointmentEntity.class);
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), ""), UserEntity.class);
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), ""), SubjectEntity.class);
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), ""), TutorEntity.class);
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), ""), RescheduleEntity.class);
    }

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        appointmentMapper = mock(AppointmentMapper.class);
        tutorMapper = mock(TutorMapper.class);
        userMapper = mock(UserMapper.class);
        subjectMapper = mock(SubjectMapper.class);
        messageService = mock(MessageService.class);
        rescheduleMapper = mock(RescheduleMapper.class);
        redisTemplate = mock(StringRedisTemplate.class);
        valueOps = mock(ValueOperations.class);
        cacheEvictor = mock(CacheEvictor.class);
        governanceService = mock(GovernanceService.class);
        waitlistService = mock(WaitlistService.class);
        tutorAvailabilityService = mock(com.tutor.platform.service.TutorAvailabilityService.class);
        org.mockito.Mockito.lenient().when(
                tutorAvailabilityService.isAvailable(anyLong(), any(LocalDate.class), anyString())).thenReturn(true);
        objectMapper = new ObjectMapper();
        when(redisTemplate.opsForValue()).thenReturn(valueOps);
        service = new OrderServiceImpl(appointmentMapper, tutorMapper, userMapper, subjectMapper,
                messageService, rescheduleMapper, redisTemplate, objectMapper,
                cacheEvictor, governanceService, waitlistService, tutorAvailabilityService);
    }

    // ==================== helpers ====================

    private UserEntity user(Long id, String realName, Integer status) {
        UserEntity u = new UserEntity();
        u.setId(id);
        u.setRealName(realName);
        u.setStatus(status);
        return u;
    }

    private SubjectEntity subject(Long id, String name) {
        SubjectEntity s = new SubjectEntity();
        s.setId(id);
        s.setName(name);
        return s;
    }

    private TutorEntity tutor(Long id, Long userId, Integer status) {
        TutorEntity t = new TutorEntity();
        t.setId(id);
        t.setUserId(userId);
        t.setStatus(status);
        t.setPrice(new BigDecimal("120.00"));
        return t;
    }

    private AppointmentEntity order(Long id, Integer status) {
        AppointmentEntity o = new AppointmentEntity();
        o.setId(id);
        o.setOrderNo("ORD" + id);
        o.setStudentId(STUDENT_ID);
        o.setTutorId(TUTOR_ID);
        o.setSubjectId(3L);
        o.setAppointDate(OLD_DATE);
        o.setTimeSlot(OLD_SLOT);
        o.setTotalPrice(new BigDecimal("120.00"));
        o.setStatus(status);
        o.setCreateTime(LocalDateTime.of(2026, 12, 20, 10, 0));
        return o;
    }

    private AppointmentEntity order(Long id, Long studentId, Long tutorId, Long subjectId,
                                    LocalDate date, String slot, String price, Integer status) {
        AppointmentEntity o = new AppointmentEntity();
        o.setId(id);
        o.setOrderNo("ORD" + id);
        o.setStudentId(studentId);
        o.setTutorId(tutorId);
        o.setSubjectId(subjectId);
        o.setAppointDate(date);
        o.setTimeSlot(slot);
        o.setTotalPrice(price == null ? null : new BigDecimal(price));
        o.setStatus(status);
        return o;
    }

    private AppointmentCreateDTO createDto() {
        AppointmentCreateDTO d = new AppointmentCreateDTO();
        d.setTutorId(1L);
        d.setSubjectId(2L);
        d.setAppointDate(BookingRules.today().plusDays(3));
        d.setTimeSlot("09:00-11:00");
        return d;
    }

    private RescheduleEntity reschedule(Long id, Long orderId, Integer status) {
        RescheduleEntity r = new RescheduleEntity();
        r.setId(id);
        r.setOrderId(orderId);
        r.setStudentId(STUDENT_ID);
        r.setStatus(status);
        r.setOldDate(OLD_DATE);
        r.setOldSlot(OLD_SLOT);
        r.setNewDate(NEW_DATE);
        r.setNewSlot(NEW_SLOT);
        r.setCreateTime(LocalDateTime.of(2026, 12, 20, 9, 0));
        r.setHandleTime(LocalDateTime.of(2026, 12, 20, 11, 0));
        r.setRejectReason("原因");
        return r;
    }

    private void stubEmptyPage() {
        when(appointmentMapper.selectPage(any(), any())).thenAnswer(inv -> new Page<AppointmentEntity>(1, 10));
    }

    private void stubPage(List<AppointmentEntity> records) {
        when(appointmentMapper.selectPage(any(), any())).thenAnswer(inv -> {
            Page<AppointmentEntity> pg = new Page<>(1, 10);
            pg.setRecords(new ArrayList<>(records));
            pg.setTotal(records.size());
            return pg;
        });
    }

    private Map<String, Object> map(Object... kv) {
        Map<String, Object> m = new HashMap<>();
        for (int i = 0; i < kv.length; i += 2) {
            m.put((String) kv[i], kv[i + 1]);
        }
        return m;
    }

    // ==================== create extra branches ====================

    @Test
    @DisplayName("create：null 内容/null 老师/超 30 天/非法时段校验分支")
    void createValidationBranches() {
        assertEquals(400, assertThrows(BizException.class, () -> service.create(STUDENT_ID, null)).getCode());

        AppointmentCreateDTO noTutor = createDto();
        noTutor.setTutorId(null);
        BizException e = assertThrows(BizException.class, () -> service.create(STUDENT_ID, noTutor));
        assertEquals("家教信息不存在或未上架", e.getMessage());
        verify(tutorMapper, never()).lockById(anyLong());
        verify(userMapper).lockById(STUDENT_ID);

        AppointmentCreateDTO tooFar = createDto();
        tooFar.setAppointDate(BookingRules.today().plusDays(BookingRules.MAX_ADVANCE_DAYS + 1));
        BizException e2 = assertThrows(BizException.class, () -> service.create(STUDENT_ID, tooFar));
        assertEquals(400, e2.getCode());
        assertTrue(e2.getMessage().contains("仅支持预约今天起 30 天内"));

        AppointmentCreateDTO badSlot = createDto();
        badSlot.setTimeSlot("08:00-10:00");
        BizException e3 = assertThrows(BizException.class, () -> service.create(STUDENT_ID, badSlot));
        assertEquals(400, e3.getCode());
        assertTrue(e3.getMessage().startsWith("时间段不合法"));
    }

    @Test
    @DisplayName("create：限制接单期内 400；老师账号状态 null 400")
    void createRestrictionAndNullUserStatus() {
        TutorEntity restricted = tutor(1L, TUTOR_ID, 1);
        restricted.setCreditScore(100);
        LocalDateTime until = LocalDateTime.now().plusDays(2).withSecond(0).withNano(0);
        restricted.setRestrictUntil(until);
        when(tutorMapper.selectById(1L)).thenReturn(restricted);
        BizException e = assertThrows(BizException.class, () -> service.create(STUDENT_ID, createDto()));
        assertEquals(400, e.getCode());
        assertTrue(e.getMessage().contains("老师因违规被限制接单至 "
                + until.format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"))));
        verify(appointmentMapper, never()).insert(any(AppointmentEntity.class));

        TutorEntity normal = tutor(1L, TUTOR_ID, 1);
        when(tutorMapper.selectById(1L)).thenReturn(normal);
        when(userMapper.selectById(TUTOR_ID)).thenReturn(user(TUTOR_ID, "王老师", null));
        BizException e2 = assertThrows(BizException.class, () -> service.create(STUDENT_ID, createDto()));
        assertEquals(400, e2.getCode());
        assertEquals("该老师账号当前不可用，暂不可预约", e2.getMessage());
        verify(appointmentMapper, never()).insert(any(AppointmentEntity.class));
    }

    @Test
    @DisplayName("create：限制期已过 + 信用分 null 按 100 + 候补标记异常不影响下单，通知并清看板")
    void createSuccessWithExpiredRestrictionNullCreditAndWaitlistFailure() {
        TutorEntity t = tutor(1L, TUTOR_ID, 1);
        t.setCreditScore(null);
        t.setRestrictUntil(LocalDateTime.now().minusDays(1));
        when(tutorMapper.selectById(1L)).thenReturn(t);
        when(userMapper.selectById(TUTOR_ID)).thenReturn(user(TUTOR_ID, "王老师", 1));
        when(appointmentMapper.countConflict(TUTOR_ID, createDto().getAppointDate(), "09:00-11:00")).thenReturn(0L);
        when(appointmentMapper.countStudentConflict(eq(STUDENT_ID), eq(createDto().getAppointDate()),
                eq("09:00-11:00"), isNull())).thenReturn(0L);
        when(appointmentMapper.insert(any(AppointmentEntity.class))).thenAnswer(inv -> {
            AppointmentEntity o = inv.getArgument(0);
            o.setId(88L);
            return 1;
        });
        doThrow(new RuntimeException("waitlist down")).when(waitlistService)
                .onOrderCreated(anyLong(), anyLong(), any(), anyString());

        Long id = service.create(STUDENT_ID, createDto());

        assertEquals(88L, id);
        verify(waitlistService).onOrderCreated(eq(STUDENT_ID), eq(TUTOR_ID),
                eq(createDto().getAppointDate()), eq("09:00-11:00"));
        ArgumentCaptor<AppointmentEntity> cap = ArgumentCaptor.forClass(AppointmentEntity.class);
        verify(appointmentMapper).insert(cap.capture());
        assertEquals(STUDENT_ID, cap.getValue().getStudentId());
        assertEquals(TUTOR_ID, cap.getValue().getTutorId());
        assertEquals(0, cap.getValue().getStatus());
        ArgumentCaptor<String> msg = ArgumentCaptor.forClass(String.class);
        verify(messageService).send(eq(STUDENT_ID), eq(TUTOR_ID), eq(1), msg.capture());
        assertTrue(msg.getValue().contains("您有新的预约订单，订单号：" + cap.getValue().getOrderNo()));
        verify(cacheEvictor).evictDashboard(TUTOR_ID);
    }

    @Test
    @DisplayName("create：首次非时段冲突换号重试成功")
    void createRetryOrderNoSuccess() {
        TutorEntity t = tutor(1L, TUTOR_ID, 1);
        t.setCreditScore(100);
        when(tutorMapper.selectById(1L)).thenReturn(t);
        when(userMapper.selectById(TUTOR_ID)).thenReturn(user(TUTOR_ID, "王老师", 1));
        when(appointmentMapper.countConflict(anyLong(), any(), anyString())).thenReturn(0L);
        when(appointmentMapper.insert(any(AppointmentEntity.class)))
                .thenThrow(new DuplicateKeyException("duplicate key order_no"))
                .thenAnswer(inv -> {
                    AppointmentEntity o = inv.getArgument(0);
                    o.setId(77L);
                    return 1;
                });

        Long id = service.create(STUDENT_ID, createDto());

        assertEquals(77L, id);
        verify(appointmentMapper, times(2)).insert(any(AppointmentEntity.class));
        verify(waitlistService).onOrderCreated(anyLong(), anyLong(), any(), anyString());
        verify(cacheEvictor).evictDashboard(TUTOR_ID);
    }

    @Test
    @DisplayName("create：重试仍撞时段唯一索引提示时段冲突；重试仍非时段冲突提示下单过于频繁")
    void createRetryFailureBranches() {
        TutorEntity t = tutor(1L, TUTOR_ID, 1);
        t.setCreditScore(100);
        when(tutorMapper.selectById(1L)).thenReturn(t);
        when(userMapper.selectById(TUTOR_ID)).thenReturn(user(TUTOR_ID, "王老师", 1));
        when(appointmentMapper.countConflict(anyLong(), any(), anyString())).thenReturn(0L);

        when(appointmentMapper.insert(any(AppointmentEntity.class)))
                .thenThrow(new DuplicateKeyException(null))
                .thenThrow(new DuplicateKeyException("duplicate for key 'uk_slot_active'"));
        BizException slot = assertThrows(BizException.class, () -> service.create(STUDENT_ID, createDto()));
        assertEquals("该时段已被预约，请选择其他时间", slot.getMessage());
        verify(appointmentMapper, times(2)).insert(any(AppointmentEntity.class));

        when(appointmentMapper.insert(any(AppointmentEntity.class)))
                .thenThrow(new DuplicateKeyException("some other duplicate"))
                .thenThrow(new DuplicateKeyException("other key again"));
        BizException freq = assertThrows(BizException.class, () -> service.create(STUDENT_ID, createDto()));
        assertEquals("下单过于频繁，请稍后重试", freq.getMessage());
        verify(messageService, never()).send(anyLong(), anyLong(), anyInt(), anyString());
    }

    // ==================== transition extra branches ====================

    @Test
    @DisplayName("transition：订单不存在/null id 404；非归属学生 403；条件更新失败抛异常且不通知")
    void transitionFailureBranches() {
        BizException e = assertThrows(BizException.class, () -> service.cancel(null, STUDENT_ID));
        assertEquals(404, e.getCode());
        assertEquals("订单不存在", e.getMessage());

        when(appointmentMapper.selectById(99L)).thenReturn(null);
        assertEquals(404, assertThrows(BizException.class, () -> service.confirm(99L, TUTOR_ID)).getCode());

        when(appointmentMapper.selectById(ORDER_ID)).thenReturn(order(ORDER_ID, 0));
        BizException forbidden = assertThrows(BizException.class, () -> service.cancel(ORDER_ID, 999L));
        assertEquals(403, forbidden.getCode());
        assertEquals("无权操作该订单", forbidden.getMessage());

        when(appointmentMapper.updateStatusIf(ORDER_ID, 0, OrderDomain.CANCELED, STUDENT_ID)).thenReturn(0);
        BizException changed = assertThrows(BizException.class, () -> service.cancel(ORDER_ID, STUDENT_ID));
        assertEquals("订单状态已变化或无权操作", changed.getMessage());
        verify(appointmentMapper, never()).updateCancelReasonIfNull(anyLong(), anyString());
        verify(messageService, never()).send(anyLong(), anyLong(), anyInt(), anyString());
        verify(cacheEvictor, never()).evictDashboard(anyLong());
        verify(waitlistService, never()).onSlotReleased(anyLong(), any(), anyString());
    }

    @Test
    @DisplayName("transition：confirm/start/cancel 成功路径的消息、取消来源、候补通知与看板清理")
    void transitionConfirmStartCancelSuccess() {
        AppointmentEntity o = order(ORDER_ID, 0);
        when(appointmentMapper.selectById(ORDER_ID)).thenReturn(o);
        when(appointmentMapper.updateStatusIf(anyLong(), anyInt(), anyInt(), anyLong())).thenReturn(1);

        service.confirm(ORDER_ID, TUTOR_ID);
        verify(messageService).send(TUTOR_ID, STUDENT_ID, 2,
                "您的预约已接单，订单号：ORD9，请按时赴约");
        verify(cacheEvictor).evictDashboard(TUTOR_ID);
        verify(waitlistService, never()).onSlotReleased(anyLong(), any(), anyString());

        AppointmentEntity startOrder = order(ORDER_ID, 1);
        when(appointmentMapper.selectById(ORDER_ID)).thenReturn(startOrder);
        when(rescheduleMapper.selectCount(any())).thenReturn(null);
        service.start(ORDER_ID, TUTOR_ID);
        verify(messageService).send(TUTOR_ID, STUDENT_ID, 2,
                "老师已开始授课，订单号：ORD9，请按时参加");

        when(rescheduleMapper.selectCount(any())).thenReturn(0L);
        service.start(ORDER_ID, TUTOR_ID);
        verify(messageService, times(2)).send(TUTOR_ID, STUDENT_ID, 2,
                "老师已开始授课，订单号：ORD9，请按时参加");

        AppointmentEntity cancelOrder = order(ORDER_ID, 0);
        when(appointmentMapper.selectById(ORDER_ID)).thenReturn(cancelOrder);
        service.cancel(ORDER_ID, STUDENT_ID);
        verify(appointmentMapper).updateCancelReasonIfNull(ORDER_ID, OrderDomain.CANCEL_STUDENT);
        verify(messageService).send(STUDENT_ID, TUTOR_ID, 2, "学生取消了预约，订单号：ORD9");
        verify(waitlistService).onSlotReleased(TUTOR_ID, OLD_DATE, OLD_SLOT);
    }

    @Test
    @DisplayName("transition：reject 空白理由不落库且消息无原因；reject 正常理由 trim 落库；finish 加分并通知")
    void transitionRejectAndFinishSuccess() {
        when(appointmentMapper.selectById(ORDER_ID)).thenReturn(order(ORDER_ID, 0));
        when(appointmentMapper.updateStatusIf(anyLong(), anyInt(), anyInt(), anyLong())).thenReturn(1);

        service.reject(ORDER_ID, TUTOR_ID, "   ");
        verify(appointmentMapper, never()).updateRejectNote(anyLong(), anyString());
        verify(messageService).send(TUTOR_ID, STUDENT_ID, 2,
                "很抱歉，您的预约被老师拒绝，订单号：ORD9");

        service.reject(ORDER_ID, TUTOR_ID, "  时间冲突  ");
        verify(appointmentMapper).updateRejectNote(ORDER_ID, "时间冲突");
        verify(messageService).send(TUTOR_ID, STUDENT_ID, 2,
                "很抱歉，您的预约被老师拒绝，订单号：ORD9，拒绝原因：时间冲突");

        AppointmentEntity teaching = order(ORDER_ID, 2);
        when(appointmentMapper.selectById(ORDER_ID)).thenReturn(teaching);
        service.finish(ORDER_ID, STUDENT_ID);
        verify(messageService).send(STUDENT_ID, TUTOR_ID, 2,
                "学生已确认完成授课，订单号：ORD9，可查看评价");
        verify(governanceService).onOrderFinished(TUTOR_ID);
        // 两次 reject 各释放一次时段；finish 不应再触发候补通知
        verify(waitlistService, times(2)).onSlotReleased(TUTOR_ID, OLD_DATE, OLD_SLOT);
    }

    @Test
    @DisplayName("transition：取消时释放时段通知异常被吞掉，不影响清理看板")
    void transitionCancelWaitlistExceptionSwallowed() {
        when(appointmentMapper.selectById(ORDER_ID)).thenReturn(order(ORDER_ID, 0));
        when(appointmentMapper.updateStatusIf(anyLong(), anyInt(), anyInt(), anyLong())).thenReturn(1);
        doThrow(new RuntimeException("waitlist down")).when(waitlistService)
                .onSlotReleased(anyLong(), any(), anyString());

        service.cancel(ORDER_ID, STUDENT_ID);

        verify(waitlistService).onSlotReleased(TUTOR_ID, OLD_DATE, OLD_SLOT);
        verify(cacheEvictor).evictDashboard(TUTOR_ID);
        verify(appointmentMapper).updateCancelReasonIfNull(ORDER_ID, OrderDomain.CANCEL_STUDENT);
    }

    @Test
    @DisplayName("transition 五参重载：正常走状态机并消息通知")
    void transitionFiveArgOverload() {
        when(appointmentMapper.selectById(ORDER_ID)).thenReturn(order(ORDER_ID, 0));
        when(appointmentMapper.updateStatusIf(ORDER_ID, 0, OrderDomain.CONFIRMED, TUTOR_ID)).thenReturn(1);

        service.transition(ORDER_ID, TUTOR_ID, OrderDomain.OP_TUTOR, "confirm", OrderDomain.CONFIRMED);

        verify(messageService).send(TUTOR_ID, STUDENT_ID, 2,
                "您的预约已接单，订单号：ORD9，请按时赴约");
        verify(appointmentMapper).updateStatusIf(ORDER_ID, 0, OrderDomain.CONFIRMED, TUTOR_ID);
    }

    // ==================== pageList / adminPage / detail ====================

    @Test
    @DisplayName("pageList：日期范围反转 400；四个/八个参数重载委托；老师+学生/关键词筛选包装器")
    void pageListFiltersAndOverloads() {
        assertEquals(400, assertThrows(BizException.class,
                () -> service.pageList(STUDENT_ID, 1, 1, 10, null,
                        BookingRules.today(), BookingRules.today().minusDays(1), null)).getCode());

        stubEmptyPage();
        when(userMapper.selectList(any())).thenReturn(List.of());
        when(subjectMapper.selectList(any())).thenReturn(List.of());

        IPage<OrderVO> p1 = service.pageList(STUDENT_ID, 1, 1, 10);
        IPage<OrderVO> p2 = service.pageList(TUTOR_ID, 2, 1, 10, null, null, null, null);
        LocalDate start = BookingRules.today();
        LocalDate end = start.plusDays(2);
        IPage<OrderVO> p3 = service.pageList(TUTOR_ID, 2, 1, 10, 1, start, end, STUDENT_ID, "数学");

        assertTrue(p1.getRecords().isEmpty());
        assertTrue(p2.getRecords().isEmpty());
        assertTrue(p3.getRecords().isEmpty());
        ArgumentCaptor<LambdaQueryWrapper<AppointmentEntity>> cap = ArgumentCaptor.forClass(LambdaQueryWrapper.class);
        verify(appointmentMapper, times(3)).selectPage(any(), cap.capture());
        LambdaQueryWrapper<AppointmentEntity> tutorQuery = cap.getAllValues().get(2);
        String sql = tutorQuery.getSqlSegment();
        assertTrue(sql.contains("tutor_id") && sql.contains("student_id") && sql.contains("status")
                && sql.contains("appoint_date") && sql.contains("LIKE"), "实际 SQL：" + sql);
        assertTrue(tutorQuery.getParamNameValuePairs().values().stream()
                .anyMatch(v -> "%数学%".equals(String.valueOf(v))));
        verify(userMapper, times(1)).selectList(any());
        verify(subjectMapper, times(1)).selectList(any());
    }

    @Test
    @DisplayName("pageList 关键词命中用户与科目：VO 回填、reschedule 各状态标签、tutorInfoId 与缺失回退")
    void pageListKeywordMatchesAndVoRescheduleBranches() {
        AppointmentEntity o1 = order(1L, 4L, 2L, 3L, OLD_DATE, OLD_SLOT, "200.00", 5);
        o1.setCancelNote("老师原因");
        o1.setCancelReason("x");
        AppointmentEntity o2 = order(2L, null, 999L, null, OLD_DATE, OLD_SLOT, "100.00", 0);
        AppointmentEntity o3 = order(3L, null, 2L, null, OLD_DATE, OLD_SLOT, "100.00", 3);
        AppointmentEntity o4 = order(4L, 4L, 2L, 3L, OLD_DATE, OLD_SLOT, "100.00", null);
        AppointmentEntity o5 = order(5L, 4L, 2L, 3L, OLD_DATE, OLD_SLOT, "100.00", 2);
        AppointmentEntity o6 = order(6L, 4L, 2L, 3L, OLD_DATE, OLD_SLOT, "100.00", 4);
        stubPage(List.of(o1, o2, o3, o4, o5, o6));
        when(userMapper.selectList(any())).thenReturn(List.of(user(4L, "张同学", 1)));
        when(subjectMapper.selectList(any())).thenReturn(List.of(subject(3L, "数学")));
        when(userMapper.selectBatchIds(any())).thenReturn(List.of(user(4L, "张同学", 1), user(2L, "王老师", 1)));
        when(subjectMapper.selectBatchIds(any())).thenReturn(List.of(subject(3L, "数学")));
        when(rescheduleMapper.selectByOrderIds(any())).thenReturn(Arrays.asList(
                reschedule(10L, 1L, null),
                reschedule(11L, 1L, 2),
                reschedule(20L, 2L, 0),
                reschedule(30L, 3L, 1),
                reschedule(40L, 4L, 2),
                reschedule(50L, 5L, 99)));
        TutorEntity online = tutor(50L, 2L, 1);
        TutorEntity nullStatus = tutor(51L, 4L, null);
        TutorEntity offline = tutor(52L, 2L, 2);
        when(tutorMapper.selectList(any())).thenReturn(List.of(nullStatus, offline, online));

        IPage<OrderVO> result = service.pageList(TUTOR_ID, 2, 1, 10, null, null, null, null, "张同学");

        List<OrderVO> vos = result.getRecords();
        assertEquals(6, vos.size());
        OrderVO v1 = vos.get(0);
        assertEquals("张同学", v1.getStudentName());
        assertEquals("王老师", v1.getTutorName());
        assertEquals("数学", v1.getSubjectName());
        assertEquals(50L, v1.getTutorInfoId());
        assertEquals("老师原因", v1.getRejectReason());
        assertEquals(OrderDomain.cancelReasonText("x"), v1.getCancelReasonLabel());
        assertEquals("已拒绝", v1.getStatusName());
        assertEquals(10L, v1.getRescheduleId());
        assertNull(v1.getRescheduleStatusLabel());
        assertEquals(NEW_DATE, v1.getRescheduleNewDate());
        assertEquals("原因", v1.getRescheduleRejectReason());

        OrderVO v2 = vos.get(1);
        assertNull(v2.getStudentName());
        assertNull(v2.getTutorName());
        assertNull(v2.getSubjectName());
        assertNull(v2.getTutorInfoId());
        assertEquals("待确认", v2.getStatusName());
        assertEquals("待处理", v2.getRescheduleStatusLabel());
        assertEquals(OLD_DATE, v2.getRescheduleOldDate());
        assertEquals(OLD_SLOT, v2.getRescheduleOldSlot());

        OrderVO v3 = vos.get(2);
        assertNull(v3.getStudentName());
        assertEquals("已完成", v3.getStatusName());
        assertEquals("已同意", v3.getRescheduleStatusLabel());
        OrderVO v4 = vos.get(3);
        assertEquals("张同学", v4.getStudentName());
        assertNull(v4.getStatusName());
        assertEquals("已拒绝", v4.getRescheduleStatusLabel());
        assertNull(v4.getRejectReason());
        OrderVO v5 = vos.get(4);
        assertEquals("授课中", v5.getStatusName());
        assertEquals("未知", v5.getRescheduleStatusLabel());
        OrderVO v6 = vos.get(5);
        assertEquals(OrderDomain.statusText(4), v6.getStatusName());
        assertNull(v6.getRescheduleId());
        verify(userMapper, times(1)).selectBatchIds(any());
        verify(subjectMapper, times(1)).selectBatchIds(any());
        verify(rescheduleMapper, times(1)).selectByOrderIds(any());
        verify(tutorMapper, times(1)).selectList(any());
    }

    @Test
    @DisplayName("pageList：空记录/无 id 无老师时不批量查关联；tutor 列表与 reschedule 列表为 null 时回退为空")
    void pageListEmptyAndNullBatchFallbacks() {
        stubPage(List.of(order(null, null, null, null, null, null, null, null)));
        IPage<OrderVO> emptyRelations = service.pageList(TUTOR_ID, 2, 1, 10);
        OrderVO vo = emptyRelations.getRecords().get(0);
        assertNull(vo.getStatusName());
        assertNull(vo.getTutorInfoId());
        assertNull(vo.getRescheduleId());
        verify(rescheduleMapper, never()).selectByOrderIds(any());
        verify(tutorMapper, never()).selectList(any());
        verify(userMapper, never()).selectBatchIds(any());
        verify(subjectMapper, never()).selectBatchIds(any());

        stubPage(List.of(order(10L, STUDENT_ID, TUTOR_ID, 3L, OLD_DATE, OLD_SLOT, "100.00", 1)));
        when(userMapper.selectBatchIds(any())).thenReturn(List.of());
        when(subjectMapper.selectBatchIds(any())).thenReturn(List.of());
        when(rescheduleMapper.selectByOrderIds(any())).thenReturn(null);
        when(tutorMapper.selectList(any())).thenReturn(null);
        OrderVO vo2 = service.pageList(TUTOR_ID, 2, 1, 10).getRecords().get(0);
        assertNull(vo2.getRescheduleId());
        assertNull(vo2.getTutorInfoId());
        assertEquals("已预约", vo2.getStatusName());
    }

    @Test
    @DisplayName("adminPage：日期反转 400；手机号关键词 includePhone 分支；状态/日期筛选与三参重载")
    void adminPageFiltersAndOverload() {
        assertEquals(400, assertThrows(BizException.class,
                () -> service.adminPage(1, null, BookingRules.today(), BookingRules.today().minusDays(1), 1, 10)).getCode());

        stubEmptyPage();
        when(userMapper.selectList(any())).thenReturn(List.of(user(4L, "张同学", 1)));
        when(subjectMapper.selectList(any())).thenReturn(List.of());

        LocalDate start = BookingRules.today();
        IPage<OrderVO> p = service.adminPage(1, "138", start, start.plusDays(1), 1, 10);
        assertTrue(p.getRecords().isEmpty());

        ArgumentCaptor<LambdaQueryWrapper<AppointmentEntity>> aq = ArgumentCaptor.forClass(LambdaQueryWrapper.class);
        verify(appointmentMapper).selectPage(any(), aq.capture());
        String sql = aq.getValue().getSqlSegment();
        assertTrue(sql.contains("status") && sql.contains("appoint_date") && sql.contains("LIKE"), sql);
        assertTrue(aq.getValue().getParamNameValuePairs().values().stream()
                .anyMatch(v -> "%138%".equals(String.valueOf(v))));

        ArgumentCaptor<LambdaQueryWrapper<UserEntity>> uq = ArgumentCaptor.forClass(LambdaQueryWrapper.class);
        verify(userMapper).selectList(uq.capture());
        String userSql = uq.getValue().getSqlSegment();
        assertTrue(userSql.contains("phone") || userSql.toLowerCase().contains("phone"), userSql);
        assertTrue(uq.getValue().getParamNameValuePairs().values().stream()
                .anyMatch(v -> "%138%".equals(String.valueOf(v))));

        IPage<OrderVO> p2 = service.adminPage(0, 1, 10);
        assertNotNull(p2);
        verify(appointmentMapper, times(2)).selectPage(any(), any());
        verify(userMapper, times(1)).selectList(any());
    }

    @Test
    @DisplayName("adminOrderDetail：null id/不存在 404；成功映射订单、用户、科目、调课与已上架家教信息")
    void adminOrderDetailSuccessAndMissing() {
        BizException nullId = assertThrows(BizException.class, () -> service.adminOrderDetail(null));
        assertEquals(404, nullId.getCode());
        verify(appointmentMapper, never()).selectById(any());

        when(appointmentMapper.selectById(999L)).thenReturn(null);
        assertEquals(404, assertThrows(BizException.class, () -> service.adminOrderDetail(999L)).getCode());

        AppointmentEntity o = order(9L, 4L, 2L, 3L, OLD_DATE, OLD_SLOT, "260.00", 5);
        o.setOrderNo("ORD9");
        o.setCreateTime(LocalDateTime.of(2026, 12, 20, 10, 0));
        o.setCancelReason("student_cancel");
        o.setCancelNote("老师拒绝原因");
        o.setRemindCount(2);
        o.setLastRemindTime(LocalDateTime.of(2026, 12, 20, 11, 0));
        when(appointmentMapper.selectById(9L)).thenReturn(o);
        when(userMapper.selectBatchIds(any())).thenReturn(List.of(
                user(4L, "张同学", 1), user(2L, "王老师", 1)));
        when(subjectMapper.selectBatchIds(any())).thenReturn(List.of(subject(3L, "数学")));
        when(rescheduleMapper.selectByOrderIds(any())).thenReturn(List.of(reschedule(60L, 9L, 0)));
        when(tutorMapper.selectList(any())).thenReturn(List.of(tutor(70L, 2L, 1)));

        OrderVO vo = service.adminOrderDetail(9L);

        assertEquals(9L, vo.getId());
        assertEquals("ORD9", vo.getOrderNo());
        assertEquals("张同学", vo.getStudentName());
        assertEquals("王老师", vo.getTutorName());
        assertEquals("数学", vo.getSubjectName());
        assertEquals(70L, vo.getTutorInfoId());
        assertEquals(new BigDecimal("260.00"), vo.getTotalPrice());
        assertEquals("已拒绝", vo.getStatusName());
        assertEquals("老师拒绝原因", vo.getRejectReason());
        assertEquals("student_cancel", vo.getCancelReason());
        assertEquals(OrderDomain.cancelReasonText("student_cancel"), vo.getCancelReasonLabel());
        assertEquals(60L, vo.getRescheduleId());
        assertEquals("待处理", vo.getRescheduleStatusLabel());
        assertEquals(2, vo.getRemindCount());
        verify(appointmentMapper).selectById(9L);
        verify(userMapper).selectBatchIds(any());
        verify(subjectMapper).selectBatchIds(any());
        verify(rescheduleMapper).selectByOrderIds(any());
        verify(tutorMapper).selectList(any());
    }

    // ==================== income / dashboard / students ====================

    @Test
    @DisplayName("incomeByMonth：月份非法 400；结果 null/字段缺失按 0；正常数值与字符串金额解析")
    void incomeByMonthBranches() {
        assertEquals(400, assertThrows(BizException.class, () -> service.incomeByMonth(TUTOR_ID, null)).getCode());
        assertEquals(400, assertThrows(BizException.class, () -> service.incomeByMonth(TUTOR_ID, "2026-1")).getCode());

        when(appointmentMapper.sumIncomeByMonth(TUTOR_ID, "2026-11")).thenReturn(null);
        IncomeVO zero = service.incomeByMonth(TUTOR_ID, "2026-11");
        assertEquals("2026-11", zero.getMonth());
        assertEquals(0L, zero.getOrderCount());
        assertEquals(0, BigDecimal.ZERO.compareTo(zero.getTotalIncome()));

        when(appointmentMapper.sumIncomeByMonth(TUTOR_ID, "2026-11")).thenReturn(new HashMap<>());
        IncomeVO missing = service.incomeByMonth(TUTOR_ID, "2026-11");
        assertEquals(0L, missing.getOrderCount());
        assertEquals(0, BigDecimal.ZERO.compareTo(missing.getTotalIncome()));

        Map<String, Object> row = new LinkedHashMap<>();
        row.put("cnt", 3);
        row.put("amount", "188.80");
        when(appointmentMapper.sumIncomeByMonth(TUTOR_ID, "2026-11")).thenReturn(row);
        IncomeVO normal = service.incomeByMonth(TUTOR_ID, "2026-11");
        assertEquals(3L, normal.getOrderCount());
        assertEquals(new BigDecimal("188.80"), normal.getTotalIncome());

        row.put("cnt", 2L);
        row.put("amount", new BigDecimal("99.50"));
        IncomeVO numberAmount = service.incomeByMonth(TUTOR_ID, "2026-11");
        assertEquals(2L, numberAmount.getOrderCount());
        assertEquals(new BigDecimal("99.50"), numberAmount.getTotalIncome());
    }

    @Test
    @DisplayName("incomeLast6Months：null 字段回退空串/0/0；正常月份与数值解析")
    void incomeLast6MonthsBranches() {
        Map<String, Object> nullFields = new HashMap<>();
        nullFields.put("month", null);
        nullFields.put("cnt", null);
        nullFields.put("amount", null);
        Map<String, Object> normal = new HashMap<>();
        normal.put("month", "2026-12");
        normal.put("cnt", 4);
        normal.put("amount", "320.50");
        when(appointmentMapper.sumIncomeLast6Months(TUTOR_ID)).thenReturn(List.of(nullFields, normal));

        List<IncomeVO> result = service.incomeLast6Months(TUTOR_ID);

        assertEquals(2, result.size());
        assertEquals("", result.get(0).getMonth());
        assertEquals(0L, result.get(0).getOrderCount());
        assertEquals(0, BigDecimal.ZERO.compareTo(result.get(0).getTotalIncome()));
        assertEquals("2026-12", result.get(1).getMonth());
        assertEquals(4L, result.get(1).getOrderCount());
        assertEquals(new BigDecimal("320.50"), result.get(1).getTotalIncome());
    }

    @Test
    @DisplayName("dashboard：日期范围各分支（显式/仅结束/仅开始/1m/3m/1y/默认）与空订单降级")
    void dashboardRangeVariantsAndEmptyOrders() {
        LocalDate today = BookingRules.today();
        when(appointmentMapper.selectList(any())).thenReturn(null);

        TutorDashboardVO explicitBoth = service.dashboard(TUTOR_ID, today.minusDays(2), today, "1m");
        assertEquals(today.minusDays(2).toString(), explicitBoth.getStartDate());
        assertEquals(today.toString(), explicitBoth.getEndDate());
        assertEquals("1m", explicitBoth.getRange());
        assertTrue(explicitBoth.getIncomeTrend().size() == 3);
        assertEquals(today.toString(), explicitBoth.getIncomeTrend().get(2).getMonth());
        assertEquals(0L, explicitBoth.getTotalOrders());
        assertEquals(0, BigDecimal.ZERO.compareTo(explicitBoth.getTotalIncome()));
        assertEquals(6, explicitBoth.getStatusDistribution().size());
        assertTrue(explicitBoth.getSubjectIncome().isEmpty());

        BizException badRange = assertThrows(BizException.class,
                () -> service.dashboard(TUTOR_ID, today, today.minusDays(1), null));
        assertEquals("开始日期不能晚于结束日期", badRange.getMessage());

        when(appointmentMapper.selectList(any())).thenReturn(List.of());

        TutorDashboardVO onlyStart = service.dashboard(TUTOR_ID, today.minusDays(1), null, null);
        assertEquals(today.minusDays(1).toString(), onlyStart.getStartDate());
        assertEquals(today.toString(), onlyStart.getEndDate());
        assertEquals(2, onlyStart.getIncomeTrend().size());

        TutorDashboardVO onlyEnd = service.dashboard(TUTOR_ID, null, today, null);
        LocalDate expectedStart = today.minusMonths(5).withDayOfMonth(1);
        assertEquals(expectedStart.toString(), onlyEnd.getStartDate());
        assertEquals(today.toString(), onlyEnd.getEndDate());
        assertEquals(expectedStart.withDayOfMonth(1).format(DateTimeFormatter.ofPattern("yyyy-MM")),
                onlyEnd.getIncomeTrend().get(0).getMonth());
        assertEquals(today.format(DateTimeFormatter.ofPattern("yyyy-MM")),
                onlyEnd.getIncomeTrend().get(onlyEnd.getIncomeTrend().size() - 1).getMonth());

        TutorDashboardVO oneMonth = service.dashboard(TUTOR_ID, null, null, "1M");
        assertEquals(today.minusDays(29).toString(), oneMonth.getStartDate());
        assertEquals(today.toString(), oneMonth.getEndDate());
        assertEquals(30, oneMonth.getIncomeTrend().size());

        TutorDashboardVO threeMonths = service.dashboard(TUTOR_ID, null, null, "3m");
        assertEquals(today.minusMonths(3).plusDays(1).toString(), threeMonths.getStartDate());
        assertEquals(today.toString(), threeMonths.getEndDate());
        assertEquals(today.minusMonths(3).plusDays(1).withDayOfMonth(1).format(DateTimeFormatter.ofPattern("yyyy-MM")),
                threeMonths.getIncomeTrend().get(0).getMonth());

        TutorDashboardVO oneYear = service.dashboard(TUTOR_ID, null, null, "1y");
        assertEquals(today.minusMonths(12).plusDays(1).toString(), oneYear.getStartDate());
        assertEquals(today.toString(), oneYear.getEndDate());
        assertEquals(today.minusMonths(12).plusDays(1).withDayOfMonth(1).format(DateTimeFormatter.ofPattern("yyyy-MM")),
                oneYear.getIncomeTrend().get(0).getMonth());

        TutorDashboardVO defaultRange = service.dashboard(TUTOR_ID);
        assertEquals(today.minusMonths(5).withDayOfMonth(1).toString(), defaultRange.getStartDate());
        assertEquals(today.toString(), defaultRange.getEndDate());
        assertNull(defaultRange.getRange());

        TutorDashboardVO unknownRange = service.dashboard(TUTOR_ID, null, null, "unknown");
        assertEquals(today.minusMonths(5).withDayOfMonth(1).toString(), unknownRange.getStartDate());
        assertEquals("unknown", unknownRange.getRange());
    }

    @Test
    @DisplayName("dashboard：短区间按日聚合、状态分布、收入/学科排序、未知科目回退与缓存写入")
    void dashboardDailyAggregationAndSubjectSort() {
        LocalDate today = BookingRules.today();
        LocalDate start = today.minusDays(5);
        List<AppointmentEntity> orders = List.of(
                order(1L, 4L, 2L, null, start, OLD_SLOT, "50", 0),
                order(2L, 4L, 2L, 3L, today, OLD_SLOT, "100", 3),
                order(3L, 4L, 2L, 3L, today.minusDays(1), OLD_SLOT, "150", 3),
                order(4L, 4L, 2L, 4L, today, OLD_SLOT, "300", 3),
                order(5L, 4L, 2L, 3L, null, OLD_SLOT, "999", 3),
                order(6L, 4L, 2L, 5L, today, OLD_SLOT, null, 3),
                order(7L, 4L, 2L, 3L, today, OLD_SLOT, "10", null),
                order(8L, 4L, 2L, 3L, today, OLD_SLOT, "10", 9));
        when(appointmentMapper.selectList(any())).thenReturn(orders);
        when(subjectMapper.selectBatchIds(any())).thenReturn(List.of(subject(3L, "数学"), subject(4L, "物理")));

        TutorDashboardVO d = service.dashboard(TUTOR_ID, start, today, "custom");

        assertEquals(8L, d.getTotalOrders());
        assertEquals(5L, d.getCompletedOrders());
        assertEquals(1L, d.getPendingOrders());
        assertEquals(0, new BigDecimal("550").compareTo(d.getTotalIncome()));
        assertEquals(6, d.getIncomeTrend().size());
        IncomeVO todayRow = d.getIncomeTrend().get(5);
        assertEquals(today.toString(), todayRow.getMonth());
        assertEquals(3L, todayRow.getOrderCount());
        assertEquals(0, new BigDecimal("400").compareTo(todayRow.getTotalIncome()));
        IncomeVO yesterdayRow = d.getIncomeTrend().get(4);
        assertEquals(1L, yesterdayRow.getOrderCount());
        assertEquals(0, new BigDecimal("150").compareTo(yesterdayRow.getTotalIncome()));
        assertEquals(0L, d.getIncomeTrend().get(0).getOrderCount());

        assertEquals(6, d.getStatusDistribution().size());
        assertEquals(1L, d.getStatusDistribution().get(0).getCount());
        assertEquals(OrderDomain.statusText(0), d.getStatusDistribution().get(0).getStatusName());
        assertEquals(5L, d.getStatusDistribution().get(3).getCount());
        assertEquals(0L, d.getStatusDistribution().get(4).getCount());

        List<TutorDashboardVO.SubjectIncomeVO> subjects = d.getSubjectIncome();
        assertEquals(3, subjects.size());
        assertEquals(4L, subjects.get(0).getSubjectId());
        assertEquals("物理", subjects.get(0).getSubjectName());
        assertEquals(0, new BigDecimal("300").compareTo(subjects.get(0).getIncome()));
        assertEquals(1L, subjects.get(0).getOrderCount());
        assertEquals(3L, subjects.get(1).getSubjectId());
        assertEquals(0, new BigDecimal("250").compareTo(subjects.get(1).getIncome()));
        assertEquals(2L, subjects.get(1).getOrderCount());
        assertEquals(5L, subjects.get(2).getSubjectId());
        assertEquals("未知", subjects.get(2).getSubjectName());
        assertEquals(0, BigDecimal.ZERO.compareTo(subjects.get(2).getIncome()));
        assertEquals(1L, subjects.get(2).getOrderCount());

        String cacheKey = "dashboard:" + TUTOR_ID + ":" + start + ":" + today;
        verify(valueOps).get(cacheKey);
        verify(valueOps).set(eq(cacheKey), anyString(), anyLong(), eq(TimeUnit.SECONDS));
    }

    @Test
    @DisplayName("dashboard 缓存：命中直接返回且不查库；空串/读异常/读成 null 降级查库；写缓存异常吞掉")
    void dashboardCacheHitAndFallbackBranches() throws Exception {
        LocalDate today = BookingRules.today();
        TutorDashboardVO cached = TutorDashboardVO.builder().totalOrders(123L).build();
        String json = objectMapper.writeValueAsString(cached);
        when(valueOps.get(anyString())).thenReturn(json);

        TutorDashboardVO hit = service.dashboard(TUTOR_ID, today.minusDays(1), today, null);
        assertEquals(123L, hit.getTotalOrders());
        verify(appointmentMapper, never()).selectList(any());
        verify(valueOps, never()).set(anyString(), anyString(), anyLong(), any(TimeUnit.class));

        when(valueOps.get(anyString())).thenReturn("", "null").thenThrow(new RuntimeException("redis down"));
        doThrow(new RuntimeException("redis set fail"))
                .when(valueOps).set(anyString(), anyString(), anyLong(), any(TimeUnit.class));
        when(appointmentMapper.selectList(any())).thenReturn(List.of());
        TutorDashboardVO emptyCached = service.dashboard(TUTOR_ID, today.minusDays(2), today, null);
        TutorDashboardVO nullJson = service.dashboard(TUTOR_ID, today.minusDays(3), today, null);
        TutorDashboardVO redisDown = service.dashboard(TUTOR_ID, today.minusDays(4), today, null);
        assertEquals(0L, emptyCached.getTotalOrders());
        assertEquals(0L, nullJson.getTotalOrders());
        assertEquals(0L, redisDown.getTotalOrders());
        verify(appointmentMapper, times(3)).selectList(any());
    }

    @Test
    @DisplayName("incomeTrend：缓存看板 incomeTrend 为 null 返回空列表；非空原样返回")
    void incomeTrendBranches() throws Exception {
        when(valueOps.get(anyString())).thenReturn("{}");
        List<IncomeVO> empty = service.incomeTrend(TUTOR_ID, null, null, "1m");
        assertTrue(empty.isEmpty());
        verify(appointmentMapper, never()).selectList(any());

        TutorDashboardVO cached = TutorDashboardVO.builder()
                .incomeTrend(List.of(IncomeVO.builder().month("2026-12").orderCount(2L)
                        .totalIncome(new BigDecimal("100")).build()))
                .build();
        when(valueOps.get(anyString())).thenReturn(objectMapper.writeValueAsString(cached));
        List<IncomeVO> trend = service.incomeTrend(TUTOR_ID, null, null, "1m");
        assertEquals(1, trend.size());
        assertEquals("2026-12", trend.get(0).getMonth());
        assertEquals(2L, trend.get(0).getOrderCount());
        assertEquals(new BigDecimal("100"), trend.get(0).getTotalIncome());
    }

    @Test
    @DisplayName("myStudents：跳过 null 学生；缺失用户显示未知；counts/lastDate 空值与正常映射")
    void myStudentsBranches() {
        Map<String, Object> nullStudent = map("student_id", null);
        Map<String, Object> zeroStudent = map("student_id", 4, "order_count", null,
                "finished_count", null, "waiting_count", null, "last_date", null);
        Map<String, Object> normalStudent = map("student_id", 5L, "order_count", 3,
                "finished_count", 2L, "waiting_count", 1, "last_date", LocalDate.of(2026, 12, 1));
        Map<String, Object> duplicateStudent = map("student_id", 4L, "order_count", 1,
                "finished_count", 0L, "waiting_count", 0L, "last_date", "2026-11-30");
        when(appointmentMapper.myStudents(TUTOR_ID)).thenReturn(List.of(nullStudent, zeroStudent, normalStudent, duplicateStudent));
        when(userMapper.selectBatchIds(any())).thenReturn(List.of(user(4L, "张同学", 1)));

        List<MyStudentVO> result = service.myStudents(TUTOR_ID);

        assertEquals(3, result.size());
        assertEquals(4L, result.get(0).getStudentId());
        assertEquals("张同学", result.get(0).getStudentName());
        assertEquals(0L, result.get(0).getOrderCount());
        assertEquals(0L, result.get(0).getFinishedCount());
        assertEquals(0L, result.get(0).getWaitingCount());
        assertNull(result.get(0).getLastDate());
        assertEquals(5L, result.get(1).getStudentId());
        assertEquals("未知", result.get(1).getStudentName());
        assertEquals(3L, result.get(1).getOrderCount());
        assertEquals(2L, result.get(1).getFinishedCount());
        assertEquals(1L, result.get(1).getWaitingCount());
        assertEquals("2026-12-01", result.get(1).getLastDate());
        assertEquals("张同学", result.get(2).getStudentName());
        assertEquals("2026-11-30", result.get(2).getLastDate());
        verify(userMapper, times(1)).selectBatchIds(any());
        verify(appointmentMapper).myStudents(TUTOR_ID);
    }

    @Test
    @DisplayName("myStudents：全部记录缺少 student_id 时不批量查用户")
    void myStudentsAllNullStudentId() {
        when(appointmentMapper.myStudents(TUTOR_ID)).thenReturn(List.of(map("student_id", null)));

        List<MyStudentVO> result = service.myStudents(TUTOR_ID);

        assertTrue(result.isEmpty());
        verify(userMapper, never()).selectBatchIds(any());
    }

    @Test
    @DisplayName("myStudentSummary：null 学生 400；行/null 用户/空字段回退；正常统计与日期字符串")
    void myStudentSummaryBranches() {
        assertEquals("学生ID不能为空",
                assertThrows(BizException.class, () -> service.myStudentSummary(TUTOR_ID, null)).getMessage());

        when(appointmentMapper.myStudentSummary(TUTOR_ID, 4L)).thenReturn(null);
        when(userMapper.selectById(4L)).thenReturn(null);
        MyStudentVO none = service.myStudentSummary(TUTOR_ID, 4L);
        assertEquals(4L, none.getStudentId());
        assertEquals("未知", none.getStudentName());
        assertEquals(0L, none.getOrderCount());
        assertEquals(0L, none.getFinishedCount());
        assertEquals(0L, none.getWaitingCount());
        assertNull(none.getLastDate());

        when(appointmentMapper.myStudentSummary(TUTOR_ID, 4L)).thenReturn(map(
                "order_count", null, "finished_count", null, "waiting_count", null, "last_date", null));
        when(userMapper.selectById(4L)).thenReturn(user(4L, "张同学", 1));
        MyStudentVO emptyRow = service.myStudentSummary(TUTOR_ID, 4L);
        assertEquals("张同学", emptyRow.getStudentName());
        assertEquals(0L, emptyRow.getOrderCount());
        assertEquals(0L, emptyRow.getFinishedCount());
        assertEquals(0L, emptyRow.getWaitingCount());
        assertNull(emptyRow.getLastDate());

        when(appointmentMapper.myStudentSummary(TUTOR_ID, 5L)).thenReturn(map(
                "order_count", 3L, "finished_count", 2, "waiting_count", 1L, "last_date", LocalDate.of(2026, 12, 2)));
        when(userMapper.selectById(5L)).thenReturn(null);
        MyStudentVO normal = service.myStudentSummary(TUTOR_ID, 5L);
        assertEquals("未知", normal.getStudentName());
        assertEquals(3L, normal.getOrderCount());
        assertEquals(2L, normal.getFinishedCount());
        assertEquals(1L, normal.getWaitingCount());
        assertEquals("2026-12-02", normal.getLastDate());
    }

    // ==================== reschedule extra branches ====================

    @Test
    @DisplayName("rescheduleRequest：null/非法日期、超 30 天、非白名单时段、首尾空白 trim 成功")
    void rescheduleRequestExtraValidationBranches() {
        when(appointmentMapper.selectById(ORDER_ID)).thenReturn(order(ORDER_ID, 1));

        assertEquals("调课日期不合法，不能早于今天",
                assertThrows(BizException.class,
                        () -> service.rescheduleRequest(ORDER_ID, STUDENT_ID, null, NEW_SLOT)).getMessage());
        assertEquals("调课日期不合法，不能早于今天",
                assertThrows(BizException.class,
                        () -> service.rescheduleRequest(ORDER_ID, STUDENT_ID, "   ", NEW_SLOT)).getMessage());

        BizException badSlot = assertThrows(BizException.class,
                () -> service.rescheduleRequest(ORDER_ID, STUDENT_ID, NEW_DATE.toString(), "08:00-10:00"));
        assertEquals(400, badSlot.getCode());
        assertTrue(badSlot.getMessage().startsWith("时间段不合法"));

        BizException tooFar = assertThrows(BizException.class,
                () -> service.rescheduleRequest(ORDER_ID, STUDENT_ID,
                        BookingRules.today().plusDays(BookingRules.MAX_ADVANCE_DAYS + 1).toString(), NEW_SLOT));
        assertEquals(400, tooFar.getCode());
        assertTrue(tooFar.getMessage().contains("仅支持预约今天起 30 天内"));

        when(appointmentMapper.countConflict(TUTOR_ID, NEW_DATE, NEW_SLOT)).thenReturn(0L);
        when(appointmentMapper.countStudentConflict(STUDENT_ID, NEW_DATE, NEW_SLOT, ORDER_ID)).thenReturn(0L);
        when(rescheduleMapper.selectCount(any())).thenReturn(0L);
        service.rescheduleRequest(ORDER_ID, STUDENT_ID, "  " + NEW_DATE + "  ", NEW_SLOT);
        ArgumentCaptor<RescheduleEntity> cap = ArgumentCaptor.forClass(RescheduleEntity.class);
        verify(rescheduleMapper).insert(cap.capture());
        assertEquals(NEW_DATE, cap.getValue().getNewDate());
        assertEquals(NEW_SLOT, cap.getValue().getNewSlot());
        verify(messageService).send(eq(STUDENT_ID), eq(TUTOR_ID), eq(2), anyString());
    }

    @Test
    @DisplayName("rescheduleAccept：状态 null/非已预约 400；CAS 失败 409 且不改订单不发消息")
    void rescheduleAcceptStatusAndCasBranches() {
        AppointmentEntity nullStatus = order(ORDER_ID, null);
        when(appointmentMapper.selectById(ORDER_ID)).thenReturn(nullStatus);
        BizException e1 = assertThrows(BizException.class, () -> service.rescheduleAccept(ORDER_ID, TUTOR_ID));
        assertEquals(400, e1.getCode());
        assertEquals("订单当前不是已预约状态，无法同意调课", e1.getMessage());
        verify(rescheduleMapper, never()).selectOne(any());

        when(appointmentMapper.selectById(ORDER_ID)).thenReturn(order(ORDER_ID, 2));
        BizException e2 = assertThrows(BizException.class, () -> service.rescheduleAccept(ORDER_ID, TUTOR_ID));
        assertEquals(400, e2.getCode());
        assertEquals("订单当前不是已预约状态，无法同意调课", e2.getMessage());

        when(appointmentMapper.selectById(ORDER_ID)).thenReturn(order(ORDER_ID, 1));
        when(rescheduleMapper.selectOne(any())).thenReturn(reschedule(5L, ORDER_ID, 0));
        when(appointmentMapper.countConflict(TUTOR_ID, NEW_DATE, NEW_SLOT)).thenReturn(0L);
        when(appointmentMapper.countStudentConflict(STUDENT_ID, NEW_DATE, NEW_SLOT, ORDER_ID)).thenReturn(0L);
        when(rescheduleMapper.handleIfPending(eq(5L), eq(1), any(), isNull())).thenReturn(0);
        BizException cas = assertThrows(BizException.class, () -> service.rescheduleAccept(ORDER_ID, TUTOR_ID));
        assertEquals(409, cas.getCode());
        assertEquals("调课申请已处理，请刷新后重试", cas.getMessage());
        verify(rescheduleMapper, never()).updateById(any(RescheduleEntity.class));
        verify(appointmentMapper, never()).updateById(any(AppointmentEntity.class));
        verify(messageService, never()).send(anyLong(), anyLong(), anyInt(), anyString());
        verify(cacheEvictor, never()).evictDashboard(anyLong());
    }

    @Test
    @DisplayName("rescheduleReject：订单不存在/非归属老师；CAS 失败 409；空白理由归一为 null")
    void rescheduleRejectMissingBlankAndCasBranches() {
        assertEquals("订单不存在或无权操作", assertThrows(BizException.class,
                () -> service.rescheduleReject(ORDER_ID, TUTOR_ID)).getMessage());

        AppointmentEntity other = order(ORDER_ID, 1);
        other.setTutorId(3L);
        when(appointmentMapper.selectById(ORDER_ID)).thenReturn(other);
        assertEquals("订单不存在或无权操作", assertThrows(BizException.class,
                () -> service.rescheduleReject(ORDER_ID, TUTOR_ID)).getMessage());

        AppointmentEntity own = order(ORDER_ID, 1);
        when(appointmentMapper.selectById(ORDER_ID)).thenReturn(own);
        RescheduleEntity r = reschedule(5L, ORDER_ID, 0);
        when(rescheduleMapper.selectOne(any())).thenReturn(r);
        when(rescheduleMapper.handleIfPending(eq(5L), eq(2), any(), any())).thenReturn(0);
        BizException cas = assertThrows(BizException.class,
                () -> service.rescheduleReject(ORDER_ID, TUTOR_ID, "理由"));
        assertEquals(409, cas.getCode());
        assertEquals("调课申请已处理，请刷新后重试", cas.getMessage());
        verify(rescheduleMapper, never()).updateById(any(RescheduleEntity.class));

        when(rescheduleMapper.handleIfPending(eq(5L), eq(2), any(), isNull())).thenReturn(1);
        service.rescheduleReject(ORDER_ID, TUTOR_ID, "   ");

        assertNull(r.getRejectReason());
        assertEquals(2, r.getStatus());
        ArgumentCaptor<String> msg = ArgumentCaptor.forClass(String.class);
        verify(messageService).send(eq(TUTOR_ID), eq(STUDENT_ID), eq(2), msg.capture());
        assertEquals("很抱歉，您的调课申请被老师拒绝，仍按原时间上课：" + OLD_DATE + " " + OLD_SLOT, msg.getValue());
        verify(rescheduleMapper).updateById(r);
    }
}