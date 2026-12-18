package com.tutor.platform.service.impl;

import com.tutor.platform.common.CacheEvictor;
import com.tutor.platform.config.PenaltyProperties;
import com.tutor.platform.entity.TutorEntity;
import com.tutor.platform.entity.UserEntity;
import com.tutor.platform.mapper.TutorMapper;
import com.tutor.platform.mapper.TutorViolationMapper;
import com.tutor.platform.mapper.UserMapper;
import com.tutor.platform.service.MessageService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * 违规阶梯处罚单测：1-2 次提醒、3 次限制接单、5 次冻结、8 次封禁、到期自动解冻。
 */
class PenaltyServiceTest {

    private TutorMapper tutorMapper;
    private UserMapper userMapper;
    private TutorViolationMapper violationMapper;
    private MessageService messageService;
    private CacheEvictor cacheEvictor;
    private PenaltyServiceTestHolder ignored;
    private PenaltyServiceImpl service;

    private static final Long TUTOR_USER_ID = 2L;
    private static final Long TUTOR_ID = 1L;

    // 仅用于避免误用字段的占位内部类
    private static class PenaltyServiceTestHolder { }

    @BeforeEach
    void setUp() {
        tutorMapper = mock(TutorMapper.class);
        userMapper = mock(UserMapper.class);
        violationMapper = mock(TutorViolationMapper.class);
        messageService = mock(MessageService.class);
        cacheEvictor = mock(CacheEvictor.class);
        service = new PenaltyServiceImpl(tutorMapper, userMapper, violationMapper,
                messageService, cacheEvictor, new PenaltyProperties());
    }

    private TutorEntity tutor() {
        TutorEntity t = new TutorEntity();
        t.setId(TUTOR_ID);
        t.setUserId(TUTOR_USER_ID);
        return t;
    }

    @Test
    @DisplayName("当月第 3 次违规：限制接单 7 天并清理家教列表缓存")
    void thirdViolationRestricts() {
        when(violationMapper.countMonthly(eq(TUTOR_USER_ID), any(LocalDateTime.class), any(LocalDateTime.class)))
                .thenReturn(3L);
        when(tutorMapper.selectList(any())).thenReturn(List.of(tutor()));

        service.evaluate(TUTOR_USER_ID, LocalDateTime.of(2026, 12, 18, 10, 0));

        verify(tutorMapper).updateById(argThat((TutorEntity t) ->
                TUTOR_ID.equals(t.getId()) && t.getRestrictUntil() != null
                        && t.getRestrictUntil().isAfter(LocalDateTime.of(2026, 12, 18, 10, 0))));
        verify(cacheEvictor).evictTutorList();
        verify(messageService).send(eq(0L), eq(TUTOR_USER_ID), eq(3), contains("限制接单"));
        verify(userMapper, never()).updateStatusAndFreeze(anyLong(), anyInt(), any());
    }

    @Test
    @DisplayName("当月第 5 次违规：冻结账号 7 天并写 freeze_until")
    void fifthViolationFreezes() {
        when(violationMapper.countMonthly(eq(TUTOR_USER_ID), any(LocalDateTime.class), any(LocalDateTime.class)))
                .thenReturn(5L);
        when(tutorMapper.selectList(any())).thenReturn(List.of(tutor()));

        service.evaluate(TUTOR_USER_ID, LocalDateTime.of(2026, 12, 18, 10, 0));

        verify(userMapper).updateStatusAndFreeze(eq(TUTOR_USER_ID), eq(0), argThat(t ->
                t != null && t.isEqual(LocalDateTime.of(2026, 12, 25, 10, 0))));
        verify(messageService).send(eq(0L), eq(TUTOR_USER_ID), eq(3), contains("冻结"));
    }

    @Test
    @DisplayName("当月第 8 次违规：永久封禁（freeze_until 置 NULL）")
    void eighthViolationBans() {
        when(violationMapper.countMonthly(eq(TUTOR_USER_ID), any(LocalDateTime.class), any(LocalDateTime.class)))
                .thenReturn(8L);
        when(tutorMapper.selectList(any())).thenReturn(List.of(tutor()));

        service.evaluate(TUTOR_USER_ID, LocalDateTime.of(2026, 12, 18, 10, 0));

        verify(userMapper).updateStatusAndFreeze(eq(TUTOR_USER_ID), eq(0), isNull());
        verify(messageService).send(eq(0L), eq(TUTOR_USER_ID), eq(3), contains("永久封禁"));
    }

    @Test
    @DisplayName("当月第 1 次违规：只发阶梯提醒，不处罚")
    void firstViolationOnlyWarns() {
        when(violationMapper.countMonthly(eq(TUTOR_USER_ID), any(LocalDateTime.class), any(LocalDateTime.class)))
                .thenReturn(1L);
        when(tutorMapper.selectList(any())).thenReturn(List.of(tutor()));

        service.evaluate(TUTOR_USER_ID, LocalDateTime.of(2026, 12, 18, 10, 0));

        verify(tutorMapper, never()).updateById(any(TutorEntity.class));
        verify(userMapper, never()).updateStatusAndFreeze(anyLong(), anyInt(), any());
        verify(messageService).send(eq(0L), eq(TUTOR_USER_ID), eq(3), contains("已累计 1 次"));
    }

    @Test
    @DisplayName("到期自动解冻：仅条件恢复成功的账号发通知并计数")
    void restoreExpired() {
        UserEntity u = new UserEntity();
        u.setId(77L);
        when(userMapper.selectExpiredFrozen(any(LocalDateTime.class))).thenReturn(List.of(u));
        when(userMapper.restoreIfExpired(eq(77L), any(LocalDateTime.class))).thenReturn(1);

        assertEquals(1, service.restoreExpired(LocalDateTime.now()));
        verify(messageService).send(eq(0L), eq(77L), eq(3), contains("自动解冻"));
    }
}