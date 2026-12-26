package com.tutor.platform.service.impl;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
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
import com.tutor.platform.service.GovernanceService;
import com.tutor.platform.service.MessageService;
import com.tutor.platform.vo.EvaluationVO;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class EvaluationServiceGapTest {

    private static final Long STUDENT_ID = 10L;
    private static final Long TUTOR_ID = 2L;
    private static final Long ORDER_ID = 1L;

    private AppointmentMapper appointmentMapper;
    private EvaluationMapper evaluationMapper;
    private TutorMapper tutorMapper;
    private UserMapper userMapper;
    private MessageService messageService;
    private CacheEvictor cacheEvictor;
    private GovernanceService governanceService;
    private EvaluationServiceImpl service;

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
        governanceService = mock(GovernanceService.class);
        service = new EvaluationServiceImpl(appointmentMapper, evaluationMapper, tutorMapper,
                userMapper, messageService, cacheEvictor, governanceService);
    }

    private AppointmentEntity finishedOrder() {
        AppointmentEntity o = new AppointmentEntity();
        o.setId(ORDER_ID);
        o.setStudentId(STUDENT_ID);
        o.setTutorId(TUTOR_ID);
        o.setStatus(OrderDomain.FINISHED);
        return o;
    }

    private EvaluationCreateDTO dto(Integer score, String content) {
        EvaluationCreateDTO d = new EvaluationCreateDTO();
        d.setOrderId(ORDER_ID);
        d.setScore(score);
        d.setContent(content);
        return d;
    }

    @Test
    @DisplayName("评价提交：查重计数为 null 视作未评价；低分评价（<=2）记违规且保留评分与通知")
    void submitNullExistsAndLowScoreRecordsViolation() {
        when(appointmentMapper.selectById(ORDER_ID)).thenReturn(finishedOrder());
        when(evaluationMapper.selectCount(any())).thenReturn(null);
        when(evaluationMapper.insert(any(EvaluationEntity.class))).thenAnswer(inv -> {
            ((EvaluationEntity) inv.getArgument(0)).setId(55L);
            return 1;
        });

        service.submit(STUDENT_ID, dto(2, "需要改进"));

        ArgumentCaptor<EvaluationEntity> captor = ArgumentCaptor.forClass(EvaluationEntity.class);
        verify(evaluationMapper).insert(captor.capture());
        assertEquals(2, captor.getValue().getScore());
        assertEquals("需要改进", captor.getValue().getContent());
        verify(tutorMapper).updateRatingByUserId(TUTOR_ID);
        verify(governanceService).recordViolation(TUTOR_ID, 4, "evaluation", 55L, 0,
                "学生低分评价（2 分）", null);
        ArgumentCaptor<String> content = ArgumentCaptor.forClass(String.class);
        verify(messageService).send(eq(STUDENT_ID), eq(TUTOR_ID), eq(3), content.capture());
        assertEquals("学生给您的授课打了2分，评价：需要改进", content.getValue());
        verify(cacheEvictor).evictTutorList();
    }

    @Test
    @DisplayName("评价提交：score 为 null 不触发低分违规，正常完成评分重算与通知")
    void submitNullScoreSkipsViolation() {
        when(appointmentMapper.selectById(ORDER_ID)).thenReturn(finishedOrder());
        when(evaluationMapper.selectCount(any())).thenReturn(0L);

        service.submit(STUDENT_ID, dto(null, "不错"));

        verify(evaluationMapper).insert(any(EvaluationEntity.class));
        verify(governanceService, never()).recordViolation(any(), any(), any(), any(), anyInt(), any(), any());
        verify(tutorMapper).updateRatingByUserId(TUTOR_ID);
        ArgumentCaptor<String> content = ArgumentCaptor.forClass(String.class);
        verify(messageService).send(eq(STUDENT_ID), eq(TUTOR_ID), eq(3), content.capture());
        assertEquals("学生给您的授课打了null分，评价：不错", content.getValue());
        verify(cacheEvictor).evictTutorList();
    }

    @Test
    @DisplayName("已评价订单 ID：orderId 为 null 的记录被跳过，空列表返回空")
    void listEvaluatedOrderIdsSkipsNullOrderId() {
        EvaluationEntity noOrder = new EvaluationEntity();
        noOrder.setId(1L);
        EvaluationEntity valid = new EvaluationEntity();
        valid.setOrderId(8L);
        when(evaluationMapper.selectList(any())).thenReturn(Arrays.asList(noOrder, valid, valid));

        List<Long> ids = service.listEvaluatedOrderIds(STUDENT_ID);

        assertEquals(List.of(8L), ids);
        when(evaluationMapper.selectList(any())).thenReturn(List.of());
        assertEquals(List.of(), service.listEvaluatedOrderIds(STUDENT_ID));
    }

    @Test
    @DisplayName("评价转换：老师真实姓名空白时回退用户名，学生为空保持 null")
    void toVoTutorBlankRealNameAndMissingStudent() {
        EvaluationEntity e = new EvaluationEntity();
        e.setId(5L);
        e.setOrderId(9L);
        e.setStudentId(STUDENT_ID);
        e.setTutorId(TUTOR_ID);
        e.setScore(4);
        Page<EvaluationEntity> page = new Page<>(1, 10);
        page.setRecords(List.of(e));
        when(evaluationMapper.selectPage(any(), any())).thenReturn(page);
        when(userMapper.selectById(STUDENT_ID)).thenReturn(null);
        UserEntity tutor = new UserEntity();
        tutor.setId(TUTOR_ID);
        tutor.setRealName("   ");
        tutor.setUsername("tutor_blank_name");
        when(userMapper.selectById(TUTOR_ID)).thenReturn(tutor);

        IPage<EvaluationVO> result = service.pageByTutor(TUTOR_ID, 1, 10);

        EvaluationVO vo = result.getRecords().get(0);
        assertEquals("tutor_blank_name", vo.getTutorName());
        assertNull(vo.getStudentName());
        assertEquals(9L, vo.getOrderId());
        verify(userMapper).selectById(STUDENT_ID);
    }
}