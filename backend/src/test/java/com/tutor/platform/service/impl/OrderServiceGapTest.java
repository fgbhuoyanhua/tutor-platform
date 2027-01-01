package com.tutor.platform.service.impl;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.tutor.platform.common.BizException;
import com.tutor.platform.common.BookingRules;
import com.tutor.platform.common.CacheEvictor;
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
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class OrderServiceGapTest {

    private static final Long STUDENT_ID = 10L;
    private static final Long TUTOR_ID = 2L;
    private static final Long ORDER_ID = 9L;
    private static final LocalDate OLD_DATE = LocalDate.of(2027, 1, 10);
    private static final String OLD_SLOT = "09:00-11:00";
    private static final String NEW_SLOT = "13:00-15:00";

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
    private OrderServiceImpl service;

    @BeforeAll
    static void initTableInfo() {
        MapperBuilderAssistant assistant = new MapperBuilderAssistant(new MybatisConfiguration(), "");
        TableInfoHelper.initTableInfo(assistant, AppointmentEntity.class);
        TableInfoHelper.initTableInfo(assistant, UserEntity.class);
        TableInfoHelper.initTableInfo(assistant, SubjectEntity.class);
        TableInfoHelper.initTableInfo(assistant, TutorEntity.class);
        TableInfoHelper.initTableInfo(assistant, RescheduleEntity.class);
    }

    @SuppressWarnings("unchecked")
    @BeforeEach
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
        when(redisTemplate.opsForValue()).thenReturn(valueOps);
        service = new OrderServiceImpl(appointmentMapper, tutorMapper, userMapper, subjectMapper,
                messageService, rescheduleMapper, redisTemplate, new ObjectMapper(),
                cacheEvictor, governanceService, waitlistService, tutorAvailabilityService);
    }

    private UserEntity user(Long id, Integer status) {
        UserEntity u = new UserEntity();
        u.setId(id);
        u.setStatus(status);
        return u;
    }

    private TutorEntity tutor(Long id, Long userId) {
        TutorEntity t = new TutorEntity();
        t.setId(id);
        t.setUserId(userId);
        t.setStatus(1);
        t.setPrice(new BigDecimal("120.00"));
        t.setCreditScore(100);
        return t;
    }

    private AppointmentEntity order(Integer status, LocalDate date, String slot, Long subjectId, String price) {
        AppointmentEntity o = new AppointmentEntity();
        o.setId(ORDER_ID);
        o.setOrderNo("ORD9");
        o.setStudentId(STUDENT_ID);
        o.setTutorId(TUTOR_ID);
        o.setSubjectId(subjectId);
        o.setAppointDate(date);
        o.setTimeSlot(slot);
        o.setTotalPrice(price == null ? null : new BigDecimal(price));
        o.setStatus(status);
        o.setCreateTime(LocalDateTime.of(2026, 12, 20, 10, 0));
        return o;
    }

    private AppointmentCreateDTO createDto() {
        AppointmentCreateDTO d = new AppointmentCreateDTO();
        d.setTutorId(1L);
        d.setSubjectId(2L);
        d.setAppointDate(BookingRules.today().plusDays(3));
        d.setTimeSlot(OLD_SLOT);
        return d;
    }

    private void stubEmptyPage() {
        when(appointmentMapper.selectPage(any(), any())).thenAnswer(inv -> new Page<AppointmentEntity>(1, 10));
    }

    @Test
    @DisplayName("create：首次非时段冲突后重试仍重复且异常消息为 null，兜底下单频繁提示")
    void createRetryDuplicateWithNullMessage() {
        when(tutorMapper.selectById(1L)).thenReturn(tutor(1L, TUTOR_ID));
        when(userMapper.selectById(TUTOR_ID)).thenReturn(user(TUTOR_ID, 1));
        when(appointmentMapper.countConflict(anyLong(), any(), anyString())).thenReturn(0L);
        when(appointmentMapper.insert(any(AppointmentEntity.class)))
                .thenThrow(new DuplicateKeyException("duplicate order_no"))
                .thenThrow(new DuplicateKeyException(null));

        BizException e = assertThrows(BizException.class, () -> service.create(STUDENT_ID, createDto()));

        assertEquals(400, e.getCode());
        assertEquals("下单过于频繁，请稍后重试", e.getMessage());
        verify(appointmentMapper, times(2)).insert(any(AppointmentEntity.class));
        verify(messageService, never()).send(anyLong(), anyLong(), anyInt(), anyString());
    }

    @Test
    @DisplayName("pageList：角色为 null 且仅传开始日期时按学生维度查询，不误判日期反转")
    void pageListRoleNullAndStartOnly() {
        stubEmptyPage();

        IPage<OrderVO> result = service.pageList(STUDENT_ID, null, 1, 10, null,
                BookingRules.today(), null, null);

        assertTrue(result.getRecords().isEmpty());
        verify(appointmentMapper).selectPage(any(), any());
    }

    @Test
    @DisplayName("adminPage：状态为 null 且仅传开始日期时允许查询，不拼接状态条件也不误判日期")
    void adminPageNullStatusAndStartOnly() {
        stubEmptyPage();

        IPage<OrderVO> p1 = service.adminPage(null, null, BookingRules.today(), null, 1, 10);
        IPage<OrderVO> p2 = service.adminPage((Integer) null, 1, 10);

        assertTrue(p1.getRecords().isEmpty());
        assertTrue(p2.getRecords().isEmpty());
        verify(appointmentMapper, times(2)).selectPage(any(), any());
    }

    @Test
    @DisplayName("dashboard：超过 62 天按月聚合，已完成订单科目为空时不计学科收入但仍计总收入")
    void dashboardMonthlyAggregationAndNullSubject() {
        LocalDate today = BookingRules.today();
        LocalDate start = today.minusDays(70);
        AppointmentEntity done = order(3, today.minusDays(1), OLD_SLOT, null, "180.00");
        when(appointmentMapper.selectList(any())).thenReturn(new ArrayList<>(List.of(done)));

        TutorDashboardVO dashboard = service.dashboard(TUTOR_ID, start, today, "custom");

        assertEquals(1L, dashboard.getTotalOrders());
        assertEquals(1L, dashboard.getCompletedOrders());
        assertEquals(0, new BigDecimal("180.00").compareTo(dashboard.getTotalIncome()));
        assertTrue(dashboard.getSubjectIncome().isEmpty());
        String monthKey = today.minusDays(1).toString().substring(0, 7);
        assertTrue(dashboard.getIncomeTrend().stream().anyMatch(row ->
                monthKey.equals(row.getMonth()) && row.getOrderCount() == 1L
                        && new BigDecimal("180.00").compareTo(row.getTotalIncome()) == 0));
        verify(valueOps).set(anyString(), anyString(), anyLong(), any());
    }

    @Test
    @DisplayName("rescheduleRequest：时段为 null 拒绝；同日期不同时段允许申请；待处理计数为 null 视为无申请")
    void rescheduleNullSlotAndSameDateDifferentSlot() {
        when(appointmentMapper.selectById(ORDER_ID))
                .thenReturn(order(1, OLD_DATE, OLD_SLOT, 3L, "120.00"));
        LocalDate newDate = BookingRules.today().plusDays(10);
        BizException nullSlot = assertThrows(BizException.class,
                () -> service.rescheduleRequest(ORDER_ID, STUDENT_ID, newDate.toString(), null));
        assertEquals(400, nullSlot.getCode());
        assertEquals("时间段格式不合法", nullSlot.getMessage());
        verify(rescheduleMapper, never()).insert(any(RescheduleEntity.class));

        when(appointmentMapper.selectById(ORDER_ID))
                .thenReturn(order(1, newDate, OLD_SLOT, 3L, "120.00"));
        when(appointmentMapper.countConflict(TUTOR_ID, newDate, NEW_SLOT)).thenReturn(0L);
        when(appointmentMapper.countStudentConflict(STUDENT_ID, newDate, NEW_SLOT, ORDER_ID)).thenReturn(0L);
        when(rescheduleMapper.selectCount(any())).thenReturn((Long) null);

        service.rescheduleRequest(ORDER_ID, STUDENT_ID, newDate.toString(), NEW_SLOT);

        ArgumentCaptor<RescheduleEntity> captor = ArgumentCaptor.forClass(RescheduleEntity.class);
        verify(rescheduleMapper).insert(captor.capture());
        assertEquals(newDate, captor.getValue().getNewDate());
        assertEquals(NEW_SLOT, captor.getValue().getNewSlot());
        verify(messageService).send(eq(STUDENT_ID), eq(TUTOR_ID), eq(2), anyString());
    }
}