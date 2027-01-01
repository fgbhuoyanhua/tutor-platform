package com.tutor.platform.controller;

import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.tutor.platform.common.BizException;
import com.tutor.platform.common.CacheEvictor;
import com.tutor.platform.common.UserContext;
import com.tutor.platform.config.OrderTimeoutProperties;
import com.tutor.platform.config.PenaltyProperties;
import com.tutor.platform.entity.AdminLogEntity;
import com.tutor.platform.entity.AppointmentEntity;
import com.tutor.platform.entity.SubjectEntity;
import com.tutor.platform.entity.TutorCertEntity;
import com.tutor.platform.entity.TutorEntity;
import com.tutor.platform.entity.TutorViolationEntity;
import com.tutor.platform.entity.UserEntity;
import com.tutor.platform.mapper.AdminLogMapper;
import com.tutor.platform.mapper.AppointmentMapper;
import com.tutor.platform.mapper.ComplaintMapper;
import com.tutor.platform.mapper.SubjectMapper;
import com.tutor.platform.mapper.TutorCertMapper;
import com.tutor.platform.mapper.TutorMapper;
import com.tutor.platform.mapper.TutorViolationMapper;
import com.tutor.platform.mapper.UserMapper;
import com.tutor.platform.security.UserStatusCache;
import com.tutor.platform.service.OrderService;
import com.tutor.platform.service.TutorService;
import com.tutor.platform.service.UserService;
import com.tutor.platform.vo.AdminTutorAuditVO;
import com.tutor.platform.vo.AdminUserVO;
import com.tutor.platform.vo.OrderVO;
import com.tutor.platform.vo.TutorOptionVO;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@SuppressWarnings({"unchecked", "rawtypes"})
class AdminControllerCoverageTest {

    @Mock TutorService tutorService;
    @Mock OrderService orderService;
    @Mock UserService userService;
    @Mock UserMapper userMapper;
    @Mock TutorMapper tutorMapper;
    @Mock TutorCertMapper tutorCertMapper;
    @Mock AppointmentMapper appointmentMapper;
    @Mock AdminLogMapper adminLogMapper;
    @Mock SubjectMapper subjectMapper;
    @Mock TutorViolationMapper tutorViolationMapper;
    @Mock ComplaintMapper complaintMapper;
    @Mock PenaltyProperties penaltyProperties;
    @Mock OrderTimeoutProperties orderTimeoutProperties;
    @Mock UserStatusCache userStatusCache;
    @Mock CacheEvictor cacheEvictor;
    @Mock com.tutor.platform.service.TutorAvailabilityService tutorAvailabilityService;

    @InjectMocks AdminController controller;

    @AfterEach
    void clearContext() {
        UserContext.clear();
    }

    @Test
    @DisplayName("AdminController：订单分页/详情委托服务并保留分页字段")
    void ordersAndDetailDelegate() {
        Page<OrderVO> page = new Page<>(1, 10, 1);
        OrderVO vo = OrderVO.builder().id(7L).build();
        page.setRecords(List.of(vo));
        when(orderService.adminPage(0, "kw", LocalDate.of(2026, 1, 1), LocalDate.of(2026, 1, 2), 1L, 10L))
                .thenReturn(page);
        when(orderService.adminOrderDetail(7L)).thenReturn(vo);

        var result = controller.orders(0, "kw", LocalDate.of(2026, 1, 1), LocalDate.of(2026, 1, 2), 1L, 10L);
        assertEquals(200, result.getCode());
        assertEquals(1L, result.getData().getTotal());
        assertEquals(List.of(vo), result.getData().getRecords());
        assertEquals(vo, controller.orderDetail(7L).getData());
        verify(orderService).adminOrderDetail(7L);
    }

    @Test
    @DisplayName("AdminController：新增科目校验空名/超长/重名并成功插入去空格后的名称")
    void addSubjectValidationAndSuccess() {
        assertEquals(400, assertThrows(BizException.class, () -> controller.addSubject(null, 0, 0)).getCode());
        assertEquals(400, assertThrows(BizException.class, () -> controller.addSubject("   ", 0, 0)).getCode());
        assertEquals(400, assertThrows(BizException.class, () -> controller.addSubject("科".repeat(51), 0, 0)).getCode());

        when(subjectMapper.selectCount(any())).thenReturn(1L);
        BizException dup = assertThrows(BizException.class, () -> controller.addSubject("数学", 0, 0));
        assertEquals("科目名称已存在", dup.getMessage());

        when(subjectMapper.selectCount(any())).thenReturn(0L);
        doReturn(1).when(subjectMapper).insert(any(SubjectEntity.class));
        var resp = controller.addSubject("  英语  ", 2L, 5);

        assertEquals(200, resp.getCode());
        ArgumentCaptor<SubjectEntity> captor = ArgumentCaptor.forClass(SubjectEntity.class);
        verify(subjectMapper).insert(captor.capture());
        assertEquals("英语", captor.getValue().getName());
        assertEquals(2L, captor.getValue().getParentId());
        assertEquals(5, captor.getValue().getSort());
    }

    @Test
    @DisplayName("AdminController：修改科目覆盖不存在/空名/超长/重名/仅改排序/同时改名")
    void updateSubjectBranches() {
        assertEquals(404, assertThrows(BizException.class, () -> controller.updateSubject(1L, "数学", 1)).getCode());

        SubjectEntity old = new SubjectEntity();
        old.setId(1L);
        old.setName("旧名");
        old.setSort(1);
        when(subjectMapper.selectById(1L)).thenReturn(old);

        assertEquals(400, assertThrows(BizException.class, () -> controller.updateSubject(1L, "  ", null)).getCode());
        assertEquals(400, assertThrows(BizException.class, () -> controller.updateSubject(1L, "科".repeat(51), null)).getCode());

        when(subjectMapper.selectCount(any())).thenReturn(2L);
        assertEquals("科目名称已存在", assertThrows(BizException.class, () -> controller.updateSubject(1L, "数学", null)).getMessage());

        when(subjectMapper.selectCount(any())).thenReturn(0L);
        controller.updateSubject(1L, "  数学  ", 3);
        assertEquals("数学", old.getName());
        assertEquals(3, old.getSort());
        verify(subjectMapper).updateById(old);

        SubjectEntity old2 = new SubjectEntity();
        old2.setId(2L);
        old2.setName("原名");
        when(subjectMapper.selectById(2L)).thenReturn(old2);
        controller.updateSubject(2L, null, 9);
        assertEquals("原名", old2.getName());
        assertEquals(9, old2.getSort());
        verify(subjectMapper).updateById(old2);
    }

    @Test
    @DisplayName("AdminController：删除科目覆盖不存在/有子分类/被引用/成功删除")
    void deleteSubjectBranches() {
        assertEquals(404, assertThrows(BizException.class, () -> controller.deleteSubject(1L)).getCode());

        SubjectEntity old = new SubjectEntity();
        old.setId(1L);
        when(subjectMapper.selectById(1L)).thenReturn(old);

        when(subjectMapper.selectCount(any())).thenReturn(1L);
        assertEquals("该科目存在子分类，无法删除",
                assertThrows(BizException.class, () -> controller.deleteSubject(1L)).getMessage());

        when(subjectMapper.selectCount(any())).thenReturn(0L);
        when(tutorMapper.selectCount(any())).thenReturn(3L);
        assertEquals("该科目已被3条家教信息引用，无法删除",
                assertThrows(BizException.class, () -> controller.deleteSubject(1L)).getMessage());

        when(tutorMapper.selectCount(any())).thenReturn(0L);
        assertEquals(200, controller.deleteSubject(1L).getCode());
        verify(subjectMapper).deleteById(1L);
    }

    @Test
    @DisplayName("AdminController：审核通过/驳回委托服务")
    void auditDelegates() {
        assertEquals(200, controller.audit(5L, true, "ok").getCode());
        assertEquals(200, controller.audit(6L, false, "材料不清").getCode());
        verify(tutorService).audit(5L, true, "ok");
        verify(tutorService).audit(6L, false, "材料不清");
    }

    @Test
    @DisplayName("AdminController：待审家教列表补齐用户/科目/最新认证信息，缺失用户回退未知并脱敏手机号")
    void pendingTutorsMapsAllDetails() {
        TutorEntity t1 = new TutorEntity();
        t1.setId(10L); t1.setUserId(2L); t1.setSubjectId(1L); t1.setStatus(0);
        t1.setGrade("大一"); t1.setGradeLevel("小学"); t1.setPrice(new BigDecimal("100"));
        TutorEntity t2 = new TutorEntity();
        t2.setId(11L); t2.setUserId(99L); t2.setSubjectId(null); t2.setStatus(0);
        when(tutorMapper.selectList(any())).thenReturn(List.of(t1, t2));

        UserEntity u2 = new UserEntity();
        u2.setId(2L); u2.setRealName("王老师"); u2.setUsername("tutor01"); u2.setAvatar("a.png"); u2.setPhone("13800138000");
        when(userMapper.selectBatchIds(any())).thenReturn(List.of(u2));
        SubjectEntity sub = new SubjectEntity();
        sub.setId(1L); sub.setName("数学");
        when(subjectMapper.selectBatchIds(any())).thenReturn(List.of(sub));

        TutorCertEntity c1 = new TutorCertEntity();
        c1.setId(1L); c1.setTutorId(2L); c1.setCertType(1); c1.setCertNo("NO1"); c1.setCertUrl("u"); c1.setNote("n"); c1.setCreateTime(LocalDateTime.now());
        TutorCertEntity c2 = new TutorCertEntity();
        c2.setId(2L); c2.setTutorId(2L); c2.setCertType(2);
        when(tutorCertMapper.selectList(any())).thenReturn(List.of(c1, c2));

        var resp = controller.pendingTutors();
        assertEquals(200, resp.getCode());
        assertEquals(2, resp.getData().size());
        AdminTutorAuditVO a1 = resp.getData().get(0);
        assertEquals("王老师", a1.getTutorName());
        assertEquals("tutor01", a1.getUsername());
        assertEquals("138****8000", a1.getPhone());
        assertEquals("数学", a1.getSubjectName());
        assertEquals(1, a1.getCertType());
        assertEquals("NO1", a1.getCertNo());
        AdminTutorAuditVO a2 = resp.getData().get(1);
        assertEquals("未知", a2.getTutorName());
        assertNull(a2.getUsername());
        assertNull(a2.getSubjectName());
        assertNull(a2.getCertType());
    }

    @Test
    @DisplayName("AdminController：待审家教为空时不批量查询用户/科目/认证")
    void pendingTutorsEmptyShortCircuit() {
        when(tutorMapper.selectList(any())).thenReturn(List.of());
        var resp = controller.pendingTutors();
        assertTrue(resp.getData().isEmpty());
        verify(userMapper, never()).selectBatchIds(any());
        verify(subjectMapper, never()).selectBatchIds(any());
        verify(tutorCertMapper, never()).selectList(any());
    }

    @Test
    @DisplayName("AdminController：违规筛选下拉含老师档案缺失/真实姓名缺失回退用户名")
    void tutorOptionsCoversMappedAndMissingProfiles() {
        UserEntity u1 = new UserEntity();
        u1.setId(2L); u1.setRole(2); u1.setRealName("王老师");
        UserEntity u2 = new UserEntity();
        u2.setId(3L); u2.setRole(2); u2.setRealName(null); u2.setUsername("fallback");
        when(userMapper.selectList(any())).thenReturn(List.of(u1, u2));

        TutorEntity t = new TutorEntity();
        t.setId(8L); t.setUserId(2L); t.setSubjectId(1L); t.setStatus(1);
        when(tutorMapper.selectList(any())).thenReturn(List.of(t));
        SubjectEntity sub = new SubjectEntity();
        sub.setId(1L); sub.setName("数学");
        when(subjectMapper.selectBatchIds(any())).thenReturn(List.of(sub));

        var list = controller.tutorOptions().getData();
        assertEquals(2, list.size());
        TutorOptionVO v1 = list.get(0);
        assertEquals(2L, v1.getTutorId());
        assertEquals("王老师", v1.getTutorName());
        assertEquals("数学", v1.getSubjectName());
        assertEquals(1, v1.getTutorStatus());
        TutorOptionVO v2 = list.get(1);
        assertEquals("fallback", v2.getTutorName());
        assertNull(v2.getSubjectName());
        assertNull(v2.getTutorStatus());
    }

    @Test
    @DisplayName("AdminController：老师账号为空时下拉列表为空且不查家教/科目")
    void tutorOptionsEmptyTeachers() {
        when(userMapper.selectList(any())).thenReturn(List.of());
        assertTrue(controller.tutorOptions().getData().isEmpty());
        verify(tutorMapper, never()).selectList(any());
        verify(subjectMapper, never()).selectBatchIds(any());
    }

    @Test
    @DisplayName("AdminController：用户分页转换脱敏手机号、汇总老师违规与封禁标记")
    void usersConvertsTeachersAndStudents() {
        UserEntity student = new UserEntity();
        student.setId(4L); student.setRole(1); student.setUsername("stu"); student.setRealName("学生"); student.setPhone("13800138000"); student.setStatus(1);
        UserEntity bannedTeacher = new UserEntity();
        bannedTeacher.setId(2L); bannedTeacher.setRole(2); bannedTeacher.setUsername("t1"); bannedTeacher.setRealName("王老师"); bannedTeacher.setStatus(0);
        UserEntity normalTeacher = new UserEntity();
        normalTeacher.setId(3L); normalTeacher.setRole(2); normalTeacher.setUsername("t2"); normalTeacher.setStatus(1);
        Page<UserEntity> page = new Page<>(1, 10, 3);
        page.setRecords(List.of(student, bannedTeacher, normalTeacher));
        doReturn(page).when(userMapper).selectPage(any(Page.class), any(Wrapper.class));

        TutorEntity tBanned = new TutorEntity();
        tBanned.setId(1L); tBanned.setUserId(2L); tBanned.setViolationCount(3); tBanned.setStatus(2);
        tBanned.setCreditScore(40); tBanned.setPenaltyOffline(1); tBanned.setRestrictUntil(LocalDateTime.of(2026, 12, 31, 0, 0));
        TutorEntity tNormal = new TutorEntity();
        tNormal.setId(2L); tNormal.setUserId(3L); tNormal.setViolationCount(1); tNormal.setStatus(1);
        when(tutorMapper.selectList(any())).thenReturn(List.of(tBanned, tNormal));
        when(penaltyProperties.getBanCount()).thenReturn(3);
        Map<String, Object> row1 = new HashMap<>();
        row1.put("TUTORID", 2L);
        row1.put("CNT", 2L);
        Map<String, Object> row2 = new HashMap<>();
        row2.put("tutorId", "not-number");
        row2.put("other", 1L);
        Map<String, Object> row3 = new HashMap<>();
        row3.put(null, 5L);
        Map<String, Object> row4 = new HashMap<>();
        row4.put("cnt", 4L);
        when(tutorViolationMapper.countMonthlyGroupByTutorIds(any(), any(), any()))
                .thenReturn(List.of(row1, row2, row3, row4));

        var result = controller.users(1L, 10L).getData();
        assertEquals(3, result.getRecords().size());
        AdminUserVO s = result.getRecords().get(0);
        assertEquals("138****8000", s.getPhone());
        assertEquals(0, s.getMonthlyViolationCount());
        assertNull(s.getTutorStatus());
        assertEquals(false, s.getBanned());

        AdminUserVO bt = result.getRecords().get(1);
        assertTrue(bt.getBanned());
        assertEquals(2, bt.getMonthlyViolationCount());
        assertEquals(2, bt.getTutorStatus());
        assertEquals(40, bt.getCreditScore());
        assertEquals(3, bt.getViolationCount());
        assertEquals(1, bt.getPenaltyOffline());
        assertNotNull(bt.getRestrictUntil());
        assertFalse(bt.getBanned() == null);

        AdminUserVO nt = result.getRecords().get(2);
        assertFalse(nt.getBanned());
        assertEquals(0, nt.getMonthlyViolationCount());
        assertNull(nt.getPhone());
    }

    @Test
    @DisplayName("AdminController：用户分页无老师时跳过家教/违规查询；老师查询返回 null 也安全")
    void usersSkipsQueriesForStudentsAndToleratesNullLists() {
        UserEntity student = new UserEntity();
        student.setId(4L); student.setRole(1);
        Page<UserEntity> page = new Page<>(1, 10, 1);
        page.setRecords(List.of(student));
        doReturn(page).when(userMapper).selectPage(any(Page.class), any(Wrapper.class));
        controller.users(1L, 10L);
        verify(tutorMapper, never()).selectList(any());
        verify(tutorViolationMapper, never()).countMonthlyGroupByTutorIds(any(), any(), any());

        UserEntity teacher = new UserEntity();
        teacher.setId(2L); teacher.setRole(2); teacher.setStatus(1);
        Page<UserEntity> page2 = new Page<>(1, 10, 1);
        page2.setRecords(List.of(teacher));
        doReturn(page2).when(userMapper).selectPage(any(Page.class), any(Wrapper.class));
        when(tutorMapper.selectList(any())).thenReturn(null);
        when(tutorViolationMapper.countMonthlyGroupByTutorIds(any(), any(), any())).thenReturn(null);
        var result = controller.users(1L, 10L).getData();
        assertEquals(1, result.getRecords().size());
        assertNull(result.getRecords().get(0).getTutorStatus());
    }

    @Test
    @DisplayName("AdminController：用户状态变更校验非法状态，启用/禁用分别联动处罚恢复与下架并清缓存")
    void changeUserStatusBranches() {
        assertEquals(400, assertThrows(BizException.class, () -> controller.changeUserStatus(2L, null, null)).getCode());
        assertEquals(400, assertThrows(BizException.class, () -> controller.changeUserStatus(2L, 2, null)).getCode());

        when(tutorMapper.restoreAfterPenalty(2L)).thenReturn(1);
        controller.changeUserStatus(2L, 1, "启用");
        verify(userMapper).updateStatusAndFreeze(2L, 1, null);
        verify(cacheEvictor).evictTutorList();
        verify(cacheEvictor).evictDashboard(2L);
        verify(userStatusCache).evict(2L);

        when(tutorMapper.restoreAfterPenalty(3L)).thenReturn(0);
        controller.changeUserStatus(3L, 1, null);
        verify(cacheEvictor, times(1)).evictTutorList();
        verify(cacheEvictor).evictDashboard(3L);
        verify(userStatusCache).evict(3L);

        controller.changeUserStatus(4L, 0, "违规");
        verify(userMapper).updateStatusOnly(4L, 0);
        verify(tutorMapper).offlineForPenalty(4L);
        verify(cacheEvictor, times(2)).evictTutorList();
        verify(cacheEvictor).evictDashboard(4L);
        verify(userStatusCache).evict(4L);
    }

    @Test
    @DisplayName("AdminController：解冻用户按恢复条数决定是否清老师列表缓存")
    void unfreezeUserBranches() {
        when(tutorMapper.restoreAfterPenalty(2L)).thenReturn(1);
        controller.unfreezeUser(2L, "解封");
        verify(userMapper).updateStatusAndFreeze(2L, 1, null);
        verify(cacheEvictor).evictTutorList();
        verify(cacheEvictor).evictDashboard(2L);
        verify(userStatusCache).evict(2L);

        when(tutorMapper.restoreAfterPenalty(3L)).thenReturn(0);
        controller.unfreezeUser(3L, null);
        verify(cacheEvictor, times(1)).evictTutorList();
        verify(cacheEvictor).evictDashboard(3L);
        verify(userStatusCache).evict(3L);
    }

    @Test
    @DisplayName("AdminController：管理员重置密码返回一次性临时密码并传当前管理员 ID")
    void resetUserPasswordDelegates() {
        UserContext.set(1L, UserContext.ROLE_ADMIN);
        when(userService.resetPasswordByAdmin(5L, 1L)).thenReturn("Tmp#123456");
        var resp = controller.resetUserPassword(5L, "用户忘记密码");
        assertEquals(200, resp.getCode());
        assertEquals("Tmp#123456", resp.getData());
        verify(userService).resetPasswordByAdmin(5L, 1L);
    }

    @Test
    @DisplayName("AdminController：操作日志分页支持全部筛选条件与空白参数跳过")
    void logsFiltersAndBlankBranches() {
        Page<AdminLogEntity> page = new Page<>(1, 10, 1);
        AdminLogEntity log = new AdminLogEntity();
        log.setId(1L);
        page.setRecords(List.of(log));
        doReturn(page).when(adminLogMapper).selectPage(any(Page.class), any(Wrapper.class));

        var resp = controller.logs(1L, 10L, "admin", "审核", "王", LocalDate.now().minusDays(1), LocalDate.now());
        assertEquals(1L, resp.getData().getTotal());
        assertEquals(1, resp.getData().getRecords().size());

        var resp2 = controller.logs(1L, 10L, " ", " ", " ", null, null);
        assertEquals(200, resp2.getCode());
        verify(adminLogMapper, times(2)).selectPage(any(Page.class), any(Wrapper.class));
    }

    @Test
    @DisplayName("AdminController：统计覆盖 0~5 状态、空状态/空金额、超时待介入、近 30 天趋势与空用户时间")
    void statsCoversAllStatusesAndNulls() {
        when(orderTimeoutProperties.getT3()).thenReturn(Duration.ofMinutes(15));
        when(userMapper.selectCount(any())).thenReturn(10L);
        UserEntity recent = new UserEntity();
        recent.setId(1L); recent.setCreateTime(LocalDateTime.now().minusDays(1));
        UserEntity noTime = new UserEntity();
        noTime.setId(2L); noTime.setCreateTime(null);
        UserEntity oldUser = new UserEntity();
        oldUser.setId(3L); oldUser.setCreateTime(LocalDateTime.now().minusDays(40));
        when(userMapper.selectList(any())).thenReturn(List.of(recent, noTime, oldUser));
        when(tutorMapper.selectCount(any(LambdaQueryWrapper.class))).thenReturn(4L);
        when(tutorMapper.selectCount(isNull())).thenReturn(11L);
        when(complaintMapper.selectCount(any())).thenReturn(2L);
        when(tutorViolationMapper.selectCount(any())).thenReturn(3L);

        List<AppointmentEntity> orders = new ArrayList<>();
        orders.add(order(0, null, LocalDateTime.now().minusMinutes(20)));
        orders.add(order(0, null, LocalDateTime.now().minusMinutes(1)));
        orders.add(order(0, null, null));
        AppointmentEntity finished = order(3, new BigDecimal("100.50"), LocalDateTime.now().minusDays(1));
        orders.add(finished);
        orders.add(order(3, null, LocalDateTime.now().minusDays(2)));
        orders.add(order(4, null, LocalDateTime.now().minusDays(3)));
        orders.add(order(5, null, LocalDateTime.now().minusDays(4)));
        orders.add(order(1, null, LocalDateTime.now().minusDays(40)));
        orders.add(order(2, null, null));
        AppointmentEntity nullStatus = new AppointmentEntity();
        nullStatus.setCreateTime(null);
        orders.add(nullStatus);
        when(appointmentMapper.selectList((Wrapper<AppointmentEntity>) isNull())).thenReturn(orders);

        Map<String, Object> data = controller.stats().getData();
        assertEquals(10L, data.get("userCount"));
        assertEquals(11L, data.get("tutorCount"));
        assertEquals(4L, data.get("onlineTutorCount"));
        assertEquals(10L, data.get("orderCount"));
        assertEquals(2L, data.get("finishedOrderCount"));
        assertEquals(3L, data.get("pendingOrderCount"));
        assertEquals(1L, data.get("pendingInterventionCount"));
        assertEquals(2L, data.get("cancelledOrderCount"));
        assertEquals(0, new BigDecimal("100.50").compareTo((BigDecimal) data.get("totalIncome")));
        assertEquals(2L, data.get("pendingComplaints"));
        assertEquals(3L, data.get("violationCount"));
        assertEquals(30, ((List<?>) data.get("trend")).size());
        assertEquals(6, ((List<?>) data.get("statusDistribution")).size());
        Map<?, ?> status0 = (Map<?, ?>) ((List<?>) data.get("statusDistribution")).get(0);
        assertEquals(3L, status0.get("count"));
    }

    @Test
    @DisplayName("AdminController：学科分布按订单数→完课数→科目ID排序，缺失/无效科目归为未知科目")
    void statsSubjectDistributionGroupsAndSorts() {
        stubStatsBasics();
        List<AppointmentEntity> orders = new ArrayList<>();
        // 科目2：3 单 2 完课；科目1：3 单 1 完课（同单数按完课数降序）
        orders.add(order(3, 2L, null, new BigDecimal("100"), null));
        orders.add(order(1, 2L, null, new BigDecimal("100"), null));
        orders.add(order(3, 2L, null, new BigDecimal("100"), null));
        orders.add(order(3, 1L, null, new BigDecimal("100"), null));
        orders.add(order(2, 1L, null, new BigDecimal("100"), null));
        orders.add(order(4, 1L, null, new BigDecimal("100"), null));
        // 科目3：2 单 0 完课（科目表中名称为空 → 未知科目）
        orders.add(order(1, 3L, null, new BigDecimal("100"), null));
        orders.add(order(5, 3L, null, new BigDecimal("100"), null));
        // 科目4：1 单 1 完课（科目表缺失 → 未知科目）
        orders.add(order(3, 4L, null, new BigDecimal("100"), null));
        // 未填科目：1 单 0 完课（subjectId=null，排最后）
        orders.add(order(1, null, null, new BigDecimal("100"), null));
        // 科目5、6 同单数同完课数：按 subjectId 升序
        orders.add(order(1, 6L, null, new BigDecimal("100"), null));
        orders.add(order(1, 5L, null, new BigDecimal("100"), null));
        when(appointmentMapper.selectList((Wrapper<AppointmentEntity>) isNull())).thenReturn(orders);

        SubjectEntity s1 = subject(1L, "数学");
        SubjectEntity s2 = subject(2L, "英语");
        SubjectEntity s3 = subject(3L, "   ");
        SubjectEntity sNullName = subject(4L, null);
        SubjectEntity sNullId = subject(null, "幽灵");
        when(subjectMapper.selectBatchIds(any())).thenReturn(
                java.util.Arrays.asList(null, sNullId, sNullName, s3, s1, s2));

        Map<String, Object> data = controller.stats().getData();
        List<Map<String, Object>> dist = (List<Map<String, Object>>) data.get("subjectDistribution");
        assertEquals(7, dist.size());

        assertEquals(2L, dist.get(0).get("subjectId"));
        assertEquals("英语", dist.get(0).get("subjectName"));
        assertEquals(3L, dist.get(0).get("orderCount"));
        assertEquals(2L, dist.get(0).get("finishedCount"));

        assertEquals(1L, dist.get(1).get("subjectId"));
        assertEquals("数学", dist.get(1).get("subjectName"));
        assertEquals(3L, dist.get(1).get("orderCount"));
        assertEquals(1L, dist.get(1).get("finishedCount"));

        assertEquals(3L, dist.get(2).get("subjectId"));
        assertEquals("未知科目", dist.get(2).get("subjectName"));
        assertEquals(2L, dist.get(2).get("orderCount"));
        assertEquals(0L, dist.get(2).get("finishedCount"));

        assertEquals(4L, dist.get(3).get("subjectId"));
        assertEquals("未知科目", dist.get(3).get("subjectName"));
        assertEquals(1L, dist.get(3).get("finishedCount"));

        assertEquals(5L, dist.get(4).get("subjectId"));
        assertEquals(6L, dist.get(5).get("subjectId"));
        assertEquals(1L, dist.get(5).get("orderCount"));

        assertNull(dist.get(6).get("subjectId"));
        assertEquals("未知科目", dist.get(6).get("subjectName"));
        assertEquals(1L, dist.get(6).get("orderCount"));
        assertEquals(0L, dist.get(6).get("finishedCount"));
    }

    @Test
    @DisplayName("AdminController：老师完课排行仅统计已完成单，按完课数→金额→ID排序并截断Top5，姓名逐级回退")
    void statsTopTutorsGroupsSortsLimitsAndFallsBack() {
        stubStatsBasics();
        List<AppointmentEntity> orders = new ArrayList<>();
        // 老师10：3 单完成，金额 100+200=300
        orders.add(order(3, 1L, 10L, new BigDecimal("100"), null));
        orders.add(order(3, 1L, 10L, new BigDecimal("200"), null));
        orders.add(order(3, 1L, 10L, null, null));
        // 老师11、12：3 单完成、金额均 200 → 按 tutorId 升序
        orders.add(order(3, 1L, 11L, new BigDecimal("200"), null));
        orders.add(order(3, 1L, 11L, null, null));
        orders.add(order(3, 1L, 11L, null, null));
        orders.add(order(3, 1L, 12L, new BigDecimal("200"), null));
        orders.add(order(3, 1L, 12L, null, null));
        orders.add(order(3, 1L, 12L, null, null));
        // 老师13：2 单完成金额高但完课数少，排后
        orders.add(order(3, 1L, 13L, new BigDecimal("1000"), null));
        orders.add(order(3, 1L, 13L, null, null));
        // 老师14：2 单完成且金额全空 → 0
        orders.add(order(3, 1L, 14L, null, null));
        orders.add(order(3, 1L, 14L, null, null));
        // 老师15：1 单完成，排第 6 被截断
        orders.add(order(3, 1L, 15L, new BigDecimal("9999"), null));
        // 未填老师：1 单完成，同样被截断
        orders.add(order(3, 1L, null, new BigDecimal("9999"), null));
        // 非已完成订单不计入排行
        orders.add(order(1, 1L, 10L, new BigDecimal("500"), null));
        orders.add(order(0, 1L, 16L, new BigDecimal("500"), null));
        when(appointmentMapper.selectList((Wrapper<AppointmentEntity>) isNull())).thenReturn(orders);

        UserEntity u10 = user(10L, "王老师", "t10");
        UserEntity u11 = user(11L, null, "t11");
        UserEntity u12 = user(12L, "  ", "  ");
        UserEntity u14 = user(14L, null, null);
        UserEntity uNullId = user(null, "无ID", "x");
        when(userMapper.selectBatchIds(any())).thenReturn(
                java.util.Arrays.asList(null, uNullId, u10, u11, u12, u14));

        Map<String, Object> data = controller.stats().getData();
        List<Map<String, Object>> top = (List<Map<String, Object>>) data.get("topTutorsByFinished");
        assertEquals(5, top.size());

        assertEquals(10L, top.get(0).get("tutorId"));
        assertEquals("王老师", top.get(0).get("tutorName"));
        assertEquals(3L, top.get(0).get("finishedCount"));
        assertEquals(0, new BigDecimal("300").compareTo((BigDecimal) top.get(0).get("totalIncome")));

        assertEquals(11L, top.get(1).get("tutorId"));
        assertEquals("t11", top.get(1).get("tutorName"));
        assertEquals(3L, top.get(1).get("finishedCount"));
        assertEquals(0, new BigDecimal("200").compareTo((BigDecimal) top.get(1).get("totalIncome")));

        assertEquals(12L, top.get(2).get("tutorId"));
        assertEquals("老师#12", top.get(2).get("tutorName"));
        assertEquals(0, new BigDecimal("200").compareTo((BigDecimal) top.get(2).get("totalIncome")));

        assertEquals(13L, top.get(3).get("tutorId"));
        assertEquals("老师#13", top.get(3).get("tutorName"));
        assertEquals(2L, top.get(3).get("finishedCount"));
        assertEquals(0, new BigDecimal("1000").compareTo((BigDecimal) top.get(3).get("totalIncome")));

        assertEquals(14L, top.get(4).get("tutorId"));
        assertEquals("老师#14", top.get(4).get("tutorName"));
        assertEquals(2L, top.get(4).get("finishedCount"));
        assertEquals(0, BigDecimal.ZERO.compareTo((BigDecimal) top.get(4).get("totalIncome")));

        // 批量取用户一次，避免 N+1
        verify(userMapper, times(1)).selectBatchIds(any());
    }

    @Test
    @DisplayName("AdminController：批量查询返回null/空数据时统计降级不报错，无老师ID回退「老师」")
    void statsToleratesNullBatchResultsAndMissingIds() {
        stubStatsBasics();
        List<AppointmentEntity> orders = new ArrayList<>();
        orders.add(order(3, 9L, 8L, new BigDecimal("50"), null));
        orders.add(order(3, null, null, null, null));
        when(appointmentMapper.selectList((Wrapper<AppointmentEntity>) isNull())).thenReturn(orders);
        when(subjectMapper.selectBatchIds(any())).thenReturn(null);
        when(userMapper.selectBatchIds(any())).thenReturn(null);

        Map<String, Object> data = controller.stats().getData();
        List<Map<String, Object>> dist = (List<Map<String, Object>>) data.get("subjectDistribution");
        assertEquals(2, dist.size());
        assertEquals(9L, dist.get(0).get("subjectId"));
        assertEquals("未知科目", dist.get(0).get("subjectName"));
        assertNull(dist.get(1).get("subjectId"));
        assertEquals("未知科目", dist.get(1).get("subjectName"));

        List<Map<String, Object>> top = (List<Map<String, Object>>) data.get("topTutorsByFinished");
        assertEquals(2, top.size());
        assertEquals(8L, top.get(0).get("tutorId"));
        assertEquals("老师#8", top.get(0).get("tutorName"));
        assertEquals(0, new BigDecimal("50").compareTo((BigDecimal) top.get(0).get("totalIncome")));
        assertNull(top.get(1).get("tutorId"));
        assertEquals("老师", top.get(1).get("tutorName"));
        assertEquals(0, BigDecimal.ZERO.compareTo((BigDecimal) top.get(1).get("totalIncome")));
    }

    @Test
    @DisplayName("AdminController：无订单时学科分布与完课排行均为空数组且不批量查询")
    void statsEmptyOrdersReturnEmptyDistributions() {
        stubStatsBasics();
        when(appointmentMapper.selectList((Wrapper<AppointmentEntity>) isNull())).thenReturn(List.of());

        Map<String, Object> data = controller.stats().getData();
        assertTrue(((List<?>) data.get("subjectDistribution")).isEmpty());
        assertTrue(((List<?>) data.get("topTutorsByFinished")).isEmpty());
        verify(subjectMapper, never()).selectBatchIds(any());
        verify(userMapper, never()).selectBatchIds(any());
    }

    private void stubStatsBasics() {
        when(orderTimeoutProperties.getT3()).thenReturn(Duration.ofMinutes(15));
        when(userMapper.selectCount(any())).thenReturn(10L);
        when(userMapper.selectList(any())).thenReturn(List.of());
        when(tutorMapper.selectCount(any(LambdaQueryWrapper.class))).thenReturn(4L);
        when(tutorMapper.selectCount(isNull())).thenReturn(11L);
        when(complaintMapper.selectCount(any())).thenReturn(2L);
        when(tutorViolationMapper.selectCount(any())).thenReturn(3L);
    }

    @Test
    @DisplayName("AdminController：管理员排班查看/干预校验目标为老师并委托服务")
    void tutorAvailabilityAdminDelegates() {
        UserEntity tutorUser = new UserEntity();
        tutorUser.setId(2L);
        tutorUser.setRole(2);
        when(userMapper.selectById(2L)).thenReturn(tutorUser);
        com.tutor.platform.vo.TutorAvailabilityVO vo = com.tutor.platform.vo.TutorAvailabilityVO.builder().build();
        when(tutorAvailabilityService.getMyAvailability(2L)).thenReturn(vo);
        when(tutorAvailabilityService.saveMyAvailability(eq(2L), any())).thenReturn(vo);
        when(tutorAvailabilityService.saveException(eq(2L), any())).thenReturn(vo);
        when(tutorAvailabilityService.saveExceptionBatch(eq(2L), any())).thenReturn(vo);
        when(tutorAvailabilityService.deleteException(2L, "2027-01-05", "09:00-11:00")).thenReturn(vo);
        when(tutorAvailabilityService.cleanupExpiredExceptions(null)).thenReturn(3);

        assertEquals(vo, controller.tutorAvailability(2L).getData());
        assertEquals(vo, controller.saveTutorAvailability(2L, new com.tutor.platform.dto.TutorAvailabilitySaveDTO()).getData());
        assertEquals(vo, controller.saveTutorAvailabilityException(2L, new com.tutor.platform.dto.TutorAvailabilityExceptionDTO()).getData());
        assertEquals(vo, controller.saveTutorAvailabilityExceptionBatch(2L, new com.tutor.platform.dto.TutorAvailabilityBatchExceptionDTO()).getData());
        assertEquals(vo, controller.deleteTutorAvailabilityException(2L, "2027-01-05", "09:00-11:00").getData());
        assertEquals(3, controller.cleanupExpiredAvailabilityExceptions().getData());
        verify(tutorAvailabilityService).cleanupExpiredExceptions(null);
    }

    @Test
    @DisplayName("AdminController：管理员排班接口目标不存在/非老师账号返回404且不调用服务")
    void tutorAvailabilityAdminRejectsNonTutor() {
        when(userMapper.selectById(99L)).thenReturn(null);
        BizException e = assertThrows(BizException.class, () -> controller.tutorAvailability(99L));
        assertEquals(404, e.getCode());
        assertEquals("老师不存在或不是老师账号", e.getMessage());

        UserEntity student = new UserEntity();
        student.setId(4L);
        student.setRole(1);
        when(userMapper.selectById(4L)).thenReturn(student);
        assertEquals(404, assertThrows(BizException.class, () -> controller.saveTutorAvailability(4L, null)).getCode());
        UserEntity noRole = new UserEntity();
        noRole.setId(5L);
        when(userMapper.selectById(5L)).thenReturn(noRole);
        assertEquals(404, assertThrows(BizException.class, () -> controller.tutorAvailability(5L)).getCode());
        assertEquals(404, assertThrows(BizException.class, () -> controller.tutorAvailability(null)).getCode());
        verify(tutorAvailabilityService, never()).getMyAvailability(anyLong());
    }

    private SubjectEntity subject(Long id, String name) {
        SubjectEntity s = new SubjectEntity();
        s.setId(id);
        s.setName(name);
        return s;
    }

    private UserEntity user(Long id, String realName, String username) {
        UserEntity u = new UserEntity();
        u.setId(id);
        u.setRealName(realName);
        u.setUsername(username);
        return u;
    }

    private AppointmentEntity order(Integer status, Long subjectId, Long tutorId, BigDecimal price, LocalDateTime createTime) {
        AppointmentEntity o = order(status, price, createTime);
        o.setSubjectId(subjectId);
        o.setTutorId(tutorId);
        return o;
    }

    private AppointmentEntity order(Integer status, BigDecimal price, LocalDateTime createTime) {
        AppointmentEntity o = new AppointmentEntity();
        o.setStatus(status);
        o.setTotalPrice(price);
        o.setCreateTime(createTime);
        return o;
    }
}