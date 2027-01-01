package com.tutor.platform.controller;

import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.tutor.platform.config.OrderTimeoutProperties;
import com.tutor.platform.config.PenaltyProperties;
import com.tutor.platform.common.CacheEvictor;
import com.tutor.platform.security.UserStatusCache;
import com.tutor.platform.entity.AppointmentEntity;
import com.tutor.platform.entity.UserEntity;
import com.tutor.platform.mapper.AdminLogMapper;
import com.tutor.platform.mapper.AppointmentMapper;
import com.tutor.platform.mapper.ComplaintMapper;
import com.tutor.platform.mapper.SubjectMapper;
import com.tutor.platform.mapper.TutorMapper;
import com.tutor.platform.mapper.TutorViolationMapper;
import com.tutor.platform.mapper.UserMapper;
import com.tutor.platform.service.OrderService;
import com.tutor.platform.service.TutorService;
import com.tutor.platform.service.UserService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@SuppressWarnings("unchecked")
class AdminControllerFollowupTest {

    @Mock TutorService tutorService;
    @Mock OrderService orderService;
    @Mock UserService userService;
    @Mock UserMapper userMapper;
    @Mock TutorMapper tutorMapper;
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

    @InjectMocks
    AdminController controller;

    @Test
    @DisplayName("解除接单限制：账号正常时恢复处罚下架信息并清空限制标记，同时失效列表/看板/状态缓存")
    void clearRestrictionRestoresActiveTutor() {
        UserEntity u = new UserEntity();
        u.setId(2L);
        u.setStatus(1);
        u.setFreezeUntil(null);
        when(userMapper.selectById(2L)).thenReturn(u);

        controller.clearRestriction(2L, "申诉通过");

        verify(tutorMapper).restoreAfterPenalty(2L);
        verify(tutorMapper).clearRestriction(2L);
        verify(cacheEvictor).evictTutorList();
        verify(cacheEvictor).evictDashboard(2L);
        verify(userStatusCache).evict(2L);
    }

    @Test
    @DisplayName("解除接单限制：账号仍被禁用/冻结时不恢复上架，只清限制字段并保留处罚下架标记")
    void clearRestrictionDoesNotRestoreDisabledUser() {
        UserEntity u = new UserEntity();
        u.setId(2L);
        u.setStatus(0);
        when(userMapper.selectById(2L)).thenReturn(u);

        controller.clearRestriction(2L, "仅解除限制");

        verify(tutorMapper, never()).restoreAfterPenalty(anyLong());
        verify(tutorMapper, never()).clearRestriction(2L);
        verify(tutorMapper).clearRestrictionKeepOffline(2L);
        verify(cacheEvictor).evictTutorList();
    }

    @Test
    @DisplayName("管理端统计：已上架家教按 tutor.status=1 统计，待介入订单只统计超过 T3 的待确认订单")
    void statsUseTutorStatusAndT3InterventionCount() {
        when(orderTimeoutProperties.getT3()).thenReturn(Duration.ofMinutes(15));
        when(userMapper.selectCount(any())).thenReturn(10L);
        when(userMapper.selectList(any())).thenReturn(List.of());
        when(tutorMapper.selectCount(any())).thenReturn(4L);
        when(complaintMapper.selectCount(any())).thenReturn(0L);
        when(tutorViolationMapper.selectCount(any())).thenReturn(0L);

        AppointmentEntity oldPending = new AppointmentEntity();
        oldPending.setStatus(0);
        oldPending.setCreateTime(LocalDateTime.now().minusMinutes(20));
        AppointmentEntity freshPending = new AppointmentEntity();
        freshPending.setStatus(0);
        freshPending.setCreateTime(LocalDateTime.now().minusMinutes(2));
        AppointmentEntity finished = new AppointmentEntity();
        finished.setStatus(3);
        finished.setTotalPrice(new BigDecimal("500.00"));
        when(appointmentMapper.selectList((Wrapper<AppointmentEntity>) isNull()))
                .thenReturn(List.of(oldPending, freshPending, finished));

        Map<String, Object> data = controller.stats().getData();

        assertEquals(4L, data.get("onlineTutorCount"));
        assertEquals(2L, data.get("pendingOrderCount"));
        assertEquals(1L, data.get("pendingInterventionCount"), "仅超过 T3 的 1 笔进入待介入");
        assertEquals(1L, data.get("finishedOrderCount"));
    }
}