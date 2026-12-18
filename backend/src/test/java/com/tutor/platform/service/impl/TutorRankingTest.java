package com.tutor.platform.service.impl;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.tutor.platform.common.BizException;
import com.tutor.platform.common.CacheEvictor;
import com.tutor.platform.common.CreditRules;
import com.tutor.platform.entity.TutorEntity;
import com.tutor.platform.mapper.AppointmentMapper;
import com.tutor.platform.mapper.EvaluationMapper;
import com.tutor.platform.mapper.SubjectMapper;
import com.tutor.platform.mapper.TutorMapper;
import com.tutor.platform.mapper.UserMapper;
import com.tutor.platform.service.MessageService;
import com.tutor.platform.vo.TutorRankingVO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

/**
 * 热门家教榜与城市字段基础单测：排序参数校验、limit 归一与封顶、city 长度校验。
 */
class TutorRankingTest {

    private TutorMapper tutorMapper;
    private TutorServiceImpl service;

    @BeforeEach
    void setUp() {
        tutorMapper = mock(TutorMapper.class);
        service = new TutorServiceImpl(
                tutorMapper,
                mock(UserMapper.class),
                mock(SubjectMapper.class),
                mock(EvaluationMapper.class),
                mock(AppointmentMapper.class),
                mock(MessageService.class),
                mock(StringRedisTemplate.class),
                new ObjectMapper(),
                mock(CacheEvictor.class),
                new CreditRules(0.35, 0.25, 0.20, 0.20));
    }

    @Test
    @DisplayName("排行榜：非法 sort 参数返回 400")
    void rankingRejectsInvalidSort() {
        BizException e = assertThrows(BizException.class, () -> service.ranking(10, "price"));
        assertEquals(400, e.getCode());
        verify(tutorMapper, never()).selectRanking(anyInt(), anyString());
    }

    @Test
    @DisplayName("排行榜：limit 为空/<=0 归一为 10，超过 50 封顶 50；sort 默认 score")
    void rankingNormalizesLimitAndSort() {
        when(tutorMapper.selectRanking(anyInt(), anyString())).thenReturn(Collections.emptyList());

        service.ranking(null, null);
        verify(tutorMapper).selectRanking(10, "score");
        service.ranking(0, "SCORE");
        verify(tutorMapper, times(2)).selectRanking(10, "score");
        service.ranking(100, "orders");
        verify(tutorMapper).selectRanking(50, "orders");
    }

    @Test
    @DisplayName("排行榜：正常返回结果；mapper 返回 null 时兜底空列表")
    void rankingReturnsList() {
        TutorRankingVO vo = new TutorRankingVO();
        vo.setTutorId(1L);
        when(tutorMapper.selectRanking(5, "favorites")).thenReturn(List.of(vo));
        assertEquals(1, service.ranking(5, "favorites").size());

        when(tutorMapper.selectRanking(5, "score")).thenReturn(null);
        assertTrue(service.ranking(5, "score").isEmpty());
    }

    @Test
    @DisplayName("城市超过 50 字返回 400")
    void publishRejectsTooLongCity() {
        TutorEntity t = new TutorEntity();
        t.setSubjectId(1L);
        t.setPrice(new java.math.BigDecimal("100.00"));
        t.setGrade("高中");
        t.setIntroduce("简介");
        t.setCity("城".repeat(51));
        BizException e = assertThrows(BizException.class, () -> service.publish(9L, t));
        assertEquals(400, e.getCode());
        assertTrue(e.getMessage().contains("城市"));
        verify(tutorMapper, never()).insert(any(TutorEntity.class));
    }
}