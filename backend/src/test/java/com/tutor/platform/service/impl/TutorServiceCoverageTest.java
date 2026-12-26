package com.tutor.platform.service.impl;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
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
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class TutorServiceCoverageTest {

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
    private MessageService messageService;
    private StringRedisTemplate redisTemplate;
    private ValueOperations<String, String> valueOps;
    private CacheEvictor cacheEvictor;
    private ObjectMapper objectMapper;
    private CreditRules creditRules;
    private TutorServiceImpl service;

    @SuppressWarnings("unchecked")
    @BeforeEach
    void setUp() {
        tutorMapper = mock(TutorMapper.class);
        userMapper = mock(UserMapper.class);
        subjectMapper = mock(SubjectMapper.class);
        evaluationMapper = mock(EvaluationMapper.class);
        appointmentMapper = mock(AppointmentMapper.class);
        messageService = mock(MessageService.class);
        redisTemplate = mock(StringRedisTemplate.class);
        valueOps = mock(ValueOperations.class);
        cacheEvictor = mock(CacheEvictor.class);
        objectMapper = new ObjectMapper();
        creditRules = new CreditRules(0.35, 0.25, 0.20, 0.20);
        when(redisTemplate.opsForValue()).thenReturn(valueOps);
        service = new TutorServiceImpl(tutorMapper, userMapper, subjectMapper, evaluationMapper,
                appointmentMapper, messageService, redisTemplate, objectMapper, cacheEvictor, creditRules);
    }

    private TutorEntity tutor(long id, Long userId, Long subjectId, Integer status) {
        TutorEntity t = new TutorEntity();
        t.setId(id);
        t.setUserId(userId);
        t.setSubjectId(subjectId);
        t.setStatus(status);
        t.setPrice(new BigDecimal("120.00"));
        t.setGrade("高中");
        t.setIntroduce("数学辅导");
        t.setRating(new BigDecimal("4.80"));
        return t;
    }

    private UserEntity user(long id, String name, String avatar) {
        UserEntity u = new UserEntity();
        u.setId(id);
        u.setRealName(name);
        u.setAvatar(avatar);
        return u;
    }

    private SubjectEntity subject(long id, String name) {
        SubjectEntity s = new SubjectEntity();
        s.setId(id);
        s.setName(name);
        return s;
    }

    private Map<String, Object> countRow(long tutorId, long cnt) {
        return Map.of("tutorId", tutorId, "cnt", cnt);
    }

    @Test
    @DisplayName("pageList：缓存命中直接返回分页元数据与记录，不查数据库")
    void pageListCacheHit() throws Exception {
        TutorVO cachedVo = TutorVO.builder().id(5L).tutorName("缓存老师").subjectName("数学").build();
        TutorServiceImpl.CachedTutorPage payload = new TutorServiceImpl.CachedTutorPage(
                2L, 5L, 12L, List.of(cachedVo));
        when(valueOps.get(anyString())).thenReturn(objectMapper.writeValueAsString(payload));

        IPage<TutorVO> result = service.pageList(2, 5, 1L, new BigDecimal("50"), new BigDecimal("100"), "数学", " 苏州 ");

        assertEquals(2L, result.getCurrent());
        assertEquals(5L, result.getSize());
        assertEquals(12L, result.getTotal());
        assertEquals(1, result.getRecords().size());
        assertEquals("缓存老师", result.getRecords().get(0).getTutorName());
        verifyNoInteractions(tutorMapper);
    }

    @Test
    @DisplayName("pageList：缓存为空串、读取异常时降级查库；写缓存异常被吞掉")
    void pageListCacheMissAndDegrade() {
        when(valueOps.get(anyString())).thenReturn("");
        TutorEntity t = tutor(1L, 2L, 7L, 1);
        when(tutorMapper.selectPage(any(), any())).thenAnswer(inv -> {
            Page<TutorEntity> page = new Page<>(1, 10, 1);
            page.setRecords(List.of(t));
            return page;
        });
        when(evaluationMapper.countGroupByTutorIds(any())).thenReturn(List.of(countRow(2L, 3L)));
        when(appointmentMapper.countFinishedGroupByTutorIds(any())).thenReturn(List.of(countRow(2L, 2L)));
        when(userMapper.selectBatchIds(any())).thenReturn(List.of(user(2L, "王老师", "a.png")));
        when(subjectMapper.selectBatchIds(any())).thenReturn(List.of(subject(7L, "数学")));
        doThrow(new RuntimeException("redis write fail")).when(valueOps)
                .set(anyString(), anyString(), anyLong(), eq(TimeUnit.SECONDS));

        IPage<TutorVO> result = service.pageList(1, 10, 7L, null, null, null, null);

        assertEquals(1, result.getRecords().size());
        TutorVO vo = result.getRecords().get(0);
        assertEquals("王老师", vo.getTutorName());
        assertEquals("数学", vo.getSubjectName());
        assertEquals(3L, vo.getEvaluateCount());
        assertEquals(2L, vo.getFinishedOrderCount());
        assertEquals(100, vo.getCreditScore(), "信用分为空默认100");
        verify(valueOps).set(anyString(), anyString(), anyLong(), eq(TimeUnit.SECONDS));

        // 读取缓存抛异常 -> 同样降级查库
        when(valueOps.get(anyString())).thenThrow(new RuntimeException("redis read fail"));
        IPage<TutorVO> degraded = service.pageList(1, 10, 7L, null, null, null, null);
        assertEquals(1, degraded.getRecords().size());
    }

    @Test
    @DisplayName("pageList：关键词匹配用户与科目分支、空结果不查聚合，VO 缺失关联与空字段回退")
    void pageListKeywordBranchesAndEmptyResult() {
        when(valueOps.get(anyString())).thenReturn(null);
        Page<TutorEntity> empty = new Page<>(1, 10, 0);
        empty.setRecords(List.of());
        when(tutorMapper.selectPage(any(), any())).thenReturn(empty);

        IPage<TutorVO> emptyResult = service.pageList(0, 0, null, null, null, "   ", " ");
        assertTrue(emptyResult.getRecords().isEmpty());
        verifyNoInteractions(evaluationMapper, appointmentMapper);
        verify(userMapper, never()).selectBatchIds(any());
        verify(subjectMapper, never()).selectBatchIds(any());

        // 关键词命中用户和科目
        when(userMapper.selectList(any())).thenReturn(List.of(user(22L, "王小明", null)));
        when(subjectMapper.selectList(any())).thenReturn(List.of(subject(33L, "数学")));
        TutorEntity match = tutor(2L, 22L, 33L, 1);
        match.setCreditScore(null);
        match.setCertStatus(null);
        match.setViolationCount(null);
        match.setCity(null);
        match.setRestrictUntil(LocalDateTime.now().plusDays(1));
        TutorEntity other = tutor(3L, 99L, 99L, 1);
        other.setCreditScore(85);
        other.setCertStatus(2);
        other.setViolationCount(3);
        other.setCity("苏州");
        other.setRestrictUntil(LocalDateTime.now().minusDays(1));
        Page<TutorEntity> page = new Page<>(1, 10, 2);
        page.setRecords(List.of(match, other));
        when(tutorMapper.selectPage(any(), any())).thenReturn(page);
        when(evaluationMapper.countGroupByTutorIds(any())).thenReturn(Collections.emptyList());
        when(appointmentMapper.countFinishedGroupByTutorIds(any())).thenReturn(null);
        when(userMapper.selectBatchIds(any())).thenReturn(List.of(user(22L, "王小明", "a.png")));
        when(subjectMapper.selectBatchIds(any())).thenReturn(List.of(subject(33L, "数学")));

        IPage<TutorVO> result = service.pageList(1, 10, null, null, null, " 数学 ", " 苏州 ");
        assertEquals(2, result.getRecords().size());
        TutorVO first = result.getRecords().get(0);
        assertEquals("王小明", first.getTutorName());
        assertEquals("数学", first.getSubjectName());
        assertEquals(0L, first.getEvaluateCount());
        assertEquals(0L, first.getFinishedOrderCount());
        assertEquals(100, first.getCreditScore());
        assertEquals(0, first.getCertStatus());
        assertEquals(0, first.getViolationCount());
        assertEquals("", first.getCity());
        assertTrue(first.getRestricted());
        assertNotNull(first.getCreditLevel());
        assertNotNull(first.getCreditLevelLabel());

        TutorVO second = result.getRecords().get(1);
        assertNull(second.getTutorName());
        assertNull(second.getSubjectName());
        assertEquals(85, second.getCreditScore());
        assertEquals(2, second.getCertStatus());
        assertEquals(3, second.getViolationCount());
        assertEquals("苏州", second.getCity());
        assertFalse(second.getRestricted());
    }

    @Test
    @DisplayName("pageList：关键词未命中任何用户与科目时仍能查询")
    void pageListKeywordNoMatches() {
        when(valueOps.get(anyString())).thenReturn(null);
        when(userMapper.selectList(any())).thenReturn(List.of());
        when(subjectMapper.selectList(any())).thenReturn(List.of());
        Page<TutorEntity> empty = new Page<>(1, 10, 0);
        empty.setRecords(List.of());
        when(tutorMapper.selectPage(any(), any())).thenReturn(empty);

        service.pageList(1, 10, null, null, null, "不存在的词", null);

        verify(tutorMapper).selectPage(any(), any());
        verify(userMapper).selectList(any());
        verify(subjectMapper).selectList(any());
    }

    @Test
    @DisplayName("detail：不存在/未上架抛出业务异常；已上架返回完整 VO 与统计")
    void detailBranches() {
        when(tutorMapper.selectById(9L)).thenReturn(null);
        assertEquals("家教信息不存在或未上架",
                assertThrows(BizException.class, () -> service.detail(9L)).getMessage());
        TutorEntity draft = tutor(10L, 2L, 7L, 0);
        when(tutorMapper.selectById(10L)).thenReturn(draft);
        assertEquals("家教信息不存在或未上架",
                assertThrows(BizException.class, () -> service.detail(10L)).getMessage());

        TutorEntity active = tutor(11L, 2L, 7L, 1);
        active.setSchool("苏州大学");
        active.setMajor("软件工程");
        active.setGradeLevel("大二");
        active.setCertStatus(2);
        active.setCreditScore(96);
        when(tutorMapper.selectById(11L)).thenReturn(active);
        when(evaluationMapper.countGroupByTutorIds(List.of(2L))).thenReturn(List.of(countRow(2L, 4L)));
        when(appointmentMapper.countFinishedGroupByTutorIds(List.of(2L))).thenReturn(List.of(countRow(2L, 6L)));
        when(userMapper.selectBatchIds(any())).thenReturn(List.of(user(2L, "王老师", "a.png")));
        when(subjectMapper.selectBatchIds(any())).thenReturn(List.of(subject(7L, "数学")));

        TutorVO vo = service.detail(11L);
        assertEquals(11L, vo.getId());
        assertEquals("王老师", vo.getTutorName());
        assertEquals("数学", vo.getSubjectName());
        assertEquals(4L, vo.getEvaluateCount());
        assertEquals(6L, vo.getFinishedOrderCount());
        assertEquals("苏州大学", vo.getSchool());
        assertEquals(96, vo.getCreditScore());
        assertFalse(vo.getRestricted());
    }

    @Test
    @DisplayName("detail：status 为 null 或已下架时抛业务异常而非拆箱 NPE")
    void detailStatusNullOrOfflineThrowsBizException() {
        TutorEntity statusNull = tutor(12L, 2L, 7L, null);
        when(tutorMapper.selectById(12L)).thenReturn(statusNull);
        BizException nullStatus = assertThrows(BizException.class, () -> service.detail(12L));
        assertEquals("家教信息不存在或未上架", nullStatus.getMessage());
        assertEquals(400, nullStatus.getCode());

        TutorEntity offline = tutor(13L, 2L, 7L, 2);
        when(tutorMapper.selectById(13L)).thenReturn(offline);
        BizException offlineEx = assertThrows(BizException.class, () -> service.detail(13L));
        assertEquals("家教信息不存在或未上架", offlineEx.getMessage());
        assertEquals(400, offlineEx.getCode());
    }

    @Test
    @DisplayName("mine：无档案返回 null；有档案带在线订单数与统计数据")
    void mineBranches() {
        when(tutorMapper.selectOne(any())).thenReturn(null);
        assertNull(service.mine(2L));

        TutorEntity t = tutor(1L, 2L, 7L, 2);
        when(tutorMapper.selectOne(any())).thenReturn(t);
        when(evaluationMapper.countGroupByTutorIds(any())).thenReturn(List.of(countRow(2L, 1L)));
        when(appointmentMapper.countFinishedGroupByTutorIds(any())).thenReturn(null);
        when(userMapper.selectBatchIds(any())).thenReturn(List.of(user(2L, "王老师", null)));
        when(subjectMapper.selectBatchIds(any())).thenReturn(List.of());
        when(appointmentMapper.countOngoingByTutor(2L)).thenReturn(5L);

        TutorVO vo = service.mine(2L);
        assertEquals(1L, vo.getEvaluateCount());
        assertEquals(0L, vo.getFinishedOrderCount());
        assertEquals(5L, vo.getOngoingCount());
        assertEquals("王老师", vo.getTutorName());
        assertNull(vo.getSubjectName());
    }

    @Test
    @DisplayName("listByIds：null/空列表直接空；正常批量映射，含 userId/subjectId 为空与计数缺失")
    void listByIdsBranches() {
        assertTrue(service.listByIds(null).isEmpty());
        assertTrue(service.listByIds(List.of()).isEmpty());
        verifyNoInteractions(tutorMapper);

        TutorEntity withIds = tutor(1L, 2L, 7L, 1);
        TutorEntity missingIds = tutor(2L, null, null, 1);
        when(tutorMapper.selectBatchIds(List.of(1L, 2L))).thenReturn(List.of(withIds, missingIds));
        when(evaluationMapper.countGroupByTutorIds(any())).thenReturn(List.of(countRow(2L, 2L)));
        when(appointmentMapper.countFinishedGroupByTutorIds(any())).thenReturn(List.of());
        when(userMapper.selectBatchIds(any())).thenReturn(List.of(user(2L, "王老师", "a.png")));
        when(subjectMapper.selectBatchIds(any())).thenReturn(List.of(subject(7L, "数学")));

        List<TutorVO> list = service.listByIds(List.of(1L, 2L));
        assertEquals(2, list.size());
        assertEquals("王老师", list.get(0).getTutorName());
        assertEquals(2L, list.get(0).getEvaluateCount());
        assertNull(list.get(1).getTutorName());
        assertNull(list.get(1).getSubjectName());
        assertEquals(0L, list.get(1).getFinishedOrderCount());

        when(tutorMapper.selectBatchIds(List.of(3L))).thenReturn(List.of());
        assertTrue(service.listByIds(List.of(3L)).isEmpty());
        verify(evaluationMapper, times(1)).countGroupByTutorIds(any());
    }

    @Test
    @DisplayName("publish：已有信息走更新分支（字段覆盖、城市 trim、重新待审、清缓存）")
    void publishExistingTutorUpdates() {
        TutorEntity old = tutor(5L, 7L, 1L, 1);
        old.setSchool("旧学校");
        old.setCreditScore(88);
        when(tutorMapper.selectList(any())).thenReturn(List.of(old));
        TutorEntity req = tutor(0L, 999L, 8L, 1);
        req.setPrice(new BigDecimal("180.00"));
        req.setGrade("初中");
        req.setIntroduce("新简介");
        req.setCity(" 苏州 ");

        Long id = service.publish(7L, req);

        assertEquals(5L, id);
        assertEquals(8L, old.getSubjectId());
        assertEquals("初中", old.getGrade());
        assertEquals(new BigDecimal("180.00"), old.getPrice());
        assertEquals("新简介", old.getIntroduce());
        assertEquals("苏州", old.getCity());
        assertEquals(0, old.getStatus());
        assertEquals(88, old.getCreditScore(), "更新不能清掉信用分");
        verify(tutorMapper).updateById(old);
        verify(tutorMapper, never()).insert(any(TutorEntity.class));
        verify(cacheEvictor).evictTutorList();
    }

    @Test
    @DisplayName("publish：city 为 null 按空串保存；学段超 50 字 400")
    void publishCityNullAndGradeTooLong() {
        when(tutorMapper.selectList(any())).thenReturn(List.of());
        when(tutorMapper.insert(any(TutorEntity.class))).thenAnswer(inv -> {
            TutorEntity t = inv.getArgument(0);
            t.setId(66L);
            return 1;
        });
        TutorEntity req = tutor(0L, null, 8L, 0);
        req.setCity(null);
        assertEquals(66L, service.publish(7L, req));
        ArgumentCaptor<TutorEntity> captor = ArgumentCaptor.forClass(TutorEntity.class);
        verify(tutorMapper).insert(captor.capture());
        assertEquals("", captor.getValue().getCity());
        assertEquals(7L, captor.getValue().getUserId());

        TutorEntity longGrade = tutor(0L, null, 8L, 0);
        longGrade.setGrade("字".repeat(51));
        assertEquals("辅导学段不能超过50字",
                assertThrows(BizException.class, () -> service.publish(7L, longGrade)).getMessage());
    }

    @Test
    @DisplayName("update：不存在/越权 403；city 为 null 保留旧值，非 null 则 trim")
    void updateBranches() {
        when(tutorMapper.selectById(9L)).thenReturn(null);
        TutorEntity req = tutor(9L, null, 8L, 0);
        assertEquals(403, assertThrows(BizException.class, () -> service.update(7L, req)).getCode());

        TutorEntity old = tutor(5L, 7L, 1L, 1);
        old.setCity("上海");
        when(tutorMapper.selectById(5L)).thenReturn(old);
        TutorEntity req2 = tutor(5L, null, 8L, 0);
        req2.setCity(null);
        service.update(7L, req2);
        ArgumentCaptor<TutorEntity> captor = ArgumentCaptor.forClass(TutorEntity.class);
        verify(tutorMapper).updateById(captor.capture());
        assertEquals("上海", captor.getValue().getCity());

        TutorEntity req3 = tutor(5L, null, 8L, 0);
        req3.setCity(" 杭州 ");
        service.update(7L, req3);
        ArgumentCaptor<TutorEntity> captor2 = ArgumentCaptor.forClass(TutorEntity.class);
        verify(tutorMapper, times(2)).updateById(captor2.capture());
        assertEquals("杭州", captor2.getAllValues().get(1).getCity());
        verify(cacheEvictor, times(2)).evictTutorList();
    }

    @Test
    @DisplayName("citySuggestions：null/超长关键词 trim 截断；mapper 返回 null 兜底空列表")
    void citySuggestionsBranches() {
        when(tutorMapper.selectCitySuggestions(anyString())).thenReturn(null);
        assertTrue(service.citySuggestions(null).isEmpty());
        when(tutorMapper.selectCitySuggestions(anyString())).thenReturn(List.of("苏州", "上海"));
        assertEquals(2, service.citySuggestions(" " + "城".repeat(60)).size());

        ArgumentCaptor<String> captor = ArgumentCaptor.forClass(String.class);
        verify(tutorMapper, times(2)).selectCitySuggestions(captor.capture());
        assertEquals("", captor.getAllValues().get(0));
        assertEquals(50, captor.getAllValues().get(1).length());
    }

    @Test
    @DisplayName("audit：不存在/非待审报错；通过只更新状态；驳回理由 null/空白/trim/截断 200 字与通知")
    void auditBranches() {
        when(tutorMapper.selectById(1L)).thenReturn(null);
        assertEquals("家教信息不存在",
                assertThrows(BizException.class, () -> service.audit(1L, true, null)).getMessage());
        when(tutorMapper.selectById(2L)).thenReturn(tutor(2L, 7L, 1L, 1));
        assertEquals("仅待审核状态可审核",
                assertThrows(BizException.class, () -> service.audit(2L, true, null)).getMessage());
        verify(tutorMapper, never()).updateById(any(TutorEntity.class));

        TutorEntity pass = tutor(3L, 7L, 1L, 0);
        when(tutorMapper.selectById(3L)).thenReturn(pass);
        service.audit(3L, true, null);
        assertEquals(1, pass.getStatus());
        verify(tutorMapper).updateById(pass);
        verify(cacheEvictor).evictTutorList();
        verify(messageService, never()).send(any(), any(), any(), any());

        TutorEntity rejectNull = tutor(4L, 8L, 1L, 0);
        when(tutorMapper.selectById(4L)).thenReturn(rejectNull);
        service.audit(4L, false, null);
        assertEquals(3, rejectNull.getStatus());

        TutorEntity rejectBlank = tutor(5L, 9L, 1L, 0);
        when(tutorMapper.selectById(5L)).thenReturn(rejectBlank);
        service.audit(5L, false, "   ");

        TutorEntity rejectTrim = tutor(6L, 10L, 1L, 0);
        when(tutorMapper.selectById(6L)).thenReturn(rejectTrim);
        service.audit(6L, false, " 材料模糊 ");

        TutorEntity rejectLong = tutor(7L, 11L, 1L, 0);
        when(tutorMapper.selectById(7L)).thenReturn(rejectLong);
        String longReason = "超".repeat(250);
        service.audit(7L, false, longReason);

        ArgumentCaptor<String> msgCaptor = ArgumentCaptor.forClass(String.class);
        verify(messageService, times(4)).send(eq(0L), anyLong(), eq(3), msgCaptor.capture());
        assertEquals("您的家教信息审核未通过，请修改后重新提交", msgCaptor.getAllValues().get(0));
        assertEquals("您的家教信息审核未通过，请修改后重新提交", msgCaptor.getAllValues().get(1));
        assertEquals("您的家教信息审核未通过，原因：材料模糊", msgCaptor.getAllValues().get(2));
        assertEquals("您的家教信息审核未通过，原因：" + "超".repeat(200), msgCaptor.getAllValues().get(3));
        verify(cacheEvictor, times(5)).evictTutorList();
    }

    @Test
    @DisplayName("recommendWeights：返回认证/评分/完课/信用四项权重")
    void recommendWeights() {
        Map<String, Object> weights = service.recommendWeights();
        assertEquals(List.of("cert", "rating", "finish", "credit"), new ArrayList<>(weights.keySet()));
        assertEquals(0.35, weights.get("cert"));
        assertEquals(0.25, weights.get("rating"));
        assertEquals(0.20, weights.get("finish"));
        assertEquals(0.20, weights.get("credit"));
    }

    @Test
    @DisplayName("ranking：空白 sort 默认 score，前后空格 trim 后小写匹配；limit 上限 50")
    void rankingTrimAndBlankSort() {
        when(tutorMapper.selectRanking(anyInt(), anyString())).thenReturn(Collections.emptyList());
        service.ranking(50, "   ");
        verify(tutorMapper).selectRanking(50, "score");
        service.ranking(60, "  ORDERS ");
        verify(tutorMapper).selectRanking(50, "orders");
        service.ranking(3, " Favorites ");
        verify(tutorMapper).selectRanking(3, "favorites");
    }
}