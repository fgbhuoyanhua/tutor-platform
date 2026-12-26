package com.tutor.platform.service.impl;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.tutor.platform.common.BizException;
import com.tutor.platform.common.CacheEvictor;
import com.tutor.platform.common.CreditRules;
import com.tutor.platform.entity.SubjectEntity;
import com.tutor.platform.entity.TutorEntity;
import com.tutor.platform.entity.UserEntity;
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
import org.springframework.data.redis.core.ValueOperations;

import java.math.BigDecimal;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class TutorServiceGapTest {

    @BeforeAll
    static void initTableInfo() {
        MapperBuilderAssistant assistant = new MapperBuilderAssistant(new MybatisConfiguration(), "");
        TableInfoHelper.initTableInfo(assistant, TutorEntity.class);
        TableInfoHelper.initTableInfo(assistant, UserEntity.class);
        TableInfoHelper.initTableInfo(assistant, SubjectEntity.class);
    }

    private TutorMapper tutorMapper;
    private UserMapper userMapper;
    private SubjectMapper subjectMapper;
    private EvaluationMapper evaluationMapper;
    private AppointmentMapper appointmentMapper;
    private StringRedisTemplate redisTemplate;
    private ValueOperations<String, String> valueOps;
    private CacheEvictor cacheEvictor;
    private TutorServiceImpl service;

    @SuppressWarnings("unchecked")
    @BeforeEach
    void setUp() {
        tutorMapper = mock(TutorMapper.class);
        userMapper = mock(UserMapper.class);
        subjectMapper = mock(SubjectMapper.class);
        evaluationMapper = mock(EvaluationMapper.class);
        appointmentMapper = mock(AppointmentMapper.class);
        redisTemplate = mock(StringRedisTemplate.class);
        valueOps = mock(ValueOperations.class);
        cacheEvictor = mock(CacheEvictor.class);
        when(redisTemplate.opsForValue()).thenReturn(valueOps);
        service = new TutorServiceImpl(tutorMapper, userMapper, subjectMapper, evaluationMapper,
                appointmentMapper, mock(MessageService.class), redisTemplate, new ObjectMapper(),
                cacheEvictor, new CreditRules(0.35, 0.25, 0.20, 0.20));
    }

    private TutorEntity tutor(Long id, Long userId, Integer status, String rating) {
        TutorEntity t = new TutorEntity();
        t.setId(id);
        t.setUserId(userId);
        t.setSubjectId(8L);
        t.setStatus(status);
        t.setPrice(new BigDecimal("120.00"));
        t.setRating(rating == null ? null : new BigDecimal(rating));
        return t;
    }

    @Test
    @DisplayName("publish：学段与简介为 null 时允许保存，不触发长度校验")
    void publishAllowsNullGradeAndIntroduce() {
        when(tutorMapper.selectList(any())).thenReturn(Collections.emptyList());
        when(tutorMapper.insert(any(TutorEntity.class))).thenAnswer(inv -> {
            TutorEntity saved = inv.getArgument(0);
            saved.setId(61L);
            return 1;
        });
        TutorEntity req = tutor(0L, null, 0, null);
        req.setGrade(null);
        req.setIntroduce(null);
        req.setCity(null);

        Long id = service.publish(7L, req);

        assertEquals(61L, id);
        ArgumentCaptor<TutorEntity> captor = ArgumentCaptor.forClass(TutorEntity.class);
        verify(tutorMapper).insert(captor.capture());
        assertNull(captor.getValue().getGrade());
        assertNull(captor.getValue().getIntroduce());
        assertEquals(7L, captor.getValue().getUserId());
    }

    @Test
    @DisplayName("pageList：同时按科目、最低价、最高价、城市筛选时各条件分支全部生效")
    void pageListAllFiltersPresent() {
        when(valueOps.get(anyString())).thenReturn(null);
        Page<TutorEntity> empty = new Page<>(1, 10, 0);
        empty.setRecords(List.of());
        when(tutorMapper.selectPage(any(), any())).thenReturn(empty);

        IPage<TutorVO> result = service.pageList(1, 10, 8L,
                new BigDecimal("50"), new BigDecimal("200"), null, "苏州");

        assertTrue(result.getRecords().isEmpty());
        verify(tutorMapper).selectPage(any(), any());
    }

    @Test
    @DisplayName("offline/online：状态为空与档案不存在分别被拒绝且不写库")
    void offlineOnlineNullStatusAndMissingTutor() {
        TutorEntity statusNull = tutor(1L, 2L, null, "4.50");
        when(tutorMapper.selectById(1L)).thenReturn(statusNull);

        BizException offline = assertThrows(BizException.class, () -> service.offline(2L, 1L));
        assertEquals(400, offline.getCode());
        assertEquals("当前状态不可下架", offline.getMessage());

        BizException online = assertThrows(BizException.class, () -> service.online(2L, 1L));
        assertEquals(400, online.getCode());
        assertEquals("当前状态不可上架", online.getMessage());

        when(tutorMapper.selectById(99L)).thenReturn(null);
        BizException missing = assertThrows(BizException.class, () -> service.offline(2L, 99L));
        assertEquals(403, missing.getCode());
        assertEquals("无权操作该家教信息", missing.getMessage());
        verify(tutorMapper, never()).updateById(any(TutorEntity.class));
    }

    @Test
    @DisplayName("recommend/recommendRanked：带科目与价格条件；评分缺失仍能计算推荐分与理由")
    void recommendFiltersAndRankedNullRating() {
        when(tutorMapper.selectList(any())).thenReturn(Collections.emptyList());
        assertTrue(service.recommend(8L, new BigDecimal("150"), 3).isEmpty());
        ArgumentCaptor<LambdaQueryWrapper<TutorEntity>> qwCaptor = ArgumentCaptor.forClass(LambdaQueryWrapper.class);
        verify(tutorMapper).selectList(qwCaptor.capture());
        String sql = qwCaptor.getValue().getSqlSegment();
        assertTrue(sql.contains("subject_id"), "应带科目筛选");
        assertTrue(sql.contains("price"), "应带价格上限筛选");

        TutorEntity noRating = tutor(2L, 20L, 1, null);
        noRating.setCreditScore(null);
        TutorEntity rated = tutor(3L, 30L, 1, "4.80");
        when(tutorMapper.selectList(any())).thenReturn(List.of(noRating, rated));

        List<TutorVO> ranked = service.recommendRanked(8L, 3);

        assertEquals(2, ranked.size());
        TutorVO nullRatingVo = ranked.stream().filter(v -> v.getId().equals(2L)).findFirst().orElseThrow();
        assertNull(nullRatingVo.getRating());
        assertNotNull(nullRatingVo.getRecommendScore());
        assertNotNull(nullRatingVo.getRecommendReason());
        assertEquals(100, nullRatingVo.getCreditScore());
        verify(tutorMapper, org.mockito.Mockito.times(2)).selectList(any());
    }
}