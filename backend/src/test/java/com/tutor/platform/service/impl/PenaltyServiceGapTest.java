package com.tutor.platform.service.impl;

import com.tutor.platform.common.CacheEvictor;
import com.tutor.platform.config.PenaltyProperties;
import com.tutor.platform.entity.TutorEntity;
import com.tutor.platform.entity.UserEntity;
import com.tutor.platform.mapper.TutorMapper;
import com.tutor.platform.mapper.TutorViolationMapper;
import com.tutor.platform.mapper.UserMapper;
import com.tutor.platform.security.UserStatusCache;
import com.tutor.platform.service.MessageService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class PenaltyServiceGapTest {

    private static final Long TUTOR_USER_ID = 2L;
    private static final Long TUTOR_ID = 1L;
    private static final String PERIOD = "2026-12";
    private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 18, 10, 0);

    private TutorMapper tutorMapper;
    private UserMapper userMapper;
    private TutorViolationMapper violationMapper;
    private MessageService messageService;
    private CacheEvictor cacheEvictor;
    private UserStatusCache userStatusCache;
    private PenaltyProperties props;
    private PenaltyServiceImpl service;

    @BeforeEach
    void setUp() {
        tutorMapper = mock(TutorMapper.class);
        userMapper = mock(UserMapper.class);
        violationMapper = mock(TutorViolationMapper.class);
        messageService = mock(MessageService.class);
        cacheEvictor = mock(CacheEvictor.class);
        userStatusCache = mock(UserStatusCache.class);
        props = new PenaltyProperties();
        service = new PenaltyServiceImpl(tutorMapper, userMapper, violationMapper,
                messageService, cacheEvictor, props, userStatusCache);
    }

    private TutorEntity tutor(String period, Integer level) {
        TutorEntity t = new TutorEntity();
        t.setId(TUTOR_ID);
        t.setUserId(TUTOR_USER_ID);
        t.setPenaltyPeriod(period);
        t.setPenaltyLevel(level);
        return t;
    }

    private void monthlyCount(long cnt) {
        when(violationMapper.countMonthly(eq(TUTOR_USER_ID), any(LocalDateTime.class), any(LocalDateTime.class)))
                .thenReturn(cnt);
    }

    @Test
    @DisplayName("evaluate：用户为空、当月无违规、无老师档案时安全返回且不处罚")
    void evaluateEarlyReturnBranches() {
        service.evaluate(null, NOW);
        verifyNoInteractions(violationMapper, tutorMapper, userMapper, messageService);

        monthlyCount(0);
        service.evaluate(TUTOR_USER_ID, NOW);
        verify(tutorMapper, never()).selectList(any());

        monthlyCount(-1);
        service.evaluate(TUTOR_USER_ID, NOW);
        verify(tutorMapper, never()).selectList(any());

        monthlyCount(2);
        when(tutorMapper.selectList(any())).thenReturn(null);
        service.evaluate(TUTOR_USER_ID, NOW);
        verify(messageService, never()).send(anyLong(), anyLong(), anyInt(), anyString());

        when(tutorMapper.selectList(any())).thenReturn(Collections.emptyList());
        service.evaluate(TUTOR_USER_ID, NOW);
        verify(messageService, never()).send(anyLong(), anyLong(), anyInt(), anyString());
    }

    @Test
    @DisplayName("evaluate：now 为空使用当前自然月；同月已有等级但次数低于限制时不重复提醒")
    void evaluateNullNowAndAlreadyPunishedSkipTip() {
        monthlyCount(0);
        service.evaluate(TUTOR_USER_ID, null);
        LocalDateTime monthStart = LocalDateTime.now().withDayOfMonth(1).toLocalDate().atStartOfDay();
        LocalDateTime monthEnd = monthStart.plusMonths(1);
        verify(violationMapper).countMonthly(eq(TUTOR_USER_ID), eq(monthStart), eq(monthEnd));

        monthlyCount(2);
        when(tutorMapper.selectList(any())).thenReturn(List.of(tutor(PERIOD, 1)));
        service.evaluate(TUTOR_USER_ID, NOW);
        verify(messageService, never()).send(anyLong(), anyLong(), anyInt(), anyString());
        verify(tutorMapper, never()).casPenaltyLevel(anyLong(), anyString(), anyInt());
    }

    @Test
    @DisplayName("evaluate：同月 period 匹配但 penaltyLevel 为 null 视为未处罚，正常发首次提醒")
    void evaluateNullPenaltyLevelTreatedAsNone() {
        monthlyCount(1);
        when(tutorMapper.selectList(any())).thenReturn(List.of(tutor(PERIOD, null)));

        service.evaluate(TUTOR_USER_ID, NOW);

        verify(messageService).send(eq(0L), eq(TUTOR_USER_ID), eq(3), contains("已累计 1 次"));
        verify(tutorMapper, never()).casPenaltyLevel(anyLong(), anyString(), anyInt());
    }

    @Test
    @DisplayName("evaluate：处罚通知异常降级，不影响限制接单落库与缓存清理")
    void evaluateNotificationFailureDoesNotRollbackPenalty() {
        monthlyCount(3);
        when(tutorMapper.selectList(any())).thenReturn(List.of(tutor(null, null)));
        when(tutorMapper.casPenaltyLevel(TUTOR_ID, PERIOD, 1)).thenReturn(1);
        doThrow(new RuntimeException("message down"))
                .when(messageService).send(anyLong(), anyLong(), anyInt(), anyString());

        assertDoesNotThrow(() -> service.evaluate(TUTOR_USER_ID, NOW));

        verify(tutorMapper).updateById(any(TutorEntity.class));
        verify(cacheEvictor).evictTutorList();
    }

    @Test
    @DisplayName("restoreExpired：now 为空、列表 null/空、条件恢复失败、恢复上架 0 条均正确处理")
    void restoreExpiredBranches() {
        when(userMapper.selectExpiredFrozen(any(LocalDateTime.class))).thenReturn(null);
        assertEquals(0, service.restoreExpired(null));
        verify(userMapper).selectExpiredFrozen(any(LocalDateTime.class));

        when(userMapper.selectExpiredFrozen(any(LocalDateTime.class))).thenReturn(Collections.emptyList());
        assertEquals(0, service.restoreExpired(NOW));

        UserEntity skipped = new UserEntity();
        skipped.setId(10L);
        when(userMapper.selectExpiredFrozen(any(LocalDateTime.class))).thenReturn(List.of(skipped));
        when(userMapper.restoreIfExpired(eq(10L), any(LocalDateTime.class))).thenReturn(0);
        assertEquals(0, service.restoreExpired(NOW));
        verify(tutorMapper, never()).restoreAfterPenalty(10L);
        verify(messageService, never()).send(eq(0L), eq(10L), eq(3), anyString());

        UserEntity noRelist = new UserEntity();
        noRelist.setId(11L);
        when(userMapper.selectExpiredFrozen(any(LocalDateTime.class))).thenReturn(List.of(noRelist));
        when(userMapper.restoreIfExpired(eq(11L), any(LocalDateTime.class))).thenReturn(1);
        when(tutorMapper.restoreAfterPenalty(11L)).thenReturn(0);
        assertEquals(1, service.restoreExpired(NOW));
        verify(cacheEvictor, never()).evictTutorList();
        verify(cacheEvictor).evictDashboard(11L);
        verify(userStatusCache).evict(11L);
        verify(messageService).send(eq(0L), eq(11L), eq(3), contains("自动解冻"));
    }

    @Test
    @DisplayName("scheduledRestore：开关关闭不扫描；恢复 0 条不记完成日志；恢复成功正常执行")
    void scheduledRestoreEnabledBranches() {
        props.setEnabled(false);
        service.scheduledRestore();
        verifyNoInteractions(userMapper);

        props.setEnabled(true);
        when(userMapper.selectExpiredFrozen(any(LocalDateTime.class))).thenReturn(Collections.emptyList());
        service.scheduledRestore();
        verify(userMapper).selectExpiredFrozen(any(LocalDateTime.class));

        UserEntity user = new UserEntity();
        user.setId(22L);
        when(userMapper.selectExpiredFrozen(any(LocalDateTime.class))).thenReturn(List.of(user));
        when(userMapper.restoreIfExpired(eq(22L), any(LocalDateTime.class))).thenReturn(1);
        when(tutorMapper.restoreAfterPenalty(22L)).thenReturn(1);
        service.scheduledRestore();
        verify(userStatusCache).evict(22L);
        verify(messageService).send(eq(0L), eq(22L), eq(3), contains("自动解冻"));
    }

    @Test
    @DisplayName("scheduledRestore：扫描过程异常被吞掉，不向调度线程抛出")
    void scheduledRestoreExceptionIsSwallowed() {
        when(userMapper.selectExpiredFrozen(any(LocalDateTime.class)))
                .thenThrow(new RuntimeException("db down"));
        assertDoesNotThrow(() -> service.scheduledRestore());
        verify(userMapper).selectExpiredFrozen(any(LocalDateTime.class));
    }
}