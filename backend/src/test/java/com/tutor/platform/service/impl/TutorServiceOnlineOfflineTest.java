package com.tutor.platform.service.impl;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.tutor.platform.common.BizException;
import com.tutor.platform.common.CacheEvictor;
import com.tutor.platform.entity.TutorEntity;
import com.tutor.platform.entity.UserEntity;
import com.tutor.platform.mapper.AppointmentMapper;
import com.tutor.platform.mapper.EvaluationMapper;
import com.tutor.platform.mapper.SubjectMapper;
import com.tutor.platform.mapper.TutorMapper;
import com.tutor.platform.mapper.UserMapper;
import com.tutor.platform.service.MessageService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.math.BigDecimal;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 老师主动下架/重新上架单元测试：归属、状态流转、进行中订单拦截、缓存失效。
 */
class TutorServiceOnlineOfflineTest {

    private static final Long TUTOR_USER_ID = 2L;
    private static final Long TUTOR_ID = 1L;

    private TutorMapper tutorMapper;
    private AppointmentMapper appointmentMapper;
    private EvaluationMapper evaluationMapper;
    private UserMapper userMapper;
    private SubjectMapper subjectMapper;
    private CacheEvictor cacheEvictor;
    private TutorServiceImpl service;
    private TutorEntity tutor;

    @BeforeEach
    void setUp() {
        tutorMapper = mock(TutorMapper.class);
        appointmentMapper = mock(AppointmentMapper.class);
        evaluationMapper = mock(EvaluationMapper.class);
        userMapper = mock(UserMapper.class);
        subjectMapper = mock(SubjectMapper.class);
        cacheEvictor = mock(CacheEvictor.class);
        service = new TutorServiceImpl(
                tutorMapper,
                userMapper,
                subjectMapper,
                evaluationMapper,
                appointmentMapper,
                mock(MessageService.class),
                mock(StringRedisTemplate.class),
                new ObjectMapper(),
                cacheEvictor,
                new com.tutor.platform.common.CreditRules(0.35, 0.25, 0.20, 0.20));
        tutor = new TutorEntity();
        tutor.setId(TUTOR_ID);
        tutor.setUserId(TUTOR_USER_ID);
        tutor.setSubjectId(2L);
        tutor.setPrice(new BigDecimal("120.00"));
        tutor.setGrade("初中/高中");
        tutor.setIntroduce("数学辅导");
        tutor.setStatus(1);
    }

    private TutorEntity validUpdate() {
        TutorEntity t = new TutorEntity();
        t.setId(TUTOR_ID);
        t.setSubjectId(2L);
        t.setPrice(new BigDecimal("130.00"));
        t.setGrade("初中/高中");
        t.setIntroduce("更新后的简介");
        return t;
    }

    @Test
    @DisplayName("有进行中订单：下架被拒，提示带订单数")
    void offlineRejectedWhenOngoingOrdersExist() {
        when(tutorMapper.selectById(TUTOR_ID)).thenReturn(tutor);
        when(appointmentMapper.countOngoingByTutor(TUTOR_USER_ID)).thenReturn(2L);

        BizException e = assertThrows(BizException.class,
                () -> service.offline(TUTOR_USER_ID, TUTOR_ID));

        assertEquals(400, e.getCode());
        assertEquals("你还有 2 个进行中的订单，请处理完再下架", e.getMessage());
        verify(tutorMapper, never()).updateById(any(TutorEntity.class));
        verify(cacheEvictor, never()).evictTutorList();
    }

    @Test
    @DisplayName("无进行中订单：下架成功 status=2 并清列表缓存")
    void offlineSuccess() {
        when(tutorMapper.selectById(TUTOR_ID)).thenReturn(tutor);
        when(appointmentMapper.countOngoingByTutor(TUTOR_USER_ID)).thenReturn(0L);

        service.offline(TUTOR_USER_ID, TUTOR_ID);

        ArgumentCaptor<TutorEntity> captor = ArgumentCaptor.forClass(TutorEntity.class);
        verify(tutorMapper).updateById(captor.capture());
        assertEquals(2, captor.getValue().getStatus());
        verify(cacheEvictor).evictTutorList();
    }

    @Test
    @DisplayName("下架后 mine 仍返回该老师信息，status=2")
    void mineStillVisibleAfterOffline() {
        tutor.setStatus(2);
        when(tutorMapper.selectOne(any())).thenReturn(tutor);
        when(evaluationMapper.countGroupByTutorIds(any())).thenReturn(Collections.emptyList());
        when(appointmentMapper.countFinishedGroupByTutorIds(any())).thenReturn(Collections.emptyList());
        UserEntity u = new UserEntity();
        u.setId(TUTOR_USER_ID);
        u.setRealName("王老师");
        when(userMapper.selectBatchIds(any())).thenReturn(List.of(u));

        var vo = service.mine(TUTOR_USER_ID);

        assertEquals(2, vo.getStatus());
        assertEquals("王老师", vo.getTutorName());
    }

    @Test
    @DisplayName("已下架：重新上架成功 status=1 并清列表缓存")
    void onlineSuccess() {
        tutor.setStatus(2);
        when(tutorMapper.selectById(TUTOR_ID)).thenReturn(tutor);

        service.online(TUTOR_USER_ID, TUTOR_ID);

        ArgumentCaptor<TutorEntity> captor = ArgumentCaptor.forClass(TutorEntity.class);
        verify(tutorMapper).updateById(captor.capture());
        assertEquals(1, captor.getValue().getStatus());
        verify(cacheEvictor).evictTutorList();
    }

    @Test
    @DisplayName("下架后改资料 status=0：重新上架被拒")
    void onlineRejectedAfterProfileChanged() {
        tutor.setStatus(0);
        when(tutorMapper.selectById(TUTOR_ID)).thenReturn(tutor);

        BizException e = assertThrows(BizException.class,
                () -> service.online(TUTOR_USER_ID, TUTOR_ID));

        assertEquals(400, e.getCode());
        assertEquals("资料已变更，请等待管理员重新审核", e.getMessage());
        verify(tutorMapper, never()).updateById(any(TutorEntity.class));
        verify(cacheEvictor, never()).evictTutorList();
    }

    @Test
    @DisplayName("下架 → 改资料(status=0) → 再上架被拒：完整状态链")
    void offlineThenUpdateThenOnlineRejected() {
        AtomicReference<TutorEntity> stored = new AtomicReference<>(tutor);
        when(tutorMapper.selectById(TUTOR_ID)).thenAnswer(inv -> stored.get());
        doAnswer(inv -> {
            stored.set(inv.getArgument(0));
            return 1;
        }).when(tutorMapper).updateById(any(TutorEntity.class));
        when(appointmentMapper.countOngoingByTutor(TUTOR_USER_ID)).thenReturn(0L);

        service.offline(TUTOR_USER_ID, TUTOR_ID);
        assertEquals(2, stored.get().getStatus());
        service.update(TUTOR_USER_ID, validUpdate());
        assertEquals(0, stored.get().getStatus());

        BizException e = assertThrows(BizException.class,
                () -> service.online(TUTOR_USER_ID, TUTOR_ID));
        assertEquals("资料已变更，请等待管理员重新审核", e.getMessage());
    }

    @Test
    @DisplayName("越权：老师 A 下架老师 B 的信息 → 403")
    void offlineOthersTutorRejected() {
        tutor.setUserId(100L);
        when(tutorMapper.selectById(TUTOR_ID)).thenReturn(tutor);

        BizException e = assertThrows(BizException.class,
                () -> service.offline(TUTOR_USER_ID, TUTOR_ID));

        assertEquals(403, e.getCode());
        assertEquals("无权操作该家教信息", e.getMessage());
        verify(appointmentMapper, never()).countOngoingByTutor(any());
        verify(tutorMapper, never()).updateById(any(TutorEntity.class));
    }

    @Test
    @DisplayName("其它状态：下架/上架均返回当前状态不可操作")
    void otherStatusesRejected() {
        tutor.setStatus(3);
        when(tutorMapper.selectById(TUTOR_ID)).thenReturn(tutor);

        BizException offline = assertThrows(BizException.class,
                () -> service.offline(TUTOR_USER_ID, TUTOR_ID));
        assertEquals("当前状态不可下架", offline.getMessage());

        BizException online = assertThrows(BizException.class,
                () -> service.online(TUTOR_USER_ID, TUTOR_ID));
        assertEquals("当前状态不可上架", online.getMessage());
    }
}
