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
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 违规阶梯处罚单测：
 * 1–2 次提醒、达到 3 次限制接单、达到 5 次冻结、达到 8 次封禁、到期自动解冻；
 * 重点锁住「等级幂等」——重复调用不重复处罚、次数跳跃（2→4/2→5）仍能触发、
 * 换月归零、并发 CAS 失败不执行副作用。
 */
class PenaltyServiceTest {

    private TutorMapper tutorMapper;
    private UserMapper userMapper;
    private TutorViolationMapper violationMapper;
    private MessageService messageService;
    private CacheEvictor cacheEvictor;
    private UserStatusCache userStatusCache;
    private PenaltyServiceImpl service;

    private static final Long TUTOR_USER_ID = 2L;
    private static final Long TUTOR_ID = 1L;
    private static final String PERIOD = "2026-12";
    private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 18, 10, 0);

    @BeforeEach
    void setUp() {
        tutorMapper = mock(TutorMapper.class);
        userMapper = mock(UserMapper.class);
        violationMapper = mock(TutorViolationMapper.class);
        messageService = mock(MessageService.class);
        cacheEvictor = mock(CacheEvictor.class);
        userStatusCache = mock(UserStatusCache.class);
        service = new PenaltyServiceImpl(tutorMapper, userMapper, violationMapper,
                messageService, cacheEvictor, new PenaltyProperties(), userStatusCache);
    }

    private TutorEntity tutor(String period, int level) {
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

    private void casSucceeds() {
        when(tutorMapper.casPenaltyLevel(eq(TUTOR_ID), eq(PERIOD), anyInt())).thenReturn(1);
    }

    @Test
    @DisplayName("当月第 3 次违规：限制接单 7 天并清理家教列表缓存")
    void thirdViolationRestricts() {
        monthlyCount(3L);
        when(tutorMapper.selectList(any())).thenReturn(List.of(tutor(null, 0)));
        casSucceeds();

        service.evaluate(TUTOR_USER_ID, NOW);

        verify(tutorMapper).casPenaltyLevel(TUTOR_ID, PERIOD, 1);
        verify(tutorMapper).updateById(any(TutorEntity.class));
        verify(cacheEvictor).evictTutorList();
        verify(messageService).send(eq(0L), eq(TUTOR_USER_ID), eq(3), contains("限制接单"));
        verify(userMapper, never()).updateStatusAndFreeze(anyLong(), anyInt(), any());
    }

    @Test
    @DisplayName("次数从 2 直接跳到 4：仍按 >= 触发限制接单，不漏判")
    void jumpFromTwoToFourStillRestricts() {
        monthlyCount(4L);
        when(tutorMapper.selectList(any())).thenReturn(List.of(tutor(null, 0)));
        casSucceeds();

        service.evaluate(TUTOR_USER_ID, NOW);

        verify(tutorMapper).casPenaltyLevel(TUTOR_ID, PERIOD, 1);
        verify(tutorMapper).updateById(any(TutorEntity.class));
        verify(messageService).send(eq(0L), eq(TUTOR_USER_ID), eq(3), contains("限制接单"));
    }

    @Test
    @DisplayName("次数从 2 直接跳到 5：直接冻结账号并下架家教信息")
    void jumpFromTwoToFiveFreezesDirectly() {
        monthlyCount(5L);
        when(tutorMapper.selectList(any())).thenReturn(List.of(tutor(null, 0)));
        casSucceeds();

        service.evaluate(TUTOR_USER_ID, NOW);

        verify(tutorMapper).casPenaltyLevel(TUTOR_ID, PERIOD, 2);
        verify(userMapper).updateStatusAndFreeze(eq(TUTOR_USER_ID), eq(0),
                any(LocalDateTime.class));
        verify(tutorMapper).offlineForPenalty(TUTOR_USER_ID);
        verify(userStatusCache).evict(TUTOR_USER_ID);
        verify(cacheEvictor).evictTutorList();
        verify(messageService).send(eq(0L), eq(TUTOR_USER_ID), eq(3), contains("冻结"));
        verify(tutorMapper, never()).updateById(any(TutorEntity.class));
    }

    @Test
    @DisplayName("当月第 5 次违规：冻结 7 天、同步下架、清用户状态缓存")
    void fifthViolationFreezesAndOffshelves() {
        monthlyCount(5L);
        when(tutorMapper.selectList(any())).thenReturn(List.of(tutor(PERIOD, 1)));
        casSucceeds();

        service.evaluate(TUTOR_USER_ID, NOW);

        verify(userMapper).updateStatusAndFreeze(eq(TUTOR_USER_ID), eq(0),
                eq(LocalDateTime.of(2026, 12, 25, 10, 0)));
        verify(tutorMapper).offlineForPenalty(TUTOR_USER_ID);
        verify(userStatusCache).evict(TUTOR_USER_ID);
        verify(cacheEvictor).evictTutorList();
        verify(cacheEvictor).evictDashboard(TUTOR_USER_ID);
        verify(messageService).send(eq(0L), eq(TUTOR_USER_ID), eq(3), contains("冻结"));
    }

    @Test
    @DisplayName("当月第 8 次违规：永久封禁（freeze_until 置 NULL）并下架")
    void eighthViolationBans() {
        monthlyCount(8L);
        when(tutorMapper.selectList(any())).thenReturn(List.of(tutor(PERIOD, 1)));
        casSucceeds();

        service.evaluate(TUTOR_USER_ID, NOW);

        verify(tutorMapper).casPenaltyLevel(TUTOR_ID, PERIOD, 3);
        verify(userMapper).updateStatusAndFreeze(eq(TUTOR_USER_ID), eq(0), isNull());
        verify(tutorMapper).offlineForPenalty(TUTOR_USER_ID);
        verify(userStatusCache).evict(TUTOR_USER_ID);
        verify(messageService).send(eq(0L), eq(TUTOR_USER_ID), eq(3), contains("永久封禁"));
    }

    @Test
    @DisplayName("冻结后当月升到 8 次：从等级 2 升到 3，执行封禁")
    void freezeThenBanUpgradesLevel() {
        monthlyCount(8L);
        when(tutorMapper.selectList(any())).thenReturn(List.of(tutor(PERIOD, 2)));
        casSucceeds();

        service.evaluate(TUTOR_USER_ID, NOW);

        verify(tutorMapper).casPenaltyLevel(TUTOR_ID, PERIOD, 3);
        verify(userMapper).updateStatusAndFreeze(eq(TUTOR_USER_ID), eq(0), isNull());
    }

    @Test
    @DisplayName("重复调用 evaluate：同一等级不重复处罚、不重复发通知")
    void repeatedEvaluateDoesNotPunishAgain() {
        monthlyCount(4L);
        when(tutorMapper.selectList(any())).thenReturn(List.of(tutor(PERIOD, 1)));

        service.evaluate(TUTOR_USER_ID, NOW);

        verify(tutorMapper, never()).casPenaltyLevel(anyLong(), anyString(), anyInt());
        verify(tutorMapper, never()).updateById(any(TutorEntity.class));
        verify(userMapper, never()).updateStatusAndFreeze(anyLong(), anyInt(), any());
        verify(messageService, never()).send(anyLong(), anyLong(), anyInt(), anyString());
    }

    @Test
    @DisplayName("并发 CAS 失败：另一个线程已发过同级处罚，本次不执行任何副作用")
    void lostCasDoesNotApplyPenalty() {
        monthlyCount(5L);
        when(tutorMapper.selectList(any())).thenReturn(List.of(tutor(PERIOD, 1)));
        when(tutorMapper.casPenaltyLevel(TUTOR_ID, PERIOD, 2)).thenReturn(0);

        service.evaluate(TUTOR_USER_ID, NOW);

        verify(userMapper, never()).updateStatusAndFreeze(anyLong(), anyInt(), any());
        verify(tutorMapper, never()).offlineForPenalty(anyLong());
        verify(messageService, never()).send(anyLong(), anyLong(), anyInt(), anyString());
    }

    @Test
    @DisplayName("换月后等级归零：上月已封禁，本月第 3 次违规仍可重新限制接单")
    void newMonthResetsLevel() {
        monthlyCount(3L);
        when(tutorMapper.selectList(any())).thenReturn(List.of(tutor("2026-11", 3)));
        casSucceeds();

        service.evaluate(TUTOR_USER_ID, NOW);

        verify(tutorMapper).casPenaltyLevel(TUTOR_ID, PERIOD, 1);
        verify(tutorMapper).updateById(any(TutorEntity.class));
        verify(userMapper, never()).updateStatusAndFreeze(anyLong(), anyInt(), any());
    }

    @Test
    @DisplayName("当月第 1 次违规：只发阶梯提醒，不处罚、不写等级")
    void firstViolationOnlyWarns() {
        monthlyCount(1L);
        when(tutorMapper.selectList(any())).thenReturn(List.of(tutor(null, 0)));

        service.evaluate(TUTOR_USER_ID, NOW);

        verify(tutorMapper, never()).casPenaltyLevel(anyLong(), anyString(), anyInt());
        verify(tutorMapper, never()).updateById(any(TutorEntity.class));
        verify(userMapper, never()).updateStatusAndFreeze(anyLong(), anyInt(), any());
        verify(messageService).send(eq(0L), eq(TUTOR_USER_ID), eq(3), contains("已累计 1 次"));
    }

    @Test
    @DisplayName("到期自动解冻：条件恢复成功才发通知，并恢复因处罚下架的家教信息")
    void restoreExpiredRelistsPenaltyOfflineTutor() {
        UserEntity u = new UserEntity();
        u.setId(77L);
        when(userMapper.selectExpiredFrozen(any(LocalDateTime.class))).thenReturn(List.of(u));
        when(userMapper.restoreIfExpired(eq(77L), any(LocalDateTime.class))).thenReturn(1);
        when(tutorMapper.restoreAfterPenalty(77L)).thenReturn(1);

        assertEquals(1, service.restoreExpired(NOW));

        verify(tutorMapper).restoreAfterPenalty(77L);
        verify(userStatusCache).evict(77L);
        verify(cacheEvictor).evictTutorList();
        verify(messageService).send(eq(0L), eq(77L), eq(3), contains("自动解冻"));
    }
}