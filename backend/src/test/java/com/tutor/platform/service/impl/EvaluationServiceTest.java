package com.tutor.platform.service.impl;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.tutor.platform.common.BizException;
import com.tutor.platform.common.CacheEvictor;
import com.tutor.platform.domain.OrderDomain;
import com.tutor.platform.dto.EvaluationCreateDTO;
import com.tutor.platform.entity.AppointmentEntity;
import com.tutor.platform.entity.EvaluationEntity;
import com.tutor.platform.entity.UserEntity;
import com.tutor.platform.mapper.AppointmentMapper;
import com.tutor.platform.mapper.EvaluationMapper;
import com.tutor.platform.mapper.TutorMapper;
import com.tutor.platform.mapper.UserMapper;
import com.tutor.platform.service.MessageService;
import com.tutor.platform.vo.EvaluationVO;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.dao.DuplicateKeyException;

import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 评价提交单元测试：归属、订单状态、重复评价、唯一索引并发兜底、评分重算与通知。
 *
 * <p>纯 Mockito，不启动 Spring，也不连接数据库；唯一索引的真实行为由
 * {@code uk_order_student} 保证，本类用 {@link DuplicateKeyException} 模拟并发冲突。
 */
class EvaluationServiceTest {

    private AppointmentMapper appointmentMapper;
    private EvaluationMapper evaluationMapper;
    private TutorMapper tutorMapper;
    private UserMapper userMapper;
    private MessageService messageService;
    private CacheEvictor cacheEvictor;
    private com.tutor.platform.service.GovernanceService governanceService;
    private EvaluationServiceImpl service;

    private static final Long STUDENT_ID = 10L;
    private static final Long TUTOR_ID = 2L;
    private static final Long ORDER_ID = 1L;

    @BeforeAll
    static void initMybatisPlusLambdaCache() {
        TableInfoHelper.initTableInfo(
                new MapperBuilderAssistant(new MybatisConfiguration(), ""),
                EvaluationEntity.class);
    }

    @BeforeEach
    void setUp() {
        appointmentMapper = mock(AppointmentMapper.class);
        evaluationMapper = mock(EvaluationMapper.class);
        tutorMapper = mock(TutorMapper.class);
        userMapper = mock(UserMapper.class);
        messageService = mock(MessageService.class);
        cacheEvictor = mock(CacheEvictor.class);
        governanceService = mock(com.tutor.platform.service.GovernanceService.class);
        service = new EvaluationServiceImpl(
                appointmentMapper, evaluationMapper, tutorMapper, userMapper, messageService, cacheEvictor,
                governanceService);
    }

    private AppointmentEntity order(Long id, Long studentId, int status) {
        AppointmentEntity o = new AppointmentEntity();
        o.setId(id);
        o.setOrderNo("T20261206000001");
        o.setStudentId(studentId);
        o.setTutorId(TUTOR_ID);
        o.setSubjectId(1L);
        o.setStatus(status);
        o.setCreateTime(LocalDateTime.of(2026, 12, 1, 10, 0));
        return o;
    }

    private EvaluationCreateDTO dto(Long orderId, int score, String content) {
        EvaluationCreateDTO d = new EvaluationCreateDTO();
        d.setOrderId(orderId);
        d.setScore(score);
        d.setContent(content);
        return d;
    }

    @Test
    @DisplayName("评价提交：订单不存在 → 订单不存在")
    void rejectMissingOrder() {
        BizException e = assertThrows(BizException.class,
                () -> service.submit(STUDENT_ID, dto(ORDER_ID, 5, "很好")));
        assertEquals("订单不存在", e.getMessage());
    }

    @Test
    @DisplayName("评价提交：订单不属于该学生 → 403 无权评价")
    void rejectOtherStudentsOrder() {
        when(appointmentMapper.selectById(ORDER_ID)).thenReturn(order(ORDER_ID, 11L, OrderDomain.FINISHED));

        BizException e = assertThrows(BizException.class,
                () -> service.submit(STUDENT_ID, dto(ORDER_ID, 5, "很好")));
        assertEquals(403, e.getCode());
        assertEquals("无权评价该订单", e.getMessage());
    }

    @Test
    @DisplayName("评价提交：订单不是已完成 → 仅已完成订单可评价")
    void rejectNotFinishedOrder() {
        when(appointmentMapper.selectById(ORDER_ID))
                .thenReturn(order(ORDER_ID, STUDENT_ID, OrderDomain.TEACHING));

        BizException e = assertThrows(BizException.class,
                () -> service.submit(STUDENT_ID, dto(ORDER_ID, 5, "很好")));
        assertEquals(400, e.getCode());
        assertEquals("仅已完成订单可评价", e.getMessage());
    }

    @Test
    @DisplayName("评价提交：已有评价 → 拒绝重复提交且不重算评分")
    void rejectDuplicateEvaluation() {
        when(appointmentMapper.selectById(ORDER_ID))
                .thenReturn(order(ORDER_ID, STUDENT_ID, OrderDomain.FINISHED));
        when(evaluationMapper.selectCount(any())).thenReturn(1L);

        BizException e = assertThrows(BizException.class,
                () -> service.submit(STUDENT_ID, dto(ORDER_ID, 5, "很好")));
        assertEquals(400, e.getCode());
        assertEquals("该订单已评价，请勿重复提交", e.getMessage());

        verify(evaluationMapper, never()).insert(any(EvaluationEntity.class));
        verify(tutorMapper, never()).updateRatingByUserId(anyLong());
        verify(messageService, never()).send(anyLong(), anyLong(), anyInt(), any());
        verify(cacheEvictor, never()).evictTutorList();
    }

    @Test
    @DisplayName("评价提交：并发唯一索引冲突 → 也转成友好提示，不是 500")
    void duplicateKeyConvertsToBusinessMessage() {
        when(appointmentMapper.selectById(ORDER_ID))
                .thenReturn(order(ORDER_ID, STUDENT_ID, OrderDomain.FINISHED));
        when(evaluationMapper.selectCount(any())).thenReturn(0L);
        when(evaluationMapper.insert(any(EvaluationEntity.class)))
                .thenThrow(new DuplicateKeyException("Duplicate entry '1-10' for key 'uk_order_student'"));

        BizException e = assertThrows(BizException.class,
                () -> service.submit(STUDENT_ID, dto(ORDER_ID, 5, "很好")));

        // 关键：必须与手工查重同文案，且是 400 业务异常，不能是 500
        assertEquals(400, e.getCode());
        assertEquals("该订单已评价，请勿重复提交", e.getMessage());
        verify(tutorMapper, never()).updateRatingByUserId(anyLong());
        verify(messageService, never()).send(anyLong(), anyLong(), anyInt(), any());
        verify(cacheEvictor, never()).evictTutorList();
    }

    @Test
    @DisplayName("评价提交：正常提交 → 写评价、重算评分、发消息、清老师列表缓存")
    void submitSuccess() {
        when(appointmentMapper.selectById(ORDER_ID))
                .thenReturn(order(ORDER_ID, STUDENT_ID, OrderDomain.FINISHED));
        when(evaluationMapper.selectCount(any())).thenReturn(0L);

        service.submit(STUDENT_ID, dto(ORDER_ID, 5, "讲得很好"));

        ArgumentCaptor<EvaluationEntity> captor = ArgumentCaptor.forClass(EvaluationEntity.class);
        verify(evaluationMapper, times(1)).insert(captor.capture());
        EvaluationEntity saved = captor.getValue();
        assertEquals(ORDER_ID, saved.getOrderId());
        assertEquals(STUDENT_ID, saved.getStudentId());
        assertEquals(TUTOR_ID, saved.getTutorId());
        assertEquals(5, saved.getScore());
        assertEquals("讲得很好", saved.getContent());

        verify(tutorMapper, times(1)).updateRatingByUserId(TUTOR_ID);
        ArgumentCaptor<String> content = ArgumentCaptor.forClass(String.class);
        verify(messageService, times(1)).send(
                eq(STUDENT_ID), eq(TUTOR_ID), eq(3), content.capture());
        assertTrue(content.getValue().contains("5分"));
        assertTrue(content.getValue().contains("评价：讲得很好"));
        verify(cacheEvictor, times(1)).evictTutorList();
    }

    @Test
    @DisplayName("评价提交：content 为 null/空白时，消息不出现「评价：null」")
    void blankContentDoesNotLeakNull() {
        AppointmentEntity first = order(1L, STUDENT_ID, OrderDomain.FINISHED);
        AppointmentEntity second = order(2L, STUDENT_ID, OrderDomain.FINISHED);
        when(appointmentMapper.selectById(1L)).thenReturn(first);
        when(appointmentMapper.selectById(2L)).thenReturn(second);
        when(evaluationMapper.selectCount(any())).thenReturn(0L);

        service.submit(STUDENT_ID, dto(1L, 5, null));
        service.submit(STUDENT_ID, dto(2L, 4, "   "));

        ArgumentCaptor<String> contents = ArgumentCaptor.forClass(String.class);
        verify(messageService, times(2)).send(
                eq(STUDENT_ID), eq(TUTOR_ID), eq(3), contents.capture());
        List<String> sent = contents.getAllValues();
        assertEquals(2, sent.size());
        assertEquals("学生给您的授课打了5分", sent.get(0));
        assertEquals("学生给您的授课打了4分", sent.get(1));
        assertFalse(sent.stream().anyMatch(s -> s.contains("评价：null")));
        assertFalse(sent.stream().anyMatch(s -> s.contains("评价：   ")));
        verify(cacheEvictor, times(2)).evictTutorList();
    }

    @Test
    @DisplayName("已评价订单 ID：按当前学生查询并去重")
    void listEvaluatedOrderIdsDistinct() {
        EvaluationEntity a = new EvaluationEntity();
        a.setOrderId(11L);
        EvaluationEntity b = new EvaluationEntity();
        b.setOrderId(12L);
        EvaluationEntity dup = new EvaluationEntity();
        dup.setOrderId(11L);
        when(evaluationMapper.selectList(any())).thenReturn(List.of(a, b, dup));
        List<Long> ids = service.listEvaluatedOrderIds(STUDENT_ID);
        assertEquals(List.of(11L, 12L), ids);
    }

    @Test
    @DisplayName("老师评价分页：页码/页大小收敛到合法范围，并转换学生姓名")
    void pageByTutorNormalizesAndConverts() {
        EvaluationEntity e = new EvaluationEntity();
        e.setId(1L);
        e.setOrderId(100L);
        e.setStudentId(STUDENT_ID);
        e.setTutorId(TUTOR_ID);
        e.setScore(5);
        e.setContent("讲得很清楚");
        Page<EvaluationEntity> page = new Page<>(1, 200);
        page.setRecords(List.of(e));
        page.setTotal(1);
        when(evaluationMapper.selectPage(any(), any())).thenReturn(page);
        UserEntity stu = new UserEntity();
        stu.setId(STUDENT_ID);
        stu.setRealName("学生甲");
        when(userMapper.selectById(STUDENT_ID)).thenReturn(stu);

        IPage<EvaluationVO> result = service.pageByTutor(TUTOR_ID, 0, 9999);

        ArgumentCaptor<IPage> pageCaptor = ArgumentCaptor.forClass(IPage.class);
        verify(evaluationMapper).selectPage(pageCaptor.capture(), any());
        assertEquals(1L, pageCaptor.getValue().getCurrent());
        assertEquals(200L, pageCaptor.getValue().getSize());
        assertEquals(1, result.getRecords().size());
        assertEquals("学生甲", result.getRecords().get(0).getStudentName());
        assertEquals("讲得很清楚", result.getRecords().get(0).getContent());
        assertEquals(5, result.getRecords().get(0).getScore());
    }

    @Test
    @DisplayName("老师评价分页：学生账号缺失时 studentName 为 null，不抛空指针")
    void pageByTutorMissingStudentDoesNotNpe() {
        EvaluationEntity e = new EvaluationEntity();
        e.setId(2L);
        e.setOrderId(101L);
        e.setStudentId(999L);
        e.setTutorId(TUTOR_ID);
        e.setScore(4);
        Page<EvaluationEntity> page = new Page<>(1, 10);
        page.setRecords(List.of(e));
        when(evaluationMapper.selectPage(any(), any())).thenReturn(page);
        when(userMapper.selectById(999L)).thenReturn(null);

        IPage<EvaluationVO> result = service.pageByTutor(TUTOR_ID, 1, 10);

        assertEquals(1, result.getRecords().size());
        assertEquals(999L, result.getRecords().get(0).getStudentId());
        assertNull(result.getRecords().get(0).getStudentName());
    }

    @Test
    @DisplayName("学生我的评价分页：返回老师姓名与老师回复，页码/页大小收敛")
    void pageByStudentReturnsTutorNameAndReply() {
        EvaluationEntity e = new EvaluationEntity();
        e.setId(3L);
        e.setOrderId(102L);
        e.setStudentId(STUDENT_ID);
        e.setTutorId(TUTOR_ID);
        e.setScore(5);
        e.setContent("很有耐心");
        e.setReply("谢谢认可");
        e.setCreateTime(LocalDateTime.of(2026, 12, 20, 10, 0));
        Page<EvaluationEntity> page = new Page<>(1, 100);
        page.setRecords(List.of(e));
        page.setTotal(1);
        when(evaluationMapper.selectPage(any(), any())).thenReturn(page);
        UserEntity stu = new UserEntity();
        stu.setId(STUDENT_ID);
        stu.setRealName("学生甲");
        when(userMapper.selectById(STUDENT_ID)).thenReturn(stu);
        UserEntity tutor = new UserEntity();
        tutor.setId(TUTOR_ID);
        tutor.setRealName("王老师");
        when(userMapper.selectById(TUTOR_ID)).thenReturn(tutor);

        IPage<EvaluationVO> result = service.pageByStudent(STUDENT_ID, 0, 9999);

        ArgumentCaptor<IPage> pageCaptor = ArgumentCaptor.forClass(IPage.class);
        verify(evaluationMapper).selectPage(pageCaptor.capture(), any());
        assertEquals(1L, pageCaptor.getValue().getCurrent());
        assertEquals(200L, pageCaptor.getValue().getSize());
        assertEquals(1, result.getRecords().size());
        EvaluationVO vo = result.getRecords().get(0);
        assertEquals("王老师", vo.getTutorName());
        assertEquals("谢谢认可", vo.getReply());
        assertEquals("很有耐心", vo.getContent());
    }

    @Test
    @DisplayName("学生我的评价分页：老师未填真实姓名时回退用户名")
    void pageByStudentTutorNameFallsBackToUsername() {
        EvaluationEntity e = new EvaluationEntity();
        e.setId(4L);
        e.setOrderId(103L);
        e.setStudentId(STUDENT_ID);
        e.setTutorId(TUTOR_ID);
        e.setScore(4);
        Page<EvaluationEntity> page = new Page<>(1, 10);
        page.setRecords(List.of(e));
        when(evaluationMapper.selectPage(any(), any())).thenReturn(page);
        UserEntity tutor = new UserEntity();
        tutor.setId(TUTOR_ID);
        tutor.setUsername("tutor01");
        when(userMapper.selectById(TUTOR_ID)).thenReturn(tutor);

        IPage<EvaluationVO> result = service.pageByStudent(STUDENT_ID, 1, 10);

        assertEquals("tutor01", result.getRecords().get(0).getTutorName());
        assertEquals(STUDENT_ID, result.getRecords().get(0).getStudentId());
    }
}
