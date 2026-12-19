package com.tutor.platform.service.impl;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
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
import com.tutor.platform.vo.TutorVO;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/**
 * 推荐接口 limit 参数校验单测：小于 1 返回 400，超过 50 钳到 50，正常值原样生效。
 */
class TutorServiceRecommendTest {

    private TutorMapper tutorMapper;
    private TutorServiceImpl service;

    @BeforeAll
    static void initTableInfo() {
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), ""), TutorEntity.class);
    }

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

    private TutorEntity tutor(long id) {
        TutorEntity t = new TutorEntity();
        t.setId(id);
        t.setUserId(id);
        t.setSubjectId(1L);
        t.setStatus(1);
        t.setRating(new BigDecimal("5.00"));
        t.setCreditScore(100);
        return t;
    }

    @Test
    @DisplayName("recommend：limit=-1 返回 400 且不查库")
    void recommendRejectsNegativeLimit() {
        BizException e = assertThrows(BizException.class, () -> service.recommend(null, null, -1));
        assertEquals(400, e.getCode());
        assertEquals("limit 必须大于等于 1", e.getMessage());
        verify(tutorMapper, never()).selectList(any());
    }

    @Test
    @DisplayName("recommend：limit=0 返回 400 且不查库")
    void recommendRejectsZeroLimit() {
        BizException e = assertThrows(BizException.class, () -> service.recommend(null, null, 0));
        assertEquals(400, e.getCode());
        assertEquals("limit 必须大于等于 1", e.getMessage());
        verify(tutorMapper, never()).selectList(any());
    }

    @Test
    @DisplayName("recommend-ranked：limit=-1 返回 400 且不查库")
    void recommendRankedRejectsNegativeLimit() {
        BizException e = assertThrows(BizException.class, () -> service.recommendRanked(null, -1));
        assertEquals(400, e.getCode());
        assertEquals("limit 必须大于等于 1", e.getMessage());
        verify(tutorMapper, never()).selectList(any());
    }

    @Test
    @DisplayName("recommend-ranked：limit=0 返回 400 且不查库")
    void recommendRankedRejectsZeroLimit() {
        BizException e = assertThrows(BizException.class, () -> service.recommendRanked(null, 0));
        assertEquals(400, e.getCode());
        assertEquals("limit 必须大于等于 1", e.getMessage());
        verify(tutorMapper, never()).selectList(any());
    }

    @Test
    @DisplayName("recommend：limit=3 正常返回，SQL 带 LIMIT 3")
    @SuppressWarnings("unchecked")
    void recommendNormalLimit3() {
        when(tutorMapper.selectList(any())).thenReturn(List.of(tutor(1L)));

        List<TutorVO> result = service.recommend(null, null, 3);

        assertEquals(1, result.size());
        ArgumentCaptor<LambdaQueryWrapper<TutorEntity>> captor = ArgumentCaptor.forClass(LambdaQueryWrapper.class);
        verify(tutorMapper).selectList(captor.capture());
        String sql = captor.getValue().getSqlSegment();
        assertTrue(sql.contains("LIMIT 3"), "实际 SQL 片段：" + sql);
    }

    @Test
    @DisplayName("recommend：limit=1000 被钳到 50，SQL 带 LIMIT 50")
    @SuppressWarnings("unchecked")
    void recommendClampsLimitAbove50() {
        when(tutorMapper.selectList(any())).thenReturn(java.util.Collections.emptyList());

        service.recommend(null, null, 1000);

        ArgumentCaptor<LambdaQueryWrapper<TutorEntity>> captor = ArgumentCaptor.forClass(LambdaQueryWrapper.class);
        verify(tutorMapper).selectList(captor.capture());
        String sql = captor.getValue().getSqlSegment();
        assertTrue(sql.contains("LIMIT 50"), "实际 SQL 片段：" + sql);
    }

    @Test
    @DisplayName("recommend-ranked：limit=3 正常返回前 3 条")
    void recommendRankedNormalLimit3() {
        List<TutorEntity> list = new ArrayList<>();
        for (long i = 1; i <= 5; i++) {
            list.add(tutor(i));
        }
        when(tutorMapper.selectList(any())).thenReturn(list);

        List<TutorVO> result = service.recommendRanked(null, 3);

        assertEquals(3, result.size());
    }

    @Test
    @DisplayName("recommend-ranked：limit=1000 被钳到 50，最多返回 50 条")
    void recommendRankedClampsLimitAbove50() {
        List<TutorEntity> list = new ArrayList<>();
        for (long i = 1; i <= 60; i++) {
            list.add(tutor(i));
        }
        when(tutorMapper.selectList(any())).thenReturn(list);

        List<TutorVO> result = service.recommendRanked(null, 1000);

        assertEquals(50, result.size());
    }
}