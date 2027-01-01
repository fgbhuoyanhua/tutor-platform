package com.tutor.platform.service.impl;

import com.tutor.platform.common.BizException;
import com.tutor.platform.common.BookingRules;
import com.tutor.platform.common.UserContext;
import com.tutor.platform.config.WaitlistProperties;
import com.tutor.platform.dto.WaitlistCreateDTO;
import com.tutor.platform.entity.SubjectEntity;
import com.tutor.platform.entity.TutorEntity;
import com.tutor.platform.entity.UserEntity;
import com.tutor.platform.entity.WaitlistEntity;
import com.tutor.platform.mapper.AppointmentMapper;
import com.tutor.platform.mapper.SubjectMapper;
import com.tutor.platform.mapper.TutorMapper;
import com.tutor.platform.mapper.UserMapper;
import com.tutor.platform.mapper.WaitlistMapper;
import com.tutor.platform.service.MessageService;
import com.tutor.platform.vo.WaitlistSlotVO;
import com.tutor.platform.vo.WaitlistVO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DuplicateKeyException;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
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
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class WaitlistCoverageTest {

    private static final Long STUDENT_ID = 4L;
    private static final Long TUTOR_USER_ID = 2L;
    private static final Long TUTOR_ID = 1L;

    private WaitlistMapper waitlistMapper;
    private AppointmentMapper appointmentMapper;
    private TutorMapper tutorMapper;
    private UserMapper userMapper;
    private SubjectMapper subjectMapper;
    private MessageService messageService;
    private WaitlistProperties props;
    private com.tutor.platform.service.TutorAvailabilityService tutorAvailabilityService;
    private WaitlistServiceImpl service;

    @BeforeEach
    void setUp() {
        waitlistMapper = mock(WaitlistMapper.class);
        appointmentMapper = mock(AppointmentMapper.class);
        tutorMapper = mock(TutorMapper.class);
        userMapper = mock(UserMapper.class);
        subjectMapper = mock(SubjectMapper.class);
        messageService = mock(MessageService.class);
        tutorAvailabilityService = mock(com.tutor.platform.service.TutorAvailabilityService.class);
        org.mockito.Mockito.lenient().when(
                tutorAvailabilityService.isAvailable(anyLong(), any(LocalDate.class), anyString())).thenReturn(true);
        org.mockito.Mockito.lenient().when(
                tutorAvailabilityService.getAvailableSlots(anyLong(), anyString(), anyString())).thenAnswer(inv -> {
            LocalDate s = LocalDate.parse(inv.getArgument(1));
            LocalDate e = LocalDate.parse(inv.getArgument(2));
            List<com.tutor.platform.vo.TutorSlotVO> out = new java.util.ArrayList<>();
            for (LocalDate d = s; !d.isAfter(e); d = d.plusDays(1)) {
                for (String slot : com.tutor.platform.common.BookingRules.TIME_SLOTS) {
                    out.add(com.tutor.platform.vo.TutorSlotVO.builder().date(d).timeSlot(slot).available(true).build());
                }
            }
            return out;
        });
        props = new WaitlistProperties();
        props.setExpireMinutes(30);
        service = new WaitlistServiceImpl(waitlistMapper, appointmentMapper, tutorMapper,
                userMapper, subjectMapper, messageService, props, tutorAvailabilityService);
    }

    private TutorEntity tutor(Long id, Long userId, Integer status) {
        TutorEntity t = new TutorEntity();
        t.setId(id);
        t.setUserId(userId);
        t.setStatus(status);
        return t;
    }

    private WaitlistEntity waitlist(Long id, Long studentId, Long tutorId, Integer status) {
        WaitlistEntity w = new WaitlistEntity();
        w.setId(id);
        w.setStudentId(studentId);
        w.setTutorId(tutorId);
        w.setAppointDate(LocalDate.now().plusDays(1));
        w.setTimeSlot("09:00-11:00");
        w.setStatus(status);
        w.setCreateTime(LocalDateTime.now().minusMinutes(5));
        return w;
    }

    @Test
    @DisplayName("statusLabel：null/0/1/2/3/4/未知状态")
    void statusLabelAllBranches() {
        assertEquals("未知", WaitlistServiceImpl.statusLabel(null));
        assertEquals("等待中", WaitlistServiceImpl.statusLabel(0));
        assertEquals("已通知", WaitlistServiceImpl.statusLabel(1));
        assertEquals("已转化", WaitlistServiceImpl.statusLabel(2));
        assertEquals("已取消", WaitlistServiceImpl.statusLabel(3));
        assertEquals("已过期", WaitlistServiceImpl.statusLabel(4));
        assertEquals("未知", WaitlistServiceImpl.statusLabel(9));
    }

    @Test
    @DisplayName("join：DTO/参数缺失、非法时段日期、老师不存在/下架/本人、学生冲突、并发重复")
    void joinValidationBranches() {
        assertEquals("请选择家教、日期与时间段",
                assertThrows(BizException.class, () -> service.join(4L, null)).getMessage());
        WaitlistCreateDTO d = new WaitlistCreateDTO();
        assertEquals(400, assertThrows(BizException.class, () -> service.join(4L, d)).getCode());
        d.setTutorId(1L);
        assertEquals(400, assertThrows(BizException.class, () -> service.join(4L, d)).getCode());
        d.setAppointDate(LocalDate.now().plusDays(1));
        assertEquals(400, assertThrows(BizException.class, () -> service.join(4L, d)).getCode());
        d.setTimeSlot(" 24:00-01:00 ");
        assertEquals(400, assertThrows(BizException.class, () -> service.join(4L, d)).getCode());
        d.setTimeSlot(" 09:00-11:00 ");
        d.setAppointDate(LocalDate.now().minusDays(1));
        assertEquals(400, assertThrows(BizException.class, () -> service.join(4L, d)).getCode());
        d.setAppointDate(LocalDate.now().plusDays(1));

        when(tutorMapper.selectById(1L)).thenReturn(null);
        assertEquals("家教信息不存在或未上架",
                assertThrows(BizException.class, () -> service.join(4L, d)).getMessage());
        when(tutorMapper.selectById(1L)).thenReturn(tutor(1L, 2L, null));
        assertEquals(400, assertThrows(BizException.class, () -> service.join(4L, d)).getCode());
        when(tutorMapper.selectById(1L)).thenReturn(tutor(1L, 2L, 0));
        assertEquals(400, assertThrows(BizException.class, () -> service.join(4L, d)).getCode());
        when(tutorMapper.selectById(1L)).thenReturn(tutor(1L, 4L, 1));
        assertEquals("不能预约自己的家教信息",
                assertThrows(BizException.class, () -> service.join(4L, d)).getMessage());

        when(tutorMapper.selectById(1L)).thenReturn(tutor(1L, 2L, 1));
        when(appointmentMapper.countConflict(2L, d.getAppointDate(), "09:00-11:00")).thenReturn(1L);
        when(appointmentMapper.countStudentConflict(4L, d.getAppointDate(), "09:00-11:00", null)).thenReturn(1L);
        assertEquals("你在这个时段已有其他课程，请选择其他时间",
                assertThrows(BizException.class, () -> service.join(4L, d)).getMessage());

        when(appointmentMapper.countStudentConflict(4L, d.getAppointDate(), "09:00-11:00", null)).thenReturn(0L);
        when(waitlistMapper.countActive(4L, 2L, d.getAppointDate(), "09:00-11:00")).thenReturn(0L);
        when(waitlistMapper.insert(any(WaitlistEntity.class))).thenThrow(new DuplicateKeyException("dup"));
        BizException dup = assertThrows(BizException.class, () -> service.join(4L, d));
        assertEquals(409, dup.getCode());
        assertEquals("你已在该时段候补，请勿重复加入", dup.getMessage());
    }

    @Test
    @DisplayName("availableSlots：参数/老师校验，占用记录各种无效筛除，有效记录返回排队人数")
    void availableSlotsBranches() {
        assertEquals("请选择家教", assertThrows(BizException.class, () -> service.availableSlots(4L, null)).getMessage());
        when(tutorMapper.selectById(1L)).thenReturn(null);
        assertEquals(400, assertThrows(BizException.class, () -> service.availableSlots(4L, 1L)).getCode());
        when(tutorMapper.selectById(1L)).thenReturn(tutor(1L, 2L, null));
        assertEquals(400, assertThrows(BizException.class, () -> service.availableSlots(4L, 1L)).getCode());
        when(tutorMapper.selectById(1L)).thenReturn(tutor(1L, 2L, 0));
        assertEquals(400, assertThrows(BizException.class, () -> service.availableSlots(4L, 1L)).getCode());
        when(tutorMapper.selectById(1L)).thenReturn(tutor(1L, 4L, 1));
        assertEquals("不能预约自己的家教信息",
                assertThrows(BizException.class, () -> service.availableSlots(4L, 1L)).getMessage());

        when(tutorMapper.selectById(1L)).thenReturn(tutor(1L, 2L, 1));
        when(appointmentMapper.selectOccupiedSlots(eq(2L), any(LocalDate.class), any(LocalDate.class))).thenReturn(null);
        assertTrue(service.availableSlots(4L, 1L).isEmpty());

        LocalDate today = BookingRules.today();
        LocalDate validDate = today.plusDays(2);
        List<Map<String, Object>> rows = new java.util.ArrayList<>();
        Map<String, Object> nullDate = new HashMap<>();
        nullDate.put("appointDate", null);
        nullDate.put("timeSlot", "09:00-11:00");
        rows.add(nullDate);
        Map<String, Object> nullSlot = new HashMap<>();
        nullSlot.put("appointDate", validDate.toString());
        nullSlot.put("timeSlot", null);
        rows.add(nullSlot);
        rows.add(row(validDate.toString(), "bad-slot"));
        rows.add(row(today.minusDays(1).toString(), "09:00-11:00"));
        rows.add(row(today.plusDays(31).toString(), "09:00-11:00"));
        rows.add(row(validDate.toString(), " 09:00-11:00 "));
        rows.add(row(validDate.toString(), "13:00-15:00"));
        rows.add(row(validDate.toString(), "16:00-18:00"));
        when(appointmentMapper.selectOccupiedSlots(eq(2L), eq(today), eq(today.plusDays(30)))).thenReturn(rows);

        when(appointmentMapper.countStudentConflict(4L, validDate, "09:00-11:00", null)).thenReturn(1L);
        when(appointmentMapper.countStudentConflict(4L, validDate, "13:00-15:00", null)).thenReturn(0L);
        when(appointmentMapper.countStudentConflict(4L, validDate, "16:00-18:00", null)).thenReturn(0L);
        when(waitlistMapper.countActive(4L, 2L, validDate, "13:00-15:00")).thenReturn(1L);
        when(waitlistMapper.countActive(4L, 2L, validDate, "16:00-18:00")).thenReturn(0L);
        when(waitlistMapper.countActiveBySlot(2L, validDate, "16:00-18:00")).thenReturn(3L);

        List<WaitlistSlotVO> slots = service.availableSlots(4L, 1L);
        assertEquals(1, slots.size());
        WaitlistSlotVO vo = slots.get(0);
        assertEquals(1L, vo.getTutorId());
        assertEquals(validDate, vo.getAppointDate());
        assertEquals("16:00-18:00", vo.getTimeSlot());
        assertEquals(3L, vo.getWaitCount());
        assertEquals(3L, vo.getQueueLength());
    }

    private Map<String, Object> row(String date, String slot) {
        Map<String, Object> m = new HashMap<>();
        m.put("appointDate", date);
        m.put("timeSlot", slot);
        return m;
    }

    @Test
    @DisplayName("availableSlots：一次批量取可授课时间过滤不可授课/缺失/脏项（无N+1），null 或全不可用返回空列表")
    void availableSlotsFiltersUnavailableByBatch() {
        LocalDate today = BookingRules.today();
        LocalDate d = today.plusDays(2);
        when(tutorMapper.selectById(1L)).thenReturn(tutor(1L, 2L, 1));
        List<Map<String, Object>> rows = List.of(
                row(d.toString(), "09:00-11:00"),
                row(d.toString(), "13:00-15:00"),
                row(d.toString(), "16:00-18:00"));
        when(appointmentMapper.selectOccupiedSlots(2L, today, today.plusDays(30))).thenReturn(rows);
        List<com.tutor.platform.vo.TutorSlotVO> slots = new java.util.ArrayList<>();
        slots.add(null);
        slots.add(com.tutor.platform.vo.TutorSlotVO.builder().date(null).timeSlot("09:00-11:00").available(true).build());
        slots.add(com.tutor.platform.vo.TutorSlotVO.builder().date(d).timeSlot(null).available(true).build());
        slots.add(com.tutor.platform.vo.TutorSlotVO.builder().date(d).timeSlot("09:00-11:00").available(false).build());
        slots.add(com.tutor.platform.vo.TutorSlotVO.builder().date(d).timeSlot("13:00-15:00").available(true).build());
        // 16:00-18:00 在返回中缺失 → 视为不可授课
        when(tutorAvailabilityService.getAvailableSlots(2L, today.toString(), today.plusDays(30).toString()))
                .thenReturn(slots);
        when(appointmentMapper.countStudentConflict(4L, d, "13:00-15:00", null)).thenReturn(0L);
        when(waitlistMapper.countActive(4L, 2L, d, "13:00-15:00")).thenReturn(0L);
        when(waitlistMapper.countActiveBySlot(2L, d, "13:00-15:00")).thenReturn(2L);

        List<WaitlistSlotVO> result = service.availableSlots(4L, 1L);

        assertEquals(1, result.size());
        assertEquals("13:00-15:00", result.get(0).getTimeSlot());
        assertEquals(2L, result.get(0).getQueueLength());
        verify(tutorAvailabilityService, times(1))
                .getAvailableSlots(2L, today.toString(), today.plusDays(30).toString());
        verify(tutorAvailabilityService, never()).isAvailable(anyLong(), any(LocalDate.class), anyString());
        verify(appointmentMapper, never()).countStudentConflict(4L, d, "09:00-11:00", null);
        verify(appointmentMapper, never()).countStudentConflict(4L, d, "16:00-18:00", null);

        // getAvailableSlots 返回 null：全部按不可授课处理，返回空列表且不抛异常
        when(tutorAvailabilityService.getAvailableSlots(2L, today.toString(), today.plusDays(30).toString()))
                .thenReturn(null);
        assertTrue(service.availableSlots(4L, 1L).isEmpty());

        // 占用行为空时提前返回，不调用可授课查询
        when(appointmentMapper.selectOccupiedSlots(2L, today, today.plusDays(30))).thenReturn(List.of());
        assertTrue(service.availableSlots(4L, 1L).isEmpty());
        verify(tutorAvailabilityService, times(2))
                .getAvailableSlots(2L, today.toString(), today.plusDays(30).toString());
    }

    @Test
    @DisplayName("onSlotReleased 不可授课：活动候补 null/空/脏行/cancelIfActive=0 安全跳过，仅成功取消才通知")
    void onSlotReleasedUnavailableDirtyBranches() {
        LocalDate date = LocalDate.now().plusDays(1);
        when(tutorAvailabilityService.isAvailable(2L, date, "09:00-11:00")).thenReturn(false);
        when(waitlistMapper.selectActiveBySlot(2L, date, "09:00-11:00")).thenReturn(null);
        service.onSlotReleased(2L, date, "09:00-11:00");
        when(waitlistMapper.selectActiveBySlot(2L, date, "09:00-11:00")).thenReturn(List.of());
        service.onSlotReleased(2L, date, "09:00-11:00");
        verifyNoInteractions(messageService);

        WaitlistEntity nullId = new WaitlistEntity();
        nullId.setStudentId(10L);
        WaitlistEntity nullStudent = new WaitlistEntity();
        nullStudent.setId(2L);
        WaitlistEntity notCancelled = new WaitlistEntity();
        notCancelled.setId(3L);
        notCancelled.setStudentId(12L);
        WaitlistEntity cancelled = new WaitlistEntity();
        cancelled.setId(4L);
        cancelled.setStudentId(13L);
        when(waitlistMapper.selectActiveBySlot(2L, date, "09:00-11:00"))
                .thenReturn(Arrays.asList(null, nullId, nullStudent, notCancelled, cancelled));
        when(waitlistMapper.cancelIfActive(3L)).thenReturn(0);
        when(waitlistMapper.cancelIfActive(4L)).thenReturn(1);
        doThrow(new RuntimeException("send fail"))
                .when(messageService).send(anyLong(), anyLong(), anyInt(), anyString());

        service.onSlotReleased(2L, date, "09:00-11:00");

        verify(waitlistMapper).cancelIfActive(3L);
        verify(waitlistMapper).cancelIfActive(4L);
        verify(waitlistMapper, never()).cancelIfActive(2L);
        verify(messageService, times(1)).send(eq(0L), eq(13L), eq(3),
                org.mockito.ArgumentMatchers.contains("已取消"));
        verify(waitlistMapper, never()).selectWaiting(anyLong(), any(), anyString());
    }

    @Test
    @DisplayName("my/tutorList：空结果、非管理员强制看自己、管理员按指定老师查询、VO 缺失关联回退与队列序号")
    void myAndTutorListMapping() {
        when(waitlistMapper.selectByStudent(4L)).thenReturn(null);
        assertTrue(service.my(4L).isEmpty());

        WaitlistEntity w0 = waitlist(1L, 4L, 2L, 0);
        WaitlistEntity w1 = waitlist(2L, null, 2L, 1);
        WaitlistEntity w2 = waitlist(3L, 5L, 999L, 2);
        WaitlistEntity w3 = waitlist(4L, 6L, null, null);
        when(waitlistMapper.selectByStudent(4L)).thenReturn(List.of(w0, w1, w2, w3));

        UserEntity tutorUser = new UserEntity();
        tutorUser.setId(2L);
        tutorUser.setRealName("王老师");
        TutorEntity tutorEntity = new TutorEntity();
        tutorEntity.setId(10L);
        tutorEntity.setUserId(2L);
        tutorEntity.setSubjectId(7L);
        TutorEntity duplicateTutor = new TutorEntity();
        duplicateTutor.setId(9L);
        duplicateTutor.setUserId(2L);
        duplicateTutor.setSubjectId(8L);
        SubjectEntity subject = new SubjectEntity();
        subject.setId(7L);
        subject.setName("数学");
        when(userMapper.selectBatchIds(any())).thenReturn(List.of(tutorUser));
        when(tutorMapper.selectList(any())).thenReturn(List.of(tutorEntity, duplicateTutor));
        when(subjectMapper.selectBatchIds(any())).thenReturn(List.of(subject));
        when(waitlistMapper.countAhead(eq(2L), any(), eq("09:00-11:00"), any(), eq(1L))).thenReturn(1L);
        when(waitlistMapper.countAhead(eq(2L), any(), eq("09:00-11:00"), any(), eq(2L))).thenReturn(2L);

        List<WaitlistVO> mine = service.my(4L);
        assertEquals(4, mine.size());
        WaitlistVO first = mine.get(0);
        assertEquals(10L, first.getTutorId());
        assertEquals(2L, first.getTutorUserId());
        assertEquals("王老师", first.getTutorName());
        assertEquals("数学", first.getSubjectName());
        assertEquals("等待中", first.getStatusLabel());
        assertEquals(1, first.getQueuePosition());
        assertNull(first.getStudentName(), "my 列表不展示学生名");

        assertEquals("已通知", mine.get(1).getStatusLabel());
        assertEquals(2, mine.get(1).getQueuePosition());
        assertNull(mine.get(2).getTutorId());
        assertNull(mine.get(2).getTutorName());
        assertNull(mine.get(2).getSubjectName());
        assertEquals("已转化", mine.get(2).getStatusLabel());
        assertNull(mine.get(2).getQueuePosition());
        assertEquals("未知", mine.get(3).getStatusLabel());
        assertNull(mine.get(3).getQueuePosition());
        verify(waitlistMapper, never()).countAhead(any(), any(), any(), any(), eq(3L));

        // 管理员可指定老师查询；非管理员忽略传入的 tutorUserId，只查自己
        when(waitlistMapper.selectQueue(2L)).thenReturn(List.of(w0));
        when(waitlistMapper.selectQueue(4L)).thenReturn(List.of());
        assertEquals(1, service.tutorList(4L, UserContext.ROLE_ADMIN, 2L).size());
        assertTrue(service.tutorList(4L, null, 2L).isEmpty());
        assertTrue(service.tutorList(4L, 2, 2L).isEmpty());
        verify(waitlistMapper, times(2)).selectQueue(4L);
    }

    @Test
    @DisplayName("toVOs：学生名映射（includeStudent=true）与缺失用户/学生回退；无 tutor 关联时不查批次")
    void tutorListStudentMappingAndMissingTutor() {
        WaitlistEntity w1 = waitlist(1L, 4L, 2L, 0);
        WaitlistEntity w2 = waitlist(2L, null, 2L, 0);
        WaitlistEntity w3 = waitlist(3L, 99L, 2L, 0);
        when(waitlistMapper.selectQueue(2L)).thenReturn(List.of(w1, w2, w3));
        UserEntity tutorUser = new UserEntity();
        tutorUser.setId(2L);
        tutorUser.setRealName(null);
        UserEntity student = new UserEntity();
        student.setId(4L);
        student.setRealName("李同学");
        when(userMapper.selectBatchIds(List.of(2L))).thenReturn(List.of(tutorUser));
        when(tutorMapper.selectList(any())).thenReturn(List.of());
        when(userMapper.selectBatchIds(List.of(4L, 99L))).thenReturn(List.of(student));
        when(waitlistMapper.countAhead(any(), any(), any(), any(), anyLong())).thenReturn(1L);

        List<WaitlistVO> result = service.tutorList(2L, UserContext.ROLE_TUTOR, null);
        assertEquals(3, result.size());
        assertNull(result.get(0).getTutorId());
        assertNull(result.get(0).getTutorName());
        assertNull(result.get(0).getSubjectName());
        assertEquals("李同学", result.get(0).getStudentName());
        assertNull(result.get(1).getStudentName());
        assertNull(result.get(2).getStudentName());

        WaitlistEntity allMissing = new WaitlistEntity();
        allMissing.setId(5L);
        allMissing.setTutorId(null);
        allMissing.setStatus(0);
        when(waitlistMapper.selectQueue(2L)).thenReturn(List.of(allMissing));
        List<WaitlistVO> emptyLookups = service.tutorList(2L, UserContext.ROLE_TUTOR, null);
        assertEquals(1, emptyLookups.size());
        assertNull(emptyLookups.get(0).getTutorName());
        verify(userMapper, never()).selectBatchIds(List.of());
    }

    @Test
    @DisplayName("cancel：null/不存在 404；非本人 403；状态 null/非法 400；CAS 失败 400；已通知取消顺延且异常吞掉")
    void cancelAllBranches() {
        assertEquals(404, assertThrows(BizException.class, () -> service.cancel(4L, null)).getCode());
        when(waitlistMapper.selectById(9L)).thenReturn(null);
        assertEquals(404, assertThrows(BizException.class, () -> service.cancel(4L, 9L)).getCode());

        WaitlistEntity other = waitlist(1L, 99L, 2L, 0);
        when(waitlistMapper.selectById(1L)).thenReturn(other);
        assertEquals(403, assertThrows(BizException.class, () -> service.cancel(4L, 1L)).getCode());

        WaitlistEntity nullStatus = waitlist(2L, 4L, 2L, null);
        when(waitlistMapper.selectById(2L)).thenReturn(nullStatus);
        assertEquals(400, assertThrows(BizException.class, () -> service.cancel(4L, 2L)).getCode());
        WaitlistEntity invalidStatus = waitlist(3L, 4L, 2L, 3);
        when(waitlistMapper.selectById(3L)).thenReturn(invalidStatus);
        assertEquals(400, assertThrows(BizException.class, () -> service.cancel(4L, 3L)).getCode());

        WaitlistEntity waiting = waitlist(4L, 4L, 2L, 0);
        when(waitlistMapper.selectById(4L)).thenReturn(waiting);
        when(waitlistMapper.cancelOwn(4L, 4L)).thenReturn(0);
        assertEquals("候补状态已变化，请刷新后重试",
                assertThrows(BizException.class, () -> service.cancel(4L, 4L)).getMessage());

        when(waitlistMapper.cancelOwn(4L, 4L)).thenReturn(1);
        service.cancel(4L, 4L);
        verify(appointmentMapper, never()).countConflict(anyLong(), any(), anyString());

        WaitlistEntity notified = waitlist(5L, 4L, 2L, 1);
        when(waitlistMapper.selectById(5L)).thenReturn(notified);
        when(waitlistMapper.cancelOwn(5L, 4L)).thenReturn(1);
        when(appointmentMapper.countConflict(2L, notified.getAppointDate(), "09:00-11:00")).thenReturn(0L);
        when(waitlistMapper.selectWaiting(2L, notified.getAppointDate(), "09:00-11:00")).thenThrow(new RuntimeException("db"));
        service.cancel(4L, 5L);
        verify(appointmentMapper).countConflict(2L, notified.getAppointDate(), "09:00-11:00");
    }

    @Test
    @DisplayName("onSlotReleased：null 参数/时段仍占用/无等待者直接返回；队首 CAS 成功发送消息，老师名缺失回退")
    void onSlotReleasedBranches() {
        LocalDate date = LocalDate.now().plusDays(1);
        service.onSlotReleased(null, date, "09:00-11:00");
        service.onSlotReleased(2L, null, "09:00-11:00");
        service.onSlotReleased(2L, date, null);
        verifyNoInteractions(appointmentMapper, waitlistMapper, userMapper, messageService);

        when(appointmentMapper.countConflict(2L, date, "09:00-11:00")).thenReturn(1L);
        service.onSlotReleased(2L, date, "09:00-11:00");
        verify(waitlistMapper, never()).selectWaiting(anyLong(), any(), anyString());

        when(appointmentMapper.countConflict(2L, date, "09:00-11:00")).thenReturn(0L);
        when(waitlistMapper.selectWaiting(2L, date, "09:00-11:00")).thenReturn(null);
        service.onSlotReleased(2L, date, "09:00-11:00");
        when(waitlistMapper.selectWaiting(2L, date, "09:00-11:00")).thenReturn(List.of());
        service.onSlotReleased(2L, date, "09:00-11:00");

        WaitlistEntity head = waitlist(1L, 10L, 2L, 0);
        when(waitlistMapper.selectWaiting(2L, date, "09:00-11:00")).thenReturn(List.of(head));
        when(userMapper.selectById(2L)).thenReturn(null);
        when(waitlistMapper.markNotifiedIfWaiting(eq(1L), any(LocalDateTime.class), any(LocalDateTime.class))).thenReturn(1);
        service.onSlotReleased(2L, date, "09:00-11:00");
        verify(messageService).send(eq(0L), eq(10L), eq(3), org.mockito.ArgumentMatchers.contains("老师 " + date));

        WaitlistEntity head2 = waitlist(2L, 11L, 2L, 0);
        when(waitlistMapper.selectWaiting(2L, date, "09:00-11:00")).thenReturn(List.of(head2));
        UserEntity blankName = new UserEntity();
        blankName.setId(2L);
        blankName.setRealName("  ");
        when(userMapper.selectById(2L)).thenReturn(blankName);
        when(waitlistMapper.markNotifiedIfWaiting(eq(2L), any(LocalDateTime.class), any(LocalDateTime.class))).thenReturn(0);
        service.onSlotReleased(2L, date, "09:00-11:00");

        WaitlistEntity head3 = waitlist(3L, 12L, 2L, 0);
        when(waitlistMapper.selectWaiting(2L, date, "09:00-11:00")).thenReturn(List.of(head3));
        UserEntity named = new UserEntity();
        named.setId(2L);
        named.setRealName("张老师");
        when(userMapper.selectById(2L)).thenReturn(named);
        when(waitlistMapper.markNotifiedIfWaiting(eq(3L), any(LocalDateTime.class), any(LocalDateTime.class)))
                .thenThrow(new DuplicateKeyException("uk"));
        service.onSlotReleased(2L, date, "09:00-11:00");

        org.mockito.Mockito.doReturn(1).when(waitlistMapper)
                .markNotifiedIfWaiting(eq(3L), any(LocalDateTime.class), any(LocalDateTime.class));
        doThrow(new RuntimeException("send fail")).when(messageService).send(anyLong(), anyLong(), anyInt(), anyString());
        service.onSlotReleased(2L, date, "09:00-11:00");
        verify(messageService, times(1)).send(eq(0L), eq(12L), eq(3), org.mockito.ArgumentMatchers.contains("张老师 " + date));
    }

    @Test
    @DisplayName("onOrderCreated：null 参数直接返回；转化/作废任一命中执行；均为 0 也安全")
    void onOrderCreatedBranches() {
        LocalDate date = LocalDate.now().plusDays(1);
        service.onOrderCreated(null, 2L, date, "09:00-11:00");
        service.onOrderCreated(4L, null, date, "09:00-11:00");
        service.onOrderCreated(4L, 2L, null, "09:00-11:00");
        service.onOrderCreated(4L, 2L, date, null);
        verifyNoInteractions(waitlistMapper);

        when(waitlistMapper.markConverted(4L, 2L, date, "09:00-11:00")).thenReturn(1);
        when(waitlistMapper.supersedeOtherNotified(4L, 2L, date, "09:00-11:00")).thenReturn(0);
        service.onOrderCreated(4L, 2L, date, "09:00-11:00");

        when(waitlistMapper.markConverted(4L, 2L, date, "09:00-11:00")).thenReturn(0);
        when(waitlistMapper.supersedeOtherNotified(4L, 2L, date, "09:00-11:00")).thenReturn(2);
        service.onOrderCreated(4L, 2L, date, "09:00-11:00");

        when(waitlistMapper.supersedeOtherNotified(4L, 2L, date, "09:00-11:00")).thenReturn(0);
        service.onOrderCreated(4L, 2L, date, "09:00-11:00");
        verify(waitlistMapper, times(3)).markConverted(4L, 2L, date, "09:00-11:00");
    }

    @Test
    @DisplayName("expireOnce：null now/空结果返回 0；CAS 成功计数并顺延；单条异常不影响后续")
    void expireOnceBranches() {
        when(waitlistMapper.selectExpired(any())).thenReturn(null);
        assertEquals(0, service.expireOnce(null));
        when(waitlistMapper.selectExpired(any())).thenReturn(List.of());
        assertEquals(0, service.expireOnce(LocalDateTime.now()));

        WaitlistEntity w1 = waitlist(1L, 10L, null, 1);
        WaitlistEntity w2 = waitlist(2L, 11L, 2L, 1);
        WaitlistEntity w3 = waitlist(3L, 12L, 2L, 1);
        w3.setTimeSlot("13:00-15:00");
        when(waitlistMapper.selectExpired(any())).thenReturn(List.of(w1, w2, w3));
        when(waitlistMapper.markExpiredIfNotified(1L)).thenReturn(1);
        when(waitlistMapper.markExpiredIfNotified(2L)).thenReturn(1);
        when(waitlistMapper.markExpiredIfNotified(3L)).thenReturn(1);
        when(appointmentMapper.countConflict(2L, w2.getAppointDate(), "09:00-11:00")).thenThrow(new RuntimeException("boom"));
        when(appointmentMapper.countConflict(2L, w3.getAppointDate(), "13:00-15:00")).thenReturn(1L);

        assertEquals(3, service.expireOnce(LocalDateTime.now()));
        verify(waitlistMapper).markExpiredIfNotified(3L);
        verify(appointmentMapper).countConflict(2L, w3.getAppointDate(), "13:00-15:00");

        when(waitlistMapper.selectExpired(any())).thenReturn(List.of(w1));
        when(waitlistMapper.markExpiredIfNotified(1L)).thenReturn(0);
        assertEquals(0, service.expireOnce(LocalDateTime.now()));
    }

    @Test
    @DisplayName("scheduledExpire：关闭不扫描；启用时扫描并吞掉异常")
    void scheduledExpireBranches() {
        props.setEnabled(false);
        when(waitlistMapper.selectExpired(any())).thenReturn(List.of());
        service.scheduledExpire();
        verifyNoInteractions(waitlistMapper);

        props.setEnabled(true);
        service.scheduledExpire();
        verify(waitlistMapper, times(1)).selectExpired(any());

        WaitlistEntity w = waitlist(1L, 10L, null, 1);
        when(waitlistMapper.selectExpired(any())).thenReturn(List.of(w));
        when(waitlistMapper.markExpiredIfNotified(1L)).thenReturn(1);
        service.scheduledExpire();
        verify(waitlistMapper).markExpiredIfNotified(1L);

        when(waitlistMapper.selectExpired(any())).thenThrow(new RuntimeException("scan fail"));
        service.scheduledExpire();
        verify(waitlistMapper, times(3)).selectExpired(any());
    }
}