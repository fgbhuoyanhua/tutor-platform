package com.tutor.platform.controller;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.tutor.platform.common.BizException;
import com.tutor.platform.common.PageResult;
import com.tutor.platform.common.RateLimitService;
import com.tutor.platform.common.UserContext;
import com.tutor.platform.dto.*;
import com.tutor.platform.entity.*;
import com.tutor.platform.mapper.AppointmentMapper;
import com.tutor.platform.mapper.EvaluationMapper;
import com.tutor.platform.mapper.StudyReportMapper;
import com.tutor.platform.mapper.SubjectMapper;
import com.tutor.platform.mapper.UserMapper;
import com.tutor.platform.service.*;
import com.tutor.platform.vo.*;
import jakarta.servlet.http.HttpServletRequest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.Resource;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@SuppressWarnings({"unchecked", "rawtypes"})
class ControllerCoverageTest {

    @Mock TutorService tutorService;
    @Mock OrderService orderService;
    @Mock MessageService messageService;
    @Mock RateLimitService rateLimitService;
    @Mock UserMapper userMapper;
    @Mock GovernanceService governanceService;
    @Mock EvaluationService evaluationService;
    @Mock EvaluationMapper evaluationMapper;
    @Mock UserService userService;
    @Mock TutorCertService tutorCertService;
    @Mock AnnouncementService announcementService;
    @Mock OrderTimeoutService orderTimeoutService;
    @Mock AuthService authService;
    @Mock WaitlistService waitlistService;
    @Mock FavoriteService favoriteService;
    @Mock SubjectMapper subjectMapper;
    @Mock StudyReportMapper studyReportMapper;
    @Mock AppointmentMapper appointmentMapper;

    @AfterEach
    void clearContext() {
        UserContext.clear();
    }

    @Test
    @DisplayName("TutorController：公开分页/城市/榜单/推荐/详情与老师私有接口全部委托服务并传正确用户")
    void tutorControllerDelegatesAllEndpoints() {
        TutorController c = new TutorController(tutorService, orderService);
        Page<TutorVO> page = new Page<>(1, 10, 1);
        TutorVO vo = mock(TutorVO.class);
        page.setRecords(List.of(vo));
        when(tutorService.pageList(1L, 10L, 1L, BigDecimal.ONE, BigDecimal.TEN, "kw", "苏州")).thenReturn(page);
        var pageResp = c.page(1L, 10L, 1L, BigDecimal.ONE, BigDecimal.TEN, "kw", "苏州");
        assertEquals(1L, pageResp.getData().getTotal());
        assertSame(vo, pageResp.getData().getRecords().get(0));

        when(tutorService.citySuggestions("苏")).thenReturn(List.of("苏州"));
        assertEquals(List.of("苏州"), c.cities("苏").getData());
        when(tutorService.ranking(5, "orders")).thenReturn(List.of());
        assertTrue(c.ranking(5, "orders").getData().isEmpty());

        UserContext.set(2L, UserContext.ROLE_TUTOR);
        IncomeVO income = mock(IncomeVO.class);
        when(orderService.incomeByMonth(2L, "2026-12")).thenReturn(income);
        assertSame(income, c.income("2026-12").getData());

        LocalDate start = LocalDate.of(2026, 1, 1);
        LocalDate end = LocalDate.of(2026, 6, 1);
        when(orderService.incomeTrend(2L, start, end, "3m")).thenReturn(List.of(income));
        assertEquals(1, c.incomeTrend(start, end, "3m").getData().size());
        TutorDashboardVO dashboard = mock(TutorDashboardVO.class);
        when(orderService.dashboard(2L, start, end, "1y")).thenReturn(dashboard);
        assertSame(dashboard, c.dashboard(start, end, "1y").getData());
        MyStudentVO student = mock(MyStudentVO.class);
        when(orderService.myStudents(2L)).thenReturn(List.of(student));
        assertEquals(1, c.myStudents().getData().size());
        when(orderService.myStudentSummary(2L, 4L)).thenReturn(student);
        assertSame(student, c.myStudentSummary(4L).getData());

        when(tutorService.recommend(1L, BigDecimal.TEN, 3)).thenReturn(List.of(vo));
        assertEquals(1, c.recommend(1L, BigDecimal.TEN, 3).getData().size());
        when(tutorService.recommendRanked(1L, 5)).thenReturn(List.of(vo));
        assertEquals(1, c.recommendRanked(1L, 5).getData().size());
        Map<String, Object> weights = Map.of("score", 1);
        when(tutorService.recommendWeights()).thenReturn(weights);
        assertEquals(weights, c.recommendWeights().getData());
        when(tutorService.detail(5L)).thenReturn(vo);
        assertSame(vo, c.detail(5L).getData());
        when(tutorService.mine(2L)).thenReturn(vo);
        assertSame(vo, c.mine().getData());

        TutorEntity body = new TutorEntity();
        when(tutorService.publish(2L, body)).thenReturn(99L);
        assertEquals(99L, c.publish(body).getData());
        c.update(7L, body);
        assertEquals(7L, body.getId());
        verify(tutorService).update(2L, body);
        c.offline(7L);
        c.online(7L);
        verify(tutorService).offline(2L, 7L);
        verify(tutorService).online(2L, 7L);
    }

    @Test
    @DisplayName("MessageController：管理员联系方式/未读数/撤回/删除/会话/资料卡/已读接口全部覆盖")
    void messageControllerDelegatesAllEndpoints() {
        MessageController c = new MessageController(messageService, rateLimitService, userMapper);
        ReflectionTestUtils.setField(c, "contactEmail", "admin@example.com");
        ReflectionTestUtils.setField(c, "contactPhone", "13800000000");
        ReflectionTestUtils.setField(c, "contactQq", "10001");
        ReflectionTestUtils.setField(c, "contactWechat", "wx_admin");
        UserEntity admin = new UserEntity();
        admin.setId(1L); admin.setRealName("平台管理员");
        when(userMapper.selectOne(any())).thenReturn(admin);
        var contact = c.adminContact().getData();
        assertEquals(1L, contact.get("adminId"));
        assertEquals("平台管理员", contact.get("adminName"));
        assertEquals("admin@example.com", contact.get("email"));
        assertEquals("13800000000", contact.get("phone"));
        assertEquals("10001", contact.get("qq"));
        assertEquals("wx_admin", contact.get("wechat"));
        assertNotNull(contact.get("tip"));

        when(userMapper.selectOne(any())).thenReturn(null);
        var contact2 = c.adminContact().getData();
        assertNull(contact2.get("adminId"));
        assertEquals("平台管理员", contact2.get("adminName"));

        UserContext.set(4L, UserContext.ROLE_STUDENT);
        when(messageService.unreadCounts(4L)).thenReturn(Map.of("notice", 1, "private", 2));
        assertEquals(2, c.unreadCounts().getData().get("private"));

        SendMessageDTO dto = new SendMessageDTO();
        dto.setToId(5L);
        dto.setContent("  hello  ");
        MockHttpServletRequest request = new MockHttpServletRequest();
        var sendResp = c.send(dto, request);
        assertEquals(200, sendResp.getCode());
        verify(rateLimitService).checkMessage(4L, request);
        verify(messageService).send(4L, 5L, 4, "hello");

        when(messageService.conversations(4L)).thenReturn(List.of(mock(ConversationVO.class)));
        assertEquals(1, c.conversations().getData().size());
        when(messageService.conversation(4L, 5L)).thenReturn(List.of());
        assertTrue(c.conversation(5L).getData().isEmpty());
        PeerProfileVO peer = mock(PeerProfileVO.class);
        when(messageService.peerProfile(4L, 5L)).thenReturn(peer);
        assertSame(peer, c.peerProfile(5L).getData());
        when(messageService.listByUser(4L)).thenReturn(List.of());
        assertTrue(c.list().getData().isEmpty());
        when(messageService.unreadCount(4L)).thenReturn(3);
        assertEquals(3, c.unreadCount().getData());
        c.recall(8L);
        c.deleteMessage(9L);
        c.markRead();
        c.deleteRead();
        c.markOneRead(10L);
        verify(messageService).recall(4L, 8L);
        verify(messageService).deleteMessage(4L, 9L);
        verify(messageService).markRead(4L);
        verify(messageService).deleteRead(4L);
        verify(messageService).markOneRead(4L, 10L);
    }

    @Test
    @DisplayName("OrderController：分页/创建/确认/拒绝/开始/取消/完成/调课全链路委托与限流")
    void orderControllerDelegatesAllEndpoints() {
        OrderController c = new OrderController(orderService, rateLimitService);
        UserContext.set(4L, UserContext.ROLE_STUDENT);
        Page<OrderVO> page = new Page<>(1, 10, 1);
        OrderVO vo = mock(OrderVO.class);
        page.setRecords(List.of(vo));
        LocalDate start = LocalDate.of(2026, 1, 1);
        LocalDate end = LocalDate.of(2026, 2, 1);
        when(orderService.pageList(4L, 1, 1L, 10L, 3, start, end, 2L, "kw")).thenReturn(page);
        var list = c.list(1L, 10L, 3, start, end, 2L, "kw");
        assertEquals(1L, list.getData().getTotal());
        assertSame(vo, list.getData().getRecords().get(0));

        AppointmentCreateDTO dto = mock(AppointmentCreateDTO.class);
        HttpServletRequest req = mock(HttpServletRequest.class);
        when(orderService.create(4L, dto)).thenReturn(55L);
        assertEquals(55L, c.create(dto, req).getData());
        verify(rateLimitService).checkOrder(4L, req);

        c.confirm(1L);
        c.reject(2L, "没空");
        c.start(3L);
        c.cancel(4L);
        c.finish(5L);
        RescheduleDTO rescheduleDTO = mock(RescheduleDTO.class);
        when(rescheduleDTO.getNewDate()).thenReturn("2026-12-30");
        when(rescheduleDTO.getNewSlot()).thenReturn("14:00-16:00");
        c.rescheduleRequest(6L, rescheduleDTO);
        c.rescheduleAccept(7L);
        c.rescheduleReject(8L, "冲突");
        verify(orderService).confirm(1L, 4L);
        verify(orderService).reject(2L, 4L, "没空");
        verify(orderService).start(3L, 4L);
        verify(orderService).cancel(4L, 4L);
        verify(orderService).finish(5L, 4L);
        verify(orderService).rescheduleRequest(6L, 4L, "2026-12-30", "14:00-16:00");
        verify(orderService).rescheduleAccept(7L, 4L);
        verify(orderService).rescheduleReject(8L, 4L, "冲突");
    }

    @Test
    @DisplayName("GovernanceController：账单、CSV 导出、投诉提交/我的/证据上传与四种文件类型/非法类型")
    void governanceControllerCoversBillComplaintAndEvidenceTypes() {
        GovernanceController c = new GovernanceController(governanceService);
        UserContext.set(2L, UserContext.ROLE_TUTOR);
        BillVO bill = mock(BillVO.class);
        when(governanceService.bill(2L, "2026-12")).thenReturn(bill);
        assertSame(bill, c.bill("2026-12").getData());

        String csv = "\uFEFF月份,课时\r\n2026-12,10\r\n";
        when(governanceService.billCsv(2L, "2026-12")).thenReturn(csv);
        ResponseEntity<byte[]> export = c.export("2026-12");
        assertEquals(200, export.getStatusCode().value());
        assertEquals("attachment; filename=\"bill-2-2026-12.csv\"", export.getHeaders().getFirst("Content-Disposition"));
        assertEquals("text/csv;charset=UTF-8", export.getHeaders().getContentType().toString());
        assertArrayEquals(csv.getBytes(StandardCharsets.UTF_8), export.getBody());

        UserContext.set(4L, UserContext.ROLE_STUDENT);
        ComplaintCreateDTO dto = mock(ComplaintCreateDTO.class);
        ComplaintVO complaint = mock(ComplaintVO.class);
        when(complaint.getId()).thenReturn(9L);
        when(governanceService.submitComplaint(4L, dto)).thenReturn(complaint);
        assertEquals(9L, c.submit(dto).getData());
        when(governanceService.myComplaints(4L)).thenReturn(List.of(complaint));
        assertEquals(1, c.my().getData().size());
        MockMultipartFile file = new MockMultipartFile("file", "evidence.png", "image/png", new byte[]{1, 2});
        when(governanceService.uploadEvidence(4L, file)).thenReturn("uploads/evidence/x.png");
        assertEquals("uploads/evidence/x.png", c.uploadEvidence(file).getData());

        Resource resource = new ByteArrayResource(new byte[]{1});
        UserContext.set(2L, UserContext.ROLE_TUTOR);
        when(governanceService.loadEvidence(2L, 2, 99L, "a.pdf")).thenReturn(resource);
        ResponseEntity<Resource> pdf = c.evidenceFile(99L, "a.pdf");
        assertEquals(MediaType.APPLICATION_PDF, pdf.getHeaders().getContentType());
        assertSame(resource, pdf.getBody());
        assertEquals("inline; filename=\"a.pdf\"", pdf.getHeaders().getFirst("Content-Disposition"));

        when(governanceService.loadEvidence(2L, 2, 99L, "a.PNG")).thenReturn(resource);
        assertEquals(MediaType.IMAGE_PNG, c.evidenceFile(99L, "a.PNG").getHeaders().getContentType());
        when(governanceService.loadEvidence(2L, 2, 99L, "a.jpg")).thenReturn(resource);
        assertEquals(MediaType.IMAGE_JPEG, c.evidenceFile(99L, "a.jpg").getHeaders().getContentType());
        when(governanceService.loadEvidence(2L, 2, 99L, "a.jpeg")).thenReturn(resource);
        assertEquals(MediaType.IMAGE_JPEG, c.evidenceFile(99L, "a.jpeg").getHeaders().getContentType());

        when(governanceService.loadEvidence(2L, 2, 99L, "a.txt")).thenReturn(resource);
        BizException ex = assertThrows(BizException.class, () -> c.evidenceFile(99L, "a.txt"));
        assertEquals(400, ex.getCode());
        assertEquals("不支持的文件类型", ex.getMessage());
    }

    @Test
    @DisplayName("EvaluationController：提交/已评订单/我的评价/老师评价分页委托服务")
    void evaluationControllerReadEndpoints() {
        EvaluationController c = new EvaluationController(evaluationService, evaluationMapper, messageService);
        UserContext.set(4L, UserContext.ROLE_STUDENT);
        EvaluationCreateDTO dto = mock(EvaluationCreateDTO.class);
        c.submit(dto);
        verify(evaluationService).submit(4L, dto);
        when(evaluationService.listEvaluatedOrderIds(4L)).thenReturn(List.of(1L, 2L));
        assertEquals(List.of(1L, 2L), c.myEvaluatedOrderIds().getData());

        Page<EvaluationVO> minePage = new Page<>(1, 10, 1);
        EvaluationVO ev = mock(EvaluationVO.class);
        minePage.setRecords(List.of(ev));
        when(evaluationService.pageByStudent(4L, 1L, 10L)).thenReturn(minePage);
        var mine = c.mine(1L, 10L);
        assertEquals(1, mine.getData().getRecords().size());

        Page<EvaluationVO> tutorPage = new Page<>(1, 10, 2);
        tutorPage.setRecords(List.of(ev, ev));
        when(evaluationService.pageByTutor(2L, 1L, 10L)).thenReturn(tutorPage);
        var tutor = c.listByTutor(2L, 1L, 10L);
        assertEquals(2L, tutor.getData().getTotal());
    }

    @Test
    @DisplayName("EvaluationController.reply：不存在 404、非本人 403、空/超长 400、成功更新并发消息")
    void evaluationControllerReplyBranches() {
        EvaluationController c = new EvaluationController(evaluationService, evaluationMapper, messageService);
        UserContext.set(2L, UserContext.ROLE_TUTOR);
        when(evaluationMapper.selectById(1L)).thenReturn(null);
        assertEquals(404, assertThrows(BizException.class, () -> c.reply(1L, Map.of("reply", "好"))).getCode());
        verifyNoInteractions(messageService);

        EvaluationEntity other = mock(EvaluationEntity.class);
        when(other.getTutorId()).thenReturn(3L);
        when(evaluationMapper.selectById(2L)).thenReturn(other);
        assertEquals(403, assertThrows(BizException.class, () -> c.reply(2L, Map.of("reply", "好"))).getCode());

        EvaluationEntity own = mock(EvaluationEntity.class);
        when(own.getTutorId()).thenReturn(2L);
        when(own.getStudentId()).thenReturn(4L);
        when(evaluationMapper.selectById(3L)).thenReturn(own);
        assertEquals(400, assertThrows(BizException.class, () -> c.reply(3L, Map.of())).getCode());
        assertEquals(400, assertThrows(BizException.class, () -> c.reply(3L, Map.of("reply", "   "))).getCode());
        assertEquals(400, assertThrows(BizException.class, () -> c.reply(3L, Map.of("reply", "字".repeat(501)))).getCode());

        var ok = c.reply(3L, Map.of("reply", "  很好  "));
        assertEquals(200, ok.getCode());
        verify(evaluationMapper).updateById(own);
        verify(own).setReply("  很好  ");
        verify(messageService).send(2L, 4L, 3, "老师回复了您的评价：  很好  ");
    }

    @Test
    @DisplayName("UserController：资料/改密/密保/头像上传及 png/jpg 读取")
    void userControllerDelegates() {
        UserController c = new UserController(userService);
        UserContext.set(4L, UserContext.ROLE_STUDENT);
        UserEntity user = new UserEntity();
        when(userService.currentProfile(4L)).thenReturn(user);
        assertSame(user, c.profile().getData());

        ProfileUpdateDTO profile = mock(ProfileUpdateDTO.class);
        c.updateProfile(profile);
        verify(userService).updateProfile(4L, profile);
        PasswordUpdateDTO password = mock(PasswordUpdateDTO.class);
        c.updatePassword(password);
        verify(userService).updatePassword(4L, password);
        SecurityQuestionUpdateDTO question = mock(SecurityQuestionUpdateDTO.class);
        c.updateSecurityQuestion(question);
        verify(userService).updateSecurityQuestion(4L, question);
        MockMultipartFile file = new MockMultipartFile("file", "a.png", "image/png", new byte[]{1});
        when(userService.uploadAvatar(4L, file)).thenReturn("uploads/a.png");
        assertEquals("uploads/a.png", c.uploadAvatar(file).getData());

        Resource resource = new ByteArrayResource(new byte[]{1});
        when(userService.loadAvatar(4L, "a.png")).thenReturn(resource);
        var png = c.avatar(4L, "a.png");
        assertEquals(MediaType.IMAGE_PNG, png.getHeaders().getContentType());
        assertEquals("private, max-age=3600", png.getHeaders().getFirst("Cache-Control"));
        when(userService.loadAvatar(4L, "a.JPG")).thenReturn(resource);
        assertEquals(MediaType.IMAGE_JPEG, c.avatar(4L, "a.JPG").getHeaders().getContentType());
    }

    @Test
    @DisplayName("TutorCertController：上传/提交/我的与 pdf/png/jpg/jpeg/非法类型读取")
    void tutorCertControllerDelegatesAndMapsTypes() {
        TutorCertController c = new TutorCertController(tutorCertService);
        UserContext.set(2L, UserContext.ROLE_TUTOR);
        MockMultipartFile file = new MockMultipartFile("file", "cert.pdf", "application/pdf", new byte[]{1});
        when(tutorCertService.upload(2L, file)).thenReturn("uploads/cert.pdf");
        assertEquals("uploads/cert.pdf", c.upload(file).getData());
        CertSubmitDTO dto = mock(CertSubmitDTO.class);
        when(tutorCertService.submit(2L, dto)).thenReturn(15L);
        assertEquals(15L, c.submit(dto).getData());
        TutorCertVO vo = mock(TutorCertVO.class);
        when(tutorCertService.my(2L)).thenReturn(vo);
        assertSame(vo, c.my().getData());

        Resource resource = new ByteArrayResource(new byte[]{1});
        when(tutorCertService.loadFile(2L, 2, 88L, "a.pdf")).thenReturn(resource);
        assertEquals(MediaType.APPLICATION_PDF, c.file(88L, "a.pdf").getHeaders().getContentType());
        when(tutorCertService.loadFile(2L, 2, 88L, "a.png")).thenReturn(resource);
        assertEquals(MediaType.IMAGE_PNG, c.file(88L, "a.png").getHeaders().getContentType());
        when(tutorCertService.loadFile(2L, 2, 88L, "a.jpg")).thenReturn(resource);
        assertEquals(MediaType.IMAGE_JPEG, c.file(88L, "a.jpg").getHeaders().getContentType());
        when(tutorCertService.loadFile(2L, 2, 88L, "a.JPEG")).thenReturn(resource);
        assertEquals(MediaType.IMAGE_JPEG, c.file(88L, "a.JPEG").getHeaders().getContentType());
        when(tutorCertService.loadFile(2L, 2, 88L, "a.docx")).thenReturn(resource);
        BizException ex = assertThrows(BizException.class, () -> c.file(88L, "a.docx"));
        assertEquals(400, ex.getCode());
    }

    @Test
    @DisplayName("AdminAnnouncementController：分页、新增、编辑、上下架、删除全部委托")
    void adminAnnouncementControllerDelegates() {
        AdminAnnouncementController c = new AdminAnnouncementController(announcementService);
        UserContext.set(1L, UserContext.ROLE_ADMIN);
        Page<AnnouncementEntity> page = new Page<>(1, 10, 1);
        AnnouncementEntity a = new AnnouncementEntity();
        page.setRecords(List.of(a));
        when(announcementService.adminPage(1, 1L, 10L)).thenReturn(page);
        assertEquals(1L, c.page(1, 1L, 10L).getData().getTotal());
        AnnouncementSaveDTO dto = mock(AnnouncementSaveDTO.class);
        when(announcementService.create(1L, dto)).thenReturn(11L);
        assertEquals(11L, c.create(dto).getData());
        c.update(11L, dto);
        c.changeStatus(11L, 1);
        c.delete(11L);
        verify(announcementService).update(11L, dto);
        verify(announcementService).changeStatus(11L, 1);
        verify(announcementService).delete(11L);
    }

    @Test
    @DisplayName("AdminOrderTimeoutController：待介入列表与提醒/代取消/记违规委托并传管理员 ID")
    void adminOrderTimeoutControllerDelegates() {
        AdminOrderTimeoutController c = new AdminOrderTimeoutController(orderTimeoutService);
        UserContext.set(1L, UserContext.ROLE_ADMIN);
        OrderVO vo = mock(OrderVO.class);
        when(orderTimeoutService.pendingIntervention(20)).thenReturn(List.of(vo));
        assertEquals(1, c.pending(20).getData().size());
        c.remind(5L);
        c.cancel(6L, "老师超时");
        c.violation(7L);
        verify(orderTimeoutService).remindByAdmin(5L, 1L);
        verify(orderTimeoutService).cancelByAdmin(6L, "老师超时", 1L);
        verify(orderTimeoutService).recordViolationByAdmin(7L, 1L);
    }

    @Test
    @DisplayName("AuthController：验证码/注册/登录/忘记密码查问题/重置全部委托")
    void authControllerDelegates() {
        AuthController c = new AuthController(authService, rateLimitService);
        c.sendCode("13800138000");
        verify(authService).sendCode("13800138000");
        RegisterDTO register = mock(RegisterDTO.class);
        c.register(register);
        verify(authService).register(register);

        LoginDTO login = mock(LoginDTO.class);
        when(login.getUsername()).thenReturn("student01");
        HttpServletRequest req = mock(HttpServletRequest.class);
        LoginVO vo = mock(LoginVO.class);
        when(authService.login(login)).thenReturn(vo);
        var resp = c.login(login, req);
        assertSame(vo, resp.getData());
        verify(rateLimitService).checkLogin("student01", req);

        ForgotQuestionDTO questionDTO = mock(ForgotQuestionDTO.class);
        when(authService.getSecurityQuestion(questionDTO)).thenReturn("我的小学？");
        assertEquals("我的小学？", c.forgotQuestion(questionDTO).getData());
        ForgotResetDTO resetDTO = mock(ForgotResetDTO.class);
        c.forgotReset(resetDTO);
        verify(authService).resetPasswordBySecurity(resetDTO);
    }

    @Test
    @DisplayName("WaitlistController：加入/我的/可候补时段/老师列表/取消全部传当前用户")
    void waitlistControllerDelegates() {
        WaitlistController c = new WaitlistController(waitlistService);
        UserContext.set(4L, UserContext.ROLE_STUDENT);
        WaitlistCreateDTO dto = mock(WaitlistCreateDTO.class);
        when(waitlistService.join(4L, dto)).thenReturn(21L);
        assertEquals(21L, c.join(dto).getData());
        when(waitlistService.my(4L)).thenReturn(List.of());
        assertTrue(c.my().getData().isEmpty());
        when(waitlistService.availableSlots(4L, 2L)).thenReturn(List.of());
        assertTrue(c.availableSlots(2L).getData().isEmpty());
        when(waitlistService.tutorList(4L, 1, 2L)).thenReturn(List.of());
        assertTrue(c.tutorList(2L).getData().isEmpty());
        c.cancel(21L);
        verify(waitlistService).cancel(4L, 21L);
    }

    @Test
    @DisplayName("AnnouncementController：公开分页/未读数/详情/单条已读/全部已读")
    void announcementControllerDelegates() {
        AnnouncementController c = new AnnouncementController(announcementService);
        UserContext.set(4L, UserContext.ROLE_STUDENT);
        Page<AnnouncementEntity> page = new Page<>(1, 10, 1);
        AnnouncementEntity a = new AnnouncementEntity();
        page.setRecords(List.of(a));
        when(announcementService.pagePublished(1L, 10L, 4L)).thenReturn(page);
        assertEquals(1L, c.page(1L, 10L).getData().getTotal());
        when(announcementService.unreadCount(4L)).thenReturn(2L);
        assertEquals(2L, c.unreadCount().getData());
        when(announcementService.detailPublished(5L, 4L)).thenReturn(a);
        assertSame(a, c.detail(5L).getData());
        c.markRead(5L);
        c.markAllRead();
        verify(announcementService).markRead(4L, 5L);
        verify(announcementService).markAllRead(4L);
    }

    @Test
    @DisplayName("FavoriteController：收藏/取消/我的收藏")
    void favoriteControllerDelegates() {
        FavoriteController c = new FavoriteController(favoriteService);
        UserContext.set(4L, UserContext.ROLE_STUDENT);
        c.add(2L);
        c.remove(2L);
        TutorVO vo = mock(TutorVO.class);
        when(favoriteService.myFavorites(4L)).thenReturn(List.of(vo));
        assertEquals(1, c.myFavorites().getData().size());
        verify(favoriteService).add(4L, 2L);
        verify(favoriteService).remove(4L, 2L);
    }

    @Test
    @DisplayName("AdminCertController：待审列表与审核通过/驳回委托")
    void adminCertControllerDelegates() {
        AdminCertController c = new AdminCertController(tutorCertService);
        UserContext.set(1L, UserContext.ROLE_ADMIN);
        TutorCertVO vo = mock(TutorCertVO.class);
        when(tutorCertService.pendingList()).thenReturn(List.of(vo));
        assertEquals(1, c.pending().getData().size());
        c.audit(5L, true, null);
        c.audit(6L, false, "材料模糊");
        verify(tutorCertService).audit(5L, true, null, 1L);
        verify(tutorCertService).audit(6L, false, "材料模糊", 1L);
    }

    @Test
    @DisplayName("SubjectController：返回顶级科目列表")
    void subjectControllerListsSubjects() {
        SubjectController c = new SubjectController(subjectMapper);
        SubjectEntity s = new SubjectEntity();
        s.setId(1L); s.setName("数学");
        when(subjectMapper.selectList(any())).thenReturn(List.of(s));
        var resp = c.list();
        assertEquals(200, resp.getCode());
        assertEquals(1, resp.getData().size());
        assertEquals("数学", resp.getData().get(0).getName());
    }

    @Test
    @DisplayName("AdminGovernanceController：投诉列表/处理/违规列表/撤销/调信用分")
    void adminGovernanceControllerDelegates() {
        AdminGovernanceController c = new AdminGovernanceController(governanceService);
        UserContext.set(1L, UserContext.ROLE_ADMIN);
        ComplaintVO complaint = mock(ComplaintVO.class);
        when(governanceService.adminComplaints(0)).thenReturn(List.of(complaint));
        assertEquals(1, c.list(0).getData().size());
        c.handle(3L, true, 5, "成立");
        c.handle(4L, false, null, "证据不足");
        verify(governanceService).handleComplaint(3L, true, 5, "成立", 1L);
        verify(governanceService).handleComplaint(4L, false, null, "证据不足", 1L);
        TutorViolationVO violation = mock(TutorViolationVO.class);
        when(governanceService.violations(2L, 10)).thenReturn(List.of(violation));
        assertEquals(1, c.violations(2L, 10).getData().size());
        c.revokeViolation(8L, "误判");
        c.adjustCredit(2L, 10, "补偿");
        verify(governanceService).revokeViolation(8L, "误判", 1L);
        verify(governanceService).adjustCredit(2L, 10, "补偿", 1L);
    }

    @Test
    @DisplayName("StudyReportController.submit：成功新增/成功更新/空内容/超长/订单不存在/非本人/非完成态")
    void studyReportSubmitBranches() {
        StudyReportController c = new StudyReportController(studyReportMapper, appointmentMapper, mock(StudyReportService.class));
        UserContext.set(2L, UserContext.ROLE_TUTOR);
        Map<String, String> body = new HashMap<>();
        body.put("orderId", "10");
        body.put("content", "");

        assertEquals("报告内容不能为空",
                assertThrows(BizException.class, () -> c.submit(body)).getMessage());
        body.put("content", "字".repeat(2001));
        assertEquals("报告内容不能超过2000字",
                assertThrows(BizException.class, () -> c.submit(body)).getMessage());

        body.put("content", "报告内容");
        when(appointmentMapper.selectById(10L)).thenReturn(null);
        assertEquals(404, assertThrows(BizException.class, () -> c.submit(body)).getCode());

        AppointmentEntity other = order(10L, 4L, 3);
        other.setTutorId(99L);
        when(appointmentMapper.selectById(10L)).thenReturn(other);
        assertEquals(403, assertThrows(BizException.class, () -> c.submit(body)).getCode());

        AppointmentEntity pending = order(10L, 4L, 1);
        when(appointmentMapper.selectById(10L)).thenReturn(pending);
        assertEquals("仅已完成订单可提交学习报告",
                assertThrows(BizException.class, () -> c.submit(body)).getMessage());

        AppointmentEntity done = order(10L, 4L, 3);
        when(appointmentMapper.selectById(10L)).thenReturn(done);
        when(studyReportMapper.selectOne(any())).thenReturn(null);
        assertEquals(200, c.submit(body).getCode());
        ArgumentCaptor<StudyReportEntity> insertCaptor = ArgumentCaptor.forClass(StudyReportEntity.class);
        verify(studyReportMapper).insert(insertCaptor.capture());
        assertEquals(10L, insertCaptor.getValue().getOrderId());
        assertEquals(2L, insertCaptor.getValue().getTeacherId());
        assertEquals(4L, insertCaptor.getValue().getStudentId());
        assertEquals("报告内容", insertCaptor.getValue().getContent());
        assertNotNull(insertCaptor.getValue().getCreateTime());

        StudyReportEntity existing = new StudyReportEntity();
        existing.setId(5L);
        existing.setContent("旧内容");
        when(studyReportMapper.selectOne(any())).thenReturn(existing);
        assertEquals(200, c.submit(body).getCode());
        assertEquals("报告内容", existing.getContent());
        assertNotNull(existing.getUpdateTime());
        verify(studyReportMapper).updateById(existing);
    }

    @Test
    @DisplayName("StudyReportController.getReport：未完成订单（含状态 null）返回 400")
    void studyReportGetRejectsUnfinishedOrders() {
        StudyReportController c = new StudyReportController(studyReportMapper, appointmentMapper, mock(StudyReportService.class));
        UserContext.set(4L, UserContext.ROLE_STUDENT);
        AppointmentEntity pending = order(10L, 4L, 1);
        when(appointmentMapper.selectById(10L)).thenReturn(pending);
        assertEquals("订单尚未完成，暂无学习报告",
                assertThrows(BizException.class, () -> c.getReport(10L)).getMessage());

        AppointmentEntity nullStatus = order(11L, 4L, 3);
        nullStatus.setStatus(null);
        when(appointmentMapper.selectById(11L)).thenReturn(nullStatus);
        assertEquals(400, assertThrows(BizException.class, () -> c.getReport(11L)).getCode());
        verify(studyReportMapper, never()).selectOne(any());
    }

    private AppointmentEntity order(Long id, Long studentId, Integer status) {
        AppointmentEntity o = new AppointmentEntity();
        o.setId(id);
        o.setStudentId(studentId);
        o.setTutorId(2L);
        o.setStatus(status);
        return o;
    }
}