package com.tutor.platform.service.impl;

import com.tutor.platform.common.BizException;
import com.tutor.platform.common.CacheEvictor;
import com.tutor.platform.common.CreditRules;
import com.tutor.platform.dto.ComplaintCreateDTO;
import com.tutor.platform.entity.AppointmentEntity;
import com.tutor.platform.entity.ComplaintEntity;
import com.tutor.platform.entity.SubjectEntity;
import com.tutor.platform.entity.TutorEntity;
import com.tutor.platform.entity.TutorViolationEntity;
import com.tutor.platform.entity.UserEntity;
import com.tutor.platform.mapper.AppointmentMapper;
import com.tutor.platform.mapper.ComplaintMapper;
import com.tutor.platform.mapper.SubjectMapper;
import com.tutor.platform.mapper.TutorMapper;
import com.tutor.platform.mapper.TutorViolationMapper;
import com.tutor.platform.mapper.UserMapper;
import com.tutor.platform.service.MessageService;
import com.tutor.platform.service.PenaltyService;
import com.tutor.platform.vo.BillItemVO;
import com.tutor.platform.vo.BillVO;
import com.tutor.platform.vo.ComplaintVO;
import com.tutor.platform.vo.TutorViolationVO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;
import org.springframework.core.io.Resource;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.multipart.MultipartFile;

import java.io.File;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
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
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class GovernanceCoverageTest {

    @TempDir
    Path tempDir;

    private AppointmentMapper appointmentMapper;
    private TutorMapper tutorMapper;
    private UserMapper userMapper;
    private SubjectMapper subjectMapper;
    private ComplaintMapper complaintMapper;
    private TutorViolationMapper violationMapper;
    private MessageService messageService;
    private CacheEvictor cacheEvictor;
    private PenaltyService penaltyService;
    private GovernanceServiceImpl service;

    @BeforeEach
    void setUp() {
        appointmentMapper = mock(AppointmentMapper.class);
        tutorMapper = mock(TutorMapper.class);
        userMapper = mock(UserMapper.class);
        subjectMapper = mock(SubjectMapper.class);
        complaintMapper = mock(ComplaintMapper.class);
        violationMapper = mock(TutorViolationMapper.class);
        messageService = mock(MessageService.class);
        cacheEvictor = mock(CacheEvictor.class);
        penaltyService = mock(PenaltyService.class);
        service = new GovernanceServiceImpl(appointmentMapper, tutorMapper, userMapper, subjectMapper,
                complaintMapper, violationMapper, messageService, cacheEvictor, penaltyService);
        ReflectionTestUtils.setField(service, "uploadDir", tempDir.toString());
    }

    private TutorEntity tutor(Long id, Long userId, Integer credit, Integer violationCount, BigDecimal price) {
        TutorEntity t = new TutorEntity();
        t.setId(id);
        t.setUserId(userId);
        t.setCreditScore(credit);
        t.setViolationCount(violationCount);
        t.setPrice(price);
        return t;
    }

    private UserEntity user(Long id, String name) {
        UserEntity u = new UserEntity();
        u.setId(id);
        u.setRealName(name);
        return u;
    }

    private SubjectEntity subject(Long id, String name) {
        SubjectEntity s = new SubjectEntity();
        s.setId(id);
        s.setName(name);
        return s;
    }

    private AppointmentEntity appt(Long id, String orderNo, Long studentId, Long tutorId, Long subjectId,
                                   LocalDate date, String slot, String price, Integer status) {
        AppointmentEntity a = new AppointmentEntity();
        a.setId(id);
        a.setOrderNo(orderNo);
        a.setStudentId(studentId);
        a.setTutorId(tutorId);
        a.setSubjectId(subjectId);
        a.setAppointDate(date);
        a.setTimeSlot(slot);
        a.setTotalPrice(price == null ? null : new BigDecimal(price));
        a.setStatus(status);
        return a;
    }

    private ComplaintCreateDTO complaintDto(Long tutorId, String content) {
        ComplaintCreateDTO d = new ComplaintCreateDTO();
        d.setTutorId(tutorId);
        d.setContent(content);
        d.setType(1);
        return d;
    }

    private ComplaintEntity complaint(Long id, Long complainantId, Long tutorId, Long orderId, Integer type,
                                      Integer status) {
        ComplaintEntity c = new ComplaintEntity();
        c.setId(id);
        c.setComplainantId(complainantId);
        c.setTutorId(tutorId);
        c.setOrderId(orderId);
        c.setType(type);
        c.setContent("投诉内容");
        c.setStatus(status);
        return c;
    }

    private TutorViolationEntity violation(Long id, Long tutorId, Integer type, Integer status, Integer deduct,
                                           Long operatorId) {
        TutorViolationEntity v = new TutorViolationEntity();
        v.setId(id);
        v.setTutorId(tutorId);
        v.setType(type);
        v.setStatus(status);
        v.setDeduct(deduct);
        v.setOperatorId(operatorId);
        v.setReason("原因");
        return v;
    }

    @Test
    @DisplayName("slotMinutes：空/无连接符/正常/跨小时/负时长/解析失败均按规则返回")
    void slotMinutesBranches() {
        assertEquals(120, GovernanceServiceImpl.slotMinutes(null));
        assertEquals(120, GovernanceServiceImpl.slotMinutes("09:00"));
        assertEquals(120, GovernanceServiceImpl.slotMinutes("08:00-10:00"));
        assertEquals(60, GovernanceServiceImpl.slotMinutes(" 08:30 - 09:45 "));
        assertEquals(120, GovernanceServiceImpl.slotMinutes("10:00-08:00"));
        assertEquals(120, GovernanceServiceImpl.slotMinutes("bad-slot"));
        assertEquals(120, GovernanceServiceImpl.slotMinutes("10:00-abc"));
    }

    @Test
    @DisplayName("标签工具：投诉类型/状态/订单状态/违规类型全分支")
    void labelHelpers() {
        assertEquals("其他", GovernanceServiceImpl.typeLabel(null));
        assertEquals("爽约", GovernanceServiceImpl.typeLabel(1));
        assertEquals("私改价格", GovernanceServiceImpl.typeLabel(2));
        assertEquals("骚扰辱骂", GovernanceServiceImpl.typeLabel(3));
        assertEquals("虚假信息", GovernanceServiceImpl.typeLabel(4));
        assertEquals("其他", GovernanceServiceImpl.typeLabel(9));

        assertEquals("未知", GovernanceServiceImpl.statusLabel(null));
        assertEquals("待处理", GovernanceServiceImpl.statusLabel(0));
        assertEquals("成立", GovernanceServiceImpl.statusLabel(1));
        assertEquals("驳回", GovernanceServiceImpl.statusLabel(2));
        assertEquals("未知", GovernanceServiceImpl.statusLabel(9));

        assertEquals("未知", GovernanceServiceImpl.statusName(null));
        assertEquals("待确认", GovernanceServiceImpl.statusName(0));
        assertEquals("已预约", GovernanceServiceImpl.statusName(1));
        assertEquals("授课中", GovernanceServiceImpl.statusName(2));
        assertEquals("已完成", GovernanceServiceImpl.statusName(3));
        assertEquals("已取消", GovernanceServiceImpl.statusName(4));
        assertEquals("已拒绝", GovernanceServiceImpl.statusName(5));
        assertEquals("未知", GovernanceServiceImpl.statusName(9));

        assertEquals("其他", GovernanceServiceImpl.violationTypeLabel(null));
        assertEquals("投诉成立", GovernanceServiceImpl.violationTypeLabel(1));
        assertEquals("超时未确认", GovernanceServiceImpl.violationTypeLabel(2));
        assertEquals("频繁拒绝", GovernanceServiceImpl.violationTypeLabel(3));
        assertEquals("低分评价", GovernanceServiceImpl.violationTypeLabel(4));
        assertEquals("其他", GovernanceServiceImpl.violationTypeLabel(9));
    }

    @Test
    @DisplayName("bill：月份 null/非法 400；空订单返回全 0 且不查老师/用户/科目")
    void billMonthAndEmptyOrders() {
        assertEquals(400, assertThrows(BizException.class, () -> service.bill(2L, null)).getCode());
        assertEquals(400, assertThrows(BizException.class, () -> service.bill(2L, "2026-1")).getCode());
        when(appointmentMapper.selectList(any())).thenReturn(List.of());

        BillVO bill = service.bill(2L, "2026-11");
        assertEquals("2026-11", bill.getMonth());
        assertEquals(0, bill.getFinishedCount());
        assertEquals(0, bill.getFinishedMinutes());
        assertEquals(0, BigDecimal.ZERO.compareTo(bill.getTotalAmount()));
        assertEquals(0, bill.getPendingCount());
        assertTrue(bill.getItems().isEmpty());
        verifyNoInteractions(tutorMapper, userMapper, subjectMapper);
    }

    @Test
    @DisplayName("bill：去重/空行/无 id 按订单号去重/null 状态/缺价格/学生与科目回退与脱敏")
    void billDedupAndAggregationBranches() {
        AppointmentEntity o1 = appt(1L, "A1", 4L, 2L, 2L, LocalDate.of(2026, 11, 20), "08:00-10:00", null, 3);
        AppointmentEntity dupId = appt(1L, "A1-DUP", 4L, 2L, 2L, LocalDate.of(2026, 11, 21), "09:00-11:00", "99", 3);
        AppointmentEntity o2 = appt(null, "B2", 5L, 2L, null, null, "bad", null, 1);
        AppointmentEntity dupNo = appt(null, "B2", 5L, 2L, null, LocalDate.of(2026, 11, 22), "09:00-11:00", null, 1);
        AppointmentEntity o3 = appt(null, "C3", 4L, 2L, 2L, LocalDate.of(2026, 11, 23), "10:00-08:00", "100", 5);
        AppointmentEntity noIdNoOrderNo = appt(null, null, 4L, 2L, 2L, LocalDate.of(2026, 11, 24), "09:00-11:00", "50", 0);
        AppointmentEntity o5 = appt(5L, "D5", null, 2L, null, LocalDate.of(2026, 11, 25), "19:00-21:00", null, null);
        when(appointmentMapper.selectList(any())).thenReturn(
                Arrays.asList(null, o1, dupId, o2, dupNo, o3, noIdNoOrderNo, o5));
        when(tutorMapper.selectList(any())).thenReturn(List.of(
                tutor(1L, 2L, 100, 0, new BigDecimal("120.00"))));
        when(userMapper.selectBatchIds(any())).thenReturn(List.of(user(4L, "张同学")));
        when(subjectMapper.selectBatchIds(any())).thenReturn(List.of(subject(2L, "数学")));

        BillVO bill = service.bill(2L, "2026-11");

        assertEquals(1, bill.getFinishedCount());
        assertEquals(120, bill.getFinishedMinutes());
        assertEquals(0, BigDecimal.ZERO.compareTo(bill.getTotalAmount()));
        assertEquals(1, bill.getPendingCount());
        assertEquals(4, bill.getItems().size());
        BillItemVO first = bill.getItems().get(0);
        assertEquals(new BigDecimal("120.00"), first.getUnitPrice());
        assertEquals("张**", first.getStudentName());
        assertEquals("数学", first.getSubjectName());
        assertEquals("2026-11-20", first.getAppointDate());
        assertEquals(120, first.getDurationMinutes());
        assertEquals("已完成", first.getStatusName());
        BillItemVO second = bill.getItems().get(1);
        assertEquals("B2", second.getOrderNo());
        assertEquals("", second.getStudentName());
        assertEquals("", second.getSubjectName());
        assertNull(second.getAppointDate());
        assertEquals(120, second.getDurationMinutes());
        assertEquals("已预约", second.getStatusName());
        BillItemVO third = bill.getItems().get(2);
        assertEquals("已拒绝", third.getStatusName());
        assertEquals("张**", third.getStudentName());
        assertEquals(new BigDecimal("100"), third.getAmount());
        BillItemVO fourth = bill.getItems().get(3);
        assertEquals("D5", fourth.getOrderNo());
        assertEquals("", fourth.getStudentName());
        assertEquals("未知", fourth.getStatusName());
    }

    @Test
    @DisplayName("bill：老师资费缺失/null 时单价按 0 处理")
    void billUnitPriceFallback() {
        AppointmentEntity o = appt(1L, "A1", null, 2L, null, LocalDate.of(2026, 11, 20), "09:00-11:00", "88", null);
        when(appointmentMapper.selectList(any())).thenReturn(List.of(o));
        when(tutorMapper.selectList(any())).thenReturn(List.of());
        BillVO noTutor = service.bill(2L, "2026-11");
        assertEquals(0, BigDecimal.ZERO.compareTo(noTutor.getItems().get(0).getUnitPrice()));

        when(tutorMapper.selectList(any())).thenReturn(List.of(
                tutor(1L, 2L, 100, 0, null)));
        BillVO nullPrice = service.bill(2L, "2026-11");
        assertEquals(0, BigDecimal.ZERO.compareTo(nullPrice.getItems().get(0).getUnitPrice()));
    }

    @Test
    @DisplayName("billCsv：BOM、汇总行、空字段转空串、双引号转义、时长保留 1 位小数")
    void billCsvIncludesBomAndEscaping() {
        AppointmentEntity done = appt(1L, "A\"1,2", 4L, 2L, 2L, LocalDate.of(2026, 11, 20), "08:00-10:00", "120.00", 3);
        AppointmentEntity pending = appt(2L, null, null, 2L, null, null, "09:00-11:00", "80.00", 0);
        when(appointmentMapper.selectList(any())).thenReturn(List.of(done, pending));
        when(tutorMapper.selectList(any())).thenReturn(List.of(
                tutor(1L, 2L, 100, 0, new BigDecimal("120.00"))));
        when(userMapper.selectBatchIds(any())).thenReturn(List.of(user(4L, "张同学")));
        when(subjectMapper.selectBatchIds(any())).thenReturn(List.of(subject(2L, "数\"学,高级")));

        String csv = service.billCsv(2L, "2026-11");

        assertEquals('\uFEFF', csv.charAt(0));
        assertTrue(csv.contains("账期,2026-11\n"));
        assertTrue(csv.contains("已完成节数,1\n"));
        assertTrue(csv.contains("已完成时长(小时),2.0\n"));
        assertTrue(csv.contains("已完成金额(元),120.00\n"));
        assertTrue(csv.contains("未结算订单数,1\n\n"));
        assertTrue(csv.contains("订单号,学生,科目,授课日期,时段,时长(分钟),订单单价(元),订单金额(元),订单状态\n"));
        assertTrue(csv.contains("\"A\"\"1,2\",\"张**\",\"数\"\"学,高级\",\"2026-11-20\",\"08:00-10:00\",120,120.00,120.00,\"已完成\""));
        assertTrue(csv.contains(",\"\",\"\",,\"09:00-11:00\",120,120.00,80.00,\"待确认\""));
    }

    @Test
    @DisplayName("submitComplaint：全部入参校验与订单/老师/重复校验分支")
    void submitComplaintValidationBranches() {
        assertEquals("被投诉老师不能为空",
                assertThrows(BizException.class, () -> service.submitComplaint(4L, null)).getMessage());
        ComplaintCreateDTO noTutor = new ComplaintCreateDTO();
        assertEquals("被投诉老师不能为空",
                assertThrows(BizException.class, () -> service.submitComplaint(4L, noTutor)).getMessage());
        assertEquals("不能投诉自己",
                assertThrows(BizException.class, () -> service.submitComplaint(2L, complaintDto(2L, "x"))).getMessage());
        assertEquals("请填写投诉说明",
                assertThrows(BizException.class, () -> service.submitComplaint(4L, complaintDto(2L, null))).getMessage());
        assertEquals("投诉说明不能超过500字",
                assertThrows(BizException.class, () -> service.submitComplaint(4L, complaintDto(2L, "字".repeat(501)))).getMessage());

        ComplaintCreateDTO badUrl = complaintDto(2L, "x");
        badUrl.setEvidenceUrl("ftp://evil/a.png");
        assertEquals(400, assertThrows(BizException.class, () -> service.submitComplaint(4L, badUrl)).getCode());
        ComplaintCreateDTO longUrl = complaintDto(2L, "x");
        longUrl.setEvidenceUrl("/api/complaints/evidence/4/" + "a".repeat(240) + ".png");
        assertEquals(400, assertThrows(BizException.class, () -> service.submitComplaint(4L, longUrl)).getCode());

        when(tutorMapper.selectList(any())).thenReturn(List.of());
        assertEquals(404, assertThrows(BizException.class,
                () -> service.submitComplaint(4L, complaintDto(2L, "爽约"))).getCode());

        when(tutorMapper.selectList(any())).thenReturn(List.of(tutor(1L, 2L, 100, 0, null)));
        ComplaintCreateDTO withOrder = complaintDto(2L, "爽约");
        withOrder.setOrderId(50L);
        when(appointmentMapper.selectById(50L)).thenReturn(null);
        assertEquals(403, assertThrows(BizException.class,
                () -> service.submitComplaint(4L, withOrder)).getCode());

        AppointmentEntity others = appt(50L, "O50", 99L, 2L, 2L, null, "09:00-11:00", null, 3);
        when(appointmentMapper.selectById(50L)).thenReturn(others);
        assertEquals(403, assertThrows(BizException.class,
                () -> service.submitComplaint(4L, withOrder)).getCode());

        AppointmentEntity wrongTutor = appt(50L, "O50", 4L, 3L, 2L, null, "09:00-11:00", null, 3);
        when(appointmentMapper.selectById(50L)).thenReturn(wrongTutor);
        assertEquals("订单与老师不匹配",
                assertThrows(BizException.class, () -> service.submitComplaint(4L, withOrder)).getMessage());

        AppointmentEntity own = appt(50L, "O50", 4L, 2L, 2L, null, "09:00-11:00", null, 3);
        when(appointmentMapper.selectById(50L)).thenReturn(own);
        when(complaintMapper.selectCount(any())).thenReturn(null);
        when(complaintMapper.insert(any(ComplaintEntity.class))).thenThrow(new DuplicateKeyException("dup"));
        assertEquals(409, assertThrows(BizException.class,
                () -> service.submitComplaint(4L, withOrder)).getCode());
    }

    @Test
    @DisplayName("submitComplaint：成功默认类型 5、trim 内容、可选证据保留；返回 VO 含脱敏姓名与订单号")
    void submitComplaintSuccessAndVo() {
        when(tutorMapper.selectList(any())).thenReturn(List.of(tutor(1L, 2L, 100, 0, null)));
        when(complaintMapper.selectCount(any())).thenReturn(0L);
        when(complaintMapper.insert(any(ComplaintEntity.class))).thenAnswer(inv -> {
            ComplaintEntity c = inv.getArgument(0);
            c.setId(70L);
            return 1;
        });
        AppointmentEntity order = appt(50L, "ORD50", 4L, 2L, 2L, null, "09:00-11:00", null, 3);
        when(appointmentMapper.selectById(50L)).thenReturn(order);
        when(userMapper.selectById(4L)).thenReturn(user(4L, "张同学"));
        when(userMapper.selectById(2L)).thenReturn(user(2L, "王老师"));
        ComplaintCreateDTO d = new ComplaintCreateDTO();
        d.setTutorId(2L);
        d.setOrderId(50L);
        d.setType(null);
        d.setContent("  迟到  ");
        d.setEvidenceUrl("/api/complaints/evidence/4/abcdef1234567890.jpg");

        ComplaintVO vo = service.submitComplaint(4L, d);

        ArgumentCaptor<ComplaintEntity> captor = ArgumentCaptor.forClass(ComplaintEntity.class);
        verify(complaintMapper).insert(captor.capture());
        assertEquals(5, captor.getValue().getType());
        assertEquals("迟到", captor.getValue().getContent());
        assertEquals(0, captor.getValue().getStatus());
        assertEquals(0, captor.getValue().getDeductScore());
        assertEquals("/api/complaints/evidence/4/abcdef1234567890.jpg", captor.getValue().getEvidenceUrl());
        assertEquals(70L, vo.getId());
        assertEquals("张**", vo.getComplainantName());
        assertEquals("王老师", vo.getTutorName());
        assertEquals("ORD50", vo.getOrderNo());
        assertEquals("其他", vo.getTypeLabel());
        assertEquals("待处理", vo.getStatusLabel());
    }

    @Test
    @DisplayName("submitComplaint：无订单时成功，toVO 不查订单，缺用户回退空串")
    void submitComplaintNoOrderAndMissingUsers() {
        when(tutorMapper.selectList(any())).thenReturn(List.of(tutor(1L, 2L, 100, 0, null)));
        when(complaintMapper.selectCount(any())).thenReturn(0L);
        when(complaintMapper.insert(any(ComplaintEntity.class))).thenAnswer(inv -> {
            ComplaintEntity c = inv.getArgument(0);
            c.setId(71L);
            return 1;
        });
        when(userMapper.selectById(4L)).thenReturn(null);
        when(userMapper.selectById(2L)).thenReturn(user(2L, null));

        ComplaintVO vo = service.submitComplaint(4L, complaintDto(2L, "说明"));

        assertNull(vo.getOrderNo());
        assertEquals("", vo.getComplainantName());
        assertEquals("", vo.getTutorName());
        assertEquals("爽约", vo.getTypeLabel());
        verify(appointmentMapper, never()).selectById(any());
    }

    @Test
    @DisplayName("myComplaints/adminComplaints：null/空列表返回空；批量映射订单号与用户，缺失回退")
    void complaintListsBranches() {
        when(complaintMapper.selectList(any())).thenReturn(null);
        assertTrue(service.myComplaints(4L).isEmpty());
        when(complaintMapper.selectList(any())).thenReturn(List.of());
        assertTrue(service.adminComplaints(0).isEmpty());
        verifyNoInteractions(appointmentMapper, userMapper);

        ComplaintEntity c1 = complaint(1L, 4L, 2L, 50L, 1, 0);
        ComplaintEntity c2 = complaint(2L, null, null, null, null, null);
        when(complaintMapper.selectList(any())).thenReturn(List.of(c1, c2));
        when(appointmentMapper.selectBatchIds(any())).thenReturn(List.of(
                appt(50L, "ORD50", 4L, 2L, 2L, null, "09:00-11:00", null, 3)));
        when(userMapper.selectBatchIds(any())).thenReturn(List.of(user(4L, "张同学"), user(2L, "王老师")));

        List<ComplaintVO> adminAll = service.adminComplaints(null);
        assertEquals(2, adminAll.size());
        assertEquals("ORD50", adminAll.get(0).getOrderNo());
        assertEquals("张**", adminAll.get(0).getComplainantName());
        assertEquals("王老师", adminAll.get(0).getTutorName());
        assertEquals("爽约", adminAll.get(0).getTypeLabel());
        assertEquals("待处理", adminAll.get(0).getStatusLabel());
        ComplaintVO second = adminAll.get(1);
        assertNull(second.getOrderNo());
        assertEquals("", second.getComplainantName());
        assertEquals("", second.getTutorName());
        assertEquals("其他", second.getTypeLabel());
        assertEquals("未知", second.getStatusLabel());

        service.myComplaints(4L);
        verify(complaintMapper, times(4)).selectList(any());
    }

    @Test
    @DisplayName("handleComplaint：null ID/不存在 404；状态 null/已处理 400")
    void handleComplaintInvalid() {
        when(complaintMapper.selectById(null)).thenReturn(null);
        assertEquals("投诉不存在",
                assertThrows(BizException.class, () -> service.handleComplaint(null, true, 10, "x", 1L)).getMessage());
        ComplaintEntity nullStatus = complaint(1L, 4L, 2L, null, 1, null);
        when(complaintMapper.selectById(1L)).thenReturn(nullStatus);
        assertEquals("该投诉已处理，不能重复处理",
                assertThrows(BizException.class, () -> service.handleComplaint(1L, true, 10, "x", 1L)).getMessage());
        verify(complaintMapper, never()).updateById(any(ComplaintEntity.class));
    }

    @Test
    @DisplayName("handleComplaint：成立时扣分默认/下限/上限，当前信用分缺失回退100，通知发送失败吞掉")
    void handleComplaintAcceptDeductAndMessageFailure() {
        handleAccept(1001L, null, 100, 10);
        handleAccept(1002L, 0, null, 10);
        handleAccept(1003L, -5, 40, 10);
        handleAccept(1004L, 80, 60, 50);
        handleAccept(1005L, 10, 100, 10);
        verify(cacheEvictor, times(10)).evictTutorList();
        verify(penaltyService, times(5)).evaluate(eq(2L), any(LocalDateTime.class));
    }

    private void handleAccept(long complaintId, Integer deduct, Integer credit, int expectedDeduct) {
        ComplaintEntity c = complaint(complaintId, 4L, 2L, 50L, 2, 0);
        c.setContent("私改价格");
        when(complaintMapper.selectById(complaintId)).thenReturn(c);
        TutorEntity t = tutor(1L, 2L, credit == null ? null : credit.intValue(), 0, null);
        when(tutorMapper.selectList(any())).thenReturn(List.of(t));
        doThrow(new RuntimeException("send fail")).when(messageService).send(anyLong(), anyLong(), anyInt(), anyString());

        service.handleComplaint(complaintId, true, deduct, " 核实属实 ", 1L);

        assertEquals(1, c.getStatus());
        assertEquals(expectedDeduct, c.getDeductScore());
        assertEquals("核实属实", c.getHandleNote());
        ArgumentCaptor<TutorViolationEntity> vc = ArgumentCaptor.forClass(TutorViolationEntity.class);
        verify(violationMapper, atLeastOnce()).insert(vc.capture());
        assertEquals(expectedDeduct, vc.getValue().getDeduct());
        assertEquals("私改价格：私改价格", vc.getValue().getReason());
        verify(tutorMapper, atLeastOnce()).updateById(any(TutorEntity.class));
    }

    @Test
    @DisplayName("handleComplaint：驳回成功写状态/说明/扣分0，不写违规与扣分，双方通知文案")
    void handleComplaintRejectSuccess() {
        ComplaintEntity c = complaint(1L, 4L, 2L, null, 3, 0);
        when(complaintMapper.selectById(1L)).thenReturn(c);

        ComplaintVO vo = service.handleComplaint(1L, false, 10, " 证据不足 ", 9L);

        assertEquals(2, c.getStatus());
        assertEquals(0, c.getDeductScore());
        assertEquals("证据不足", c.getHandleNote());
        assertEquals(9L, c.getHandlerId());
        assertEquals("驳回", vo.getStatusLabel());
        verify(violationMapper, never()).insert(any(TutorViolationEntity.class));
        verify(tutorMapper, never()).updateById(any(TutorEntity.class));
        verify(penaltyService, never()).evaluate(anyLong(), any());
        ArgumentCaptor<String> msg = ArgumentCaptor.forClass(String.class);
        verify(messageService, times(2)).send(eq(0L), anyLong(), eq(3), msg.capture());
        assertEquals("你被投诉的事项经核实不成立，平台未作处罚", msg.getAllValues().get(0));
        assertEquals("你提交的投诉已处理：经核实不成立，未作处罚", msg.getAllValues().get(1));
        verify(cacheEvictor).evictTutorList();
    }

    @Test
    @DisplayName("addCredit：无家教返回100且不更新；空信用分/空违规次数默认值；正向上限夹紧；违规增量为0不写违规次数")
    void addCreditBranches() {
        when(tutorMapper.selectList(any())).thenReturn(List.of());
        assertEquals(CreditRules.MAX_SCORE, service.addCredit(2L, 5, 1));
        verify(tutorMapper, never()).updateById(any(TutorEntity.class));
        verify(cacheEvictor, never()).evictTutorList();

        when(tutorMapper.selectList(any())).thenReturn(List.of(tutor(1L, 2L, null, null, null)));
        assertEquals(90, service.addCredit(2L, -10, 1));
        ArgumentCaptor<TutorEntity> upd = ArgumentCaptor.forClass(TutorEntity.class);
        verify(tutorMapper).updateById(upd.capture());
        assertEquals(90, upd.getValue().getCreditScore());
        assertEquals(1, upd.getValue().getViolationCount());
        verify(cacheEvictor).evictTutorList();

        when(tutorMapper.selectList(any())).thenReturn(List.of(tutor(1L, 2L, 95, 4, null)));
        assertEquals(100, service.addCredit(2L, 20, 0));
        ArgumentCaptor<TutorEntity> upd2 = ArgumentCaptor.forClass(TutorEntity.class);
        verify(tutorMapper, times(2)).updateById(upd2.capture());
        assertEquals(100, upd2.getAllValues().get(1).getCreditScore());
        assertNull(upd2.getAllValues().get(1).getViolationCount());
    }

    @Test
    @DisplayName("adjustCredit：参数/原因/无家教校验，正负调整成功发通知并更新信用分")
    void adjustCreditBranches() {
        assertEquals("老师ID不能为空",
                assertThrows(BizException.class, () -> service.adjustCredit(null, 10, "原因", 1L)).getMessage());
        assertEquals(400, assertThrows(BizException.class, () -> service.adjustCredit(2L, 0, "原因", 1L)).getCode());
        assertEquals(400, assertThrows(BizException.class, () -> service.adjustCredit(2L, 51, "原因", 1L)).getCode());
        assertEquals(400, assertThrows(BizException.class, () -> service.adjustCredit(2L, -51, "原因", 1L)).getCode());
        assertEquals("请填写调整原因",
                assertThrows(BizException.class, () -> service.adjustCredit(2L, 10, null, 1L)).getMessage());
        assertEquals("请填写调整原因",
                assertThrows(BizException.class, () -> service.adjustCredit(2L, 10, "  ", 1L)).getMessage());
        when(tutorMapper.selectList(any())).thenReturn(List.of());
        assertEquals(404, assertThrows(BizException.class, () -> service.adjustCredit(2L, 10, "原因", 1L)).getCode());

        when(tutorMapper.selectList(any())).thenReturn(List.of(tutor(1L, 2L, 50, 0, null)));
        service.adjustCredit(2L, 10, " 表现好 ", 1L);
        ArgumentCaptor<String> msg = ArgumentCaptor.forClass(String.class);
        verify(messageService).send(eq(0L), eq(2L), eq(3), msg.capture());
        assertEquals("管理员调整了你的信用分 +10，原因：表现好，当前信用分 60", msg.getValue());

        service.adjustCredit(2L, -5, "轻微违规", 1L);
        ArgumentCaptor<String> msg2 = ArgumentCaptor.forClass(String.class);
        verify(messageService, times(2)).send(eq(0L), eq(2L), eq(3), msg2.capture());
        assertEquals("管理员调整了你的信用分 -5，原因：轻微违规，当前信用分 45", msg2.getAllValues().get(1));
        verify(tutorMapper, times(2)).updateById(any(TutorEntity.class));
    }

    @Test
    @DisplayName("revokeViolation：null/不存在/已撤销/原因空校验；无家教仅改状态发通知；有家教恢复信用分与违规次数")
    void revokeViolationBranches() {
        assertEquals(404, assertThrows(BizException.class, () -> service.revokeViolation(null, "误判", 1L)).getCode());
        when(violationMapper.selectById(9L)).thenReturn(null);
        assertEquals(404, assertThrows(BizException.class, () -> service.revokeViolation(9L, "误判", 1L)).getCode());

        when(violationMapper.selectById(1L)).thenReturn(violation(1L, 2L, 1, null, 10, 1L));
        assertEquals("该违规记录已撤销，不能重复操作",
                assertThrows(BizException.class, () -> service.revokeViolation(1L, "误判", 1L)).getMessage());
        when(violationMapper.selectById(2L)).thenReturn(violation(2L, 2L, 1, 0, 10, 1L));
        assertEquals("该违规记录已撤销，不能重复操作",
                assertThrows(BizException.class, () -> service.revokeViolation(2L, "误判", 1L)).getMessage());
        when(violationMapper.selectById(3L)).thenReturn(violation(3L, 2L, 1, 1, 10, 1L));
        assertEquals("请填写撤销原因",
                assertThrows(BizException.class, () -> service.revokeViolation(3L, " ", 1L)).getMessage());

        TutorViolationEntity noTutorCase = violation(4L, 2L, 1, 1, 10, 1L);
        when(violationMapper.selectById(4L)).thenReturn(noTutorCase);
        when(tutorMapper.selectList(any())).thenReturn(List.of());
        service.revokeViolation(4L, " 误判 ", 1L);
        assertEquals(0, noTutorCase.getStatus());
        verify(tutorMapper, never()).updateById(any(TutorEntity.class));
        verify(messageService).send(eq(0L), eq(2L), eq(3),
                eq("管理员撤销了你的一条违规记录，原因：误判；对应信用分已恢复，当月处罚档位不会自动回退，如需解除请联系管理员"));

        TutorViolationEntity v = violation(5L, 2L, 1, 1, 15, 1L);
        when(violationMapper.selectById(5L)).thenReturn(v);
        when(tutorMapper.selectList(any())).thenReturn(List.of(tutor(1L, 2L, 50, 2, null)));
        service.revokeViolation(5L, "误判", 1L);
        assertEquals(0, v.getStatus());
        ArgumentCaptor<TutorEntity> upd = ArgumentCaptor.forClass(TutorEntity.class);
        verify(tutorMapper).updateById(upd.capture());
        assertEquals(65, upd.getValue().getCreditScore());
        assertEquals(1, upd.getValue().getViolationCount());
        verify(cacheEvictor).evictTutorList();

        TutorViolationEntity nulls = violation(6L, 2L, 1, 1, null, 1L);
        when(violationMapper.selectById(6L)).thenReturn(nulls);
        when(tutorMapper.selectList(any())).thenReturn(List.of(tutor(1L, 2L, null, null, null)));
        service.revokeViolation(6L, "原因", 1L);
        ArgumentCaptor<TutorEntity> upd2 = ArgumentCaptor.forClass(TutorEntity.class);
        verify(tutorMapper, times(2)).updateById(upd2.capture());
        assertEquals(100, upd2.getAllValues().get(1).getCreditScore());
        assertEquals(0, upd2.getAllValues().get(1).getViolationCount());
    }

    @Test
    @DisplayName("onOrderFinished：完成订单信用分 +1 并清缓存")
    void onOrderFinishedAddsCredit() {
        when(tutorMapper.selectList(any())).thenReturn(List.of(tutor(1L, 2L, 90, 0, null)));
        service.onOrderFinished(2L);
        ArgumentCaptor<TutorEntity> upd = ArgumentCaptor.forClass(TutorEntity.class);
        verify(tutorMapper).updateById(upd.capture());
        assertEquals(91, upd.getValue().getCreditScore());
        verify(cacheEvictor).evictTutorList();
    }

    @Test
    @DisplayName("violations：空列表不查用户；缺失用户回退空串/系统；类型标签与操作人为空处理")
    void violationsBranches() {
        when(violationMapper.selectList(any())).thenReturn(List.of());
        assertTrue(service.violations(2L, 0).isEmpty());
        verifyNoInteractions(userMapper);

        TutorViolationEntity v1 = violation(1L, 2L, 2, 1, 5, null);
        TutorViolationEntity v2 = violation(2L, 99L, null, 0, null, 1L);
        when(violationMapper.selectList(any())).thenReturn(List.of(v1, v2));
        when(userMapper.selectBatchIds(any())).thenReturn(List.of());
        List<TutorViolationVO> list = service.violations(null, 500);
        assertEquals(2, list.size());
        assertEquals("", list.get(0).getTutorName());
        assertEquals("系统", list.get(0).getOperatorName());
        assertEquals("超时未确认", list.get(0).getTypeLabel());
        assertEquals("", list.get(1).getTutorName());
        assertEquals("", list.get(1).getOperatorName());
        assertEquals("其他", list.get(1).getTypeLabel());
        verify(violationMapper, times(2)).selectList(any());
    }

    @Test
    @DisplayName("recordViolation：负数扣分归零且通知默认警告；正常写入违规、扣分、违规次数并评估处罚")
    void recordViolationBranches() {
        when(tutorMapper.selectList(any())).thenReturn(List.of(tutor(1L, 2L, 80, 0, null)));
        service.recordViolation(2L, null, "appointment", 88L, -5, null, 1L);

        ArgumentCaptor<TutorViolationEntity> vc = ArgumentCaptor.forClass(TutorViolationEntity.class);
        verify(violationMapper).insert(vc.capture());
        TutorViolationEntity saved = vc.getValue();
        assertEquals(2L, saved.getTutorId());
        assertEquals(3, saved.getType());
        assertEquals("appointment", saved.getRefType());
        assertEquals(88L, saved.getRefId());
        assertEquals(0, saved.getDeduct());
        assertNull(saved.getReason());
        assertEquals(1L, saved.getOperatorId());
        assertEquals(1, saved.getStatus());
        assertNotNull(saved.getCreateTime());
        verify(penaltyService).evaluate(eq(2L), any(LocalDateTime.class));
        verify(messageService).send(0L, 2L, 3, "你被记录一次违规警告");
        ArgumentCaptor<TutorEntity> upd = ArgumentCaptor.forClass(TutorEntity.class);
        verify(tutorMapper).updateById(upd.capture());
        assertEquals(80, upd.getValue().getCreditScore());
        assertEquals(1, upd.getValue().getViolationCount());

        when(tutorMapper.selectList(any())).thenReturn(List.of(tutor(1L, 2L, 80, 1, null)));
        service.recordViolation(2L, 1, "complaint", 7L, 15, "投诉成立", 9L);
        ArgumentCaptor<TutorViolationEntity> vc2 = ArgumentCaptor.forClass(TutorViolationEntity.class);
        verify(violationMapper, times(2)).insert(vc2.capture());
        assertEquals(15, vc2.getAllValues().get(1).getDeduct());
        assertEquals(1, vc2.getAllValues().get(1).getType());
        verify(messageService).send(0L, 2L, 3, "投诉成立");
    }

    @Test
    @DisplayName("uploadEvidence：null/空/超5MB/无扩展名/非法类型 400，不创建目录")
    void uploadEvidenceValidation() {
        assertEquals(400, assertThrows(BizException.class, () -> service.uploadEvidence(4L, null)).getCode());
        MockMultipartFile empty = new MockMultipartFile("file", "a.png", "image/png", new byte[0]);
        assertEquals("请选择要上传的证据文件",
                assertThrows(BizException.class, () -> service.uploadEvidence(4L, empty)).getMessage());

        MultipartFile big = mock(MultipartFile.class);
        when(big.isEmpty()).thenReturn(false);
        when(big.getSize()).thenReturn(5L * 1024 * 1024 + 1);
        assertEquals("证据文件不能超过 5MB",
                assertThrows(BizException.class, () -> service.uploadEvidence(4L, big)).getMessage());

        MultipartFile noName = mock(MultipartFile.class);
        when(noName.isEmpty()).thenReturn(false);
        when(noName.getSize()).thenReturn(10L);
        when(noName.getOriginalFilename()).thenReturn(null);
        assertEquals(400, assertThrows(BizException.class, () -> service.uploadEvidence(4L, noName)).getCode());

        MultipartFile noDot = mock(MultipartFile.class);
        when(noDot.isEmpty()).thenReturn(false);
        when(noDot.getSize()).thenReturn(10L);
        when(noDot.getOriginalFilename()).thenReturn("filewithoutdot");
        assertEquals(400, assertThrows(BizException.class, () -> service.uploadEvidence(4L, noDot)).getCode());

        MockMultipartFile gif = new MockMultipartFile("file", "a.gif", "image/gif", new byte[]{1});
        assertEquals("仅支持 JPG、PNG、PDF 格式的证据文件",
                assertThrows(BizException.class, () -> service.uploadEvidence(4L, gif)).getMessage());
        assertFalse(Files.exists(tempDir.resolve("complaint")));
    }

    @Test
    @DisplayName("uploadEvidence：大写扩展名落盘到 complaint/{userId} 并返回接口路径；IO 异常 500")
    void uploadEvidenceSuccessAndIoFailure() throws Exception {
        MockMultipartFile file = new MockMultipartFile("file", "证据.PDF", "application/pdf",
                "evidence-data".getBytes(StandardCharsets.UTF_8));
        String url = service.uploadEvidence(4L, file);
        assertTrue(url.startsWith("/api/complaints/evidence/4/"));
        String name = url.substring("/api/complaints/evidence/4/".length());
        assertTrue(name.matches("^[a-zA-Z0-9]{8,64}\\.(jpg|jpeg|png|pdf)$"));
        assertTrue(name.endsWith(".pdf"));
        Path saved = tempDir.resolve("complaint").resolve("4").resolve(name);
        assertTrue(Files.exists(saved));
        assertArrayEquals("evidence-data".getBytes(StandardCharsets.UTF_8), Files.readAllBytes(saved));

        MultipartFile bad = mock(MultipartFile.class);
        when(bad.isEmpty()).thenReturn(false);
        when(bad.getSize()).thenReturn(10L);
        when(bad.getOriginalFilename()).thenReturn("photo.JPG");
        doThrow(new IOException("disk full")).when(bad).transferTo(any(File.class));
        BizException e = assertThrows(BizException.class, () -> service.uploadEvidence(4L, bad));
        assertEquals(500, e.getCode());
        assertEquals("证据文件保存失败，请稍后重试", e.getMessage());
    }

    @Test
    @DisplayName("loadEvidence：参数/格式 404；非本人非管理员 403；本人与管理员可读；缺失 404")
    void loadEvidenceBranches() throws Exception {
        assertEquals(404, assertThrows(BizException.class,
                () -> service.loadEvidence(4L, 1, null, "abcd1234.png")).getCode());
        assertEquals(404, assertThrows(BizException.class,
                () -> service.loadEvidence(4L, 1, 4L, null)).getCode());
        assertEquals(404, assertThrows(BizException.class,
                () -> service.loadEvidence(4L, 1, 4L, "   ")).getCode());
        assertEquals(404, assertThrows(BizException.class,
                () -> service.loadEvidence(4L, 1, 4L, "../abcd1234.png")).getCode());
        assertEquals(404, assertThrows(BizException.class,
                () -> service.loadEvidence(4L, 1, 4L, "short.png")).getCode());

        Path dir = tempDir.resolve("complaint").resolve("4");
        Files.createDirectories(dir);
        Path file = dir.resolve("abcd1234.png");
        Files.writeString(file, "evidence");

        assertEquals(403, assertThrows(BizException.class,
                () -> service.loadEvidence(5L, 1, 4L, "abcd1234.png")).getCode());
        assertEquals(403, assertThrows(BizException.class,
                () -> service.loadEvidence(5L, null, 4L, "abcd1234.png")).getCode());

        Resource own = service.loadEvidence(4L, 1, 4L, "abcd1234.png");
        assertTrue(own.exists());
        assertEquals("evidence", Files.readString(own.getFile().toPath()));
        assertTrue(service.loadEvidence(99L, 3, 4L, "abcd1234.png").exists());
        assertEquals(404, assertThrows(BizException.class,
                () -> service.loadEvidence(4L, 1, 4L, "missing12.png")).getCode());
    }
}