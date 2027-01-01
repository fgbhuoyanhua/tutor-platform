package com.tutor.platform.controller;

import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.tutor.platform.common.CacheEvictor;
import com.tutor.platform.config.OrderTimeoutProperties;
import com.tutor.platform.config.PenaltyProperties;
import com.tutor.platform.entity.AdminLogEntity;
import com.tutor.platform.entity.AppointmentEntity;
import com.tutor.platform.entity.SubjectEntity;
import com.tutor.platform.entity.TutorEntity;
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
import com.tutor.platform.vo.AdminUserVO;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@SuppressWarnings({"unchecked", "rawtypes"})
class AdminControllerGapTest {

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

    @Test
    @DisplayName("科目：计数 null 视为无重名/无子分类/无引用，可正常新增、改名校验与删除")
    void subjectNullCountBranches() {
        when(subjectMapper.selectCount(any())).thenReturn(null);
        when(subjectMapper.insert(any(SubjectEntity.class))).thenReturn(1);
        assertEquals(200, controller.addSubject("物理", 0L, 1).getCode());
        verify(subjectMapper).insert(any(SubjectEntity.class));

        SubjectEntity old = new SubjectEntity();
        old.setId(1L);
        old.setName("旧物理");
        old.setSort(4);
        when(subjectMapper.selectById(1L)).thenReturn(old);
        assertEquals(200, controller.updateSubject(1L, " 物理 ", null).getCode());
        assertEquals("物理", old.getName());
        assertEquals(4, old.getSort());
        verify(subjectMapper).updateById(old);

        when(tutorMapper.selectCount(any())).thenReturn(null);
        assertEquals(200, controller.deleteSubject(1L).getCode());
        verify(subjectMapper).deleteById(1L);
    }

    @Test
    @DisplayName("clearRestriction：账号不存在/状态为空/禁用/冻结保留处罚下架；正常账号恢复处罚下架并清限制")
    void clearRestrictionBranches() {
        when(userMapper.selectById(100L)).thenReturn(null);

        UserEntity nullStatus = new UserEntity();
        nullStatus.setId(101L);
        nullStatus.setStatus(null);
        when(userMapper.selectById(101L)).thenReturn(nullStatus);

        UserEntity disabled = new UserEntity();
        disabled.setId(102L);
        disabled.setStatus(0);
        when(userMapper.selectById(102L)).thenReturn(disabled);

        UserEntity frozen = new UserEntity();
        frozen.setId(103L);
        frozen.setStatus(1);
        frozen.setFreezeUntil(LocalDateTime.of(2026, 12, 31, 0, 0));
        when(userMapper.selectById(103L)).thenReturn(frozen);

        UserEntity active = new UserEntity();
        active.setId(104L);
        active.setStatus(1);
        active.setFreezeUntil(null);
        when(userMapper.selectById(104L)).thenReturn(active);

        for (long id : new long[]{100L, 101L, 102L, 103L}) {
            assertEquals(200, controller.clearRestriction(id, "测试").getCode());
        }
        verify(tutorMapper, times(4)).clearRestrictionKeepOffline(any());
        verify(tutorMapper, never()).restoreAfterPenalty(any());
        verify(tutorMapper, never()).clearRestriction(any());

        assertEquals(200, controller.clearRestriction(104L, null).getCode());
        verify(tutorMapper).restoreAfterPenalty(104L);
        verify(tutorMapper).clearRestriction(104L);
        verify(cacheEvictor, times(5)).evictTutorList();
        verify(cacheEvictor, times(5)).evictDashboard(any());
        verify(userStatusCache, times(5)).evict(any());
    }

    @Test
    @DisplayName("users：null 角色/状态与封禁判定各短路条件，异常违规计数行忽略")
    void usersRoleStatusAndBannedBoundaries() {
        UserEntity nullRole = user(6L, null, null, null);
        UserEntity u3 = user(3L, 2, 0, LocalDateTime.of(2026, 12, 31, 0, 0));
        UserEntity u4 = user(4L, 2, 0, null);
        UserEntity u5 = user(5L, 2, 0, null);
        UserEntity u7 = user(7L, 2, null, null);
        Page<UserEntity> page = new Page<>(1, 10, 5);
        page.setRecords(List.of(nullRole, u3, u4, u5, u7));
        when(userMapper.selectPage(any(Page.class), any(Wrapper.class))).thenReturn(page);

        TutorEntity t3 = tutor(3L, 5, 2);
        TutorEntity t4 = tutor(4L, null, 2);
        TutorEntity t5 = tutor(5L, 2, 2);
        TutorEntity t7 = tutor(7L, 3, 2);
        when(tutorMapper.selectList(any())).thenReturn(List.of(t3, t4, t5, t7));
        when(penaltyProperties.getBanCount()).thenReturn(3);
        Map<String, Object> badCntRow = new HashMap<>();
        badCntRow.put("cnt", "5");
        Map<String, Object> noTutorRow = new HashMap<>();
        noTutorRow.put("cnt", 5L);
        when(tutorViolationMapper.countMonthlyGroupByTutorIds(any(), any(), any()))
                .thenReturn(List.of(badCntRow, noTutorRow));

        List<AdminUserVO> records = controller.users(1L, 10L).getData().getRecords();

        assertEquals(5, records.size());
        assertNull(records.get(0).getRole());
        assertNull(records.get(0).getTutorStatus());
        assertFalse(records.get(0).getBanned());
        assertFalse(records.get(1).getBanned(), "freezeUntil 非空不应判为永久封禁");
        assertFalse(records.get(2).getBanned(), "违规次数 null 不应判为封禁");
        assertFalse(records.get(3).getBanned(), "违规次数低于封禁阈值不应判为封禁");
        assertFalse(records.get(4).getBanned(), "状态 null 不应判为封禁");
        assertEquals(0, records.get(0).getMonthlyViolationCount());
        verify(userMapper).selectPage(any(Page.class), any(Wrapper.class));
    }

    @Test
    @DisplayName("logs：筛选参数全为 null 时跳过对应条件，仍正常分页")
    void logsAllNullFilters() {
        Page<AdminLogEntity> page = new Page<>(1, 10, 0);
        when(adminLogMapper.selectPage(any(Page.class), any(Wrapper.class))).thenReturn(page);

        assertEquals(200, controller.logs(1L, 10L, null, null, null, null, null).getCode());
        verify(adminLogMapper).selectPage(any(Page.class), any(Wrapper.class));
    }

    @Test
    @DisplayName("stats：状态值超过 5 时不计入 0-5 分布，也不误计入待确认/取消指标")
    void statsOutOfRangeStatusIgnored() {
        when(orderTimeoutProperties.getT3()).thenReturn(Duration.ofMinutes(15));
        when(userMapper.selectCount(any())).thenReturn(0L);
        when(userMapper.selectList(any())).thenReturn(List.of());
        when(tutorMapper.selectCount(any())).thenReturn(0L);
        when(complaintMapper.selectCount(any())).thenReturn(0L);
        when(tutorViolationMapper.selectCount(any())).thenReturn(0L);
        AppointmentEntity s6 = order(6, LocalDateTime.now());
        AppointmentEntity s9 = order(9, LocalDateTime.now());
        when(appointmentMapper.selectList((Wrapper<AppointmentEntity>) isNull()))
                .thenReturn(List.of(s6, s9));

        Map<String, Object> data = controller.stats().getData();

        assertEquals(2L, data.get("orderCount"));
        assertEquals(0L, data.get("pendingOrderCount"));
        assertEquals(0L, data.get("cancelledOrderCount"));
        assertEquals(6, ((List<?>) data.get("statusDistribution")).size());
        for (Object item : (List<?>) data.get("statusDistribution")) {
            assertEquals(0L, ((Map<?, ?>) item).get("count"));
        }
    }

    private UserEntity user(Long id, Integer role, Integer status, LocalDateTime freezeUntil) {
        UserEntity u = new UserEntity();
        u.setId(id);
        u.setRole(role);
        u.setStatus(status);
        u.setFreezeUntil(freezeUntil);
        u.setUsername("u" + id);
        return u;
    }

    private TutorEntity tutor(Long userId, Integer violationCount, Integer status) {
        TutorEntity t = new TutorEntity();
        t.setId(userId + 100);
        t.setUserId(userId);
        t.setViolationCount(violationCount);
        t.setStatus(status);
        return t;
    }

    private AppointmentEntity order(Integer status, LocalDateTime createTime) {
        AppointmentEntity o = new AppointmentEntity();
        o.setStatus(status);
        o.setCreateTime(createTime);
        return o;
    }
}