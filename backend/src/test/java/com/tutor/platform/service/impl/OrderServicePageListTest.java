package com.tutor.platform.service.impl;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.tutor.platform.common.CacheEvictor;
import com.tutor.platform.entity.AppointmentEntity;
import com.tutor.platform.entity.SubjectEntity;
import com.tutor.platform.entity.TutorEntity;
import com.tutor.platform.entity.UserEntity;
import com.tutor.platform.mapper.AppointmentMapper;
import com.tutor.platform.mapper.RescheduleMapper;
import com.tutor.platform.mapper.SubjectMapper;
import com.tutor.platform.mapper.TutorMapper;
import com.tutor.platform.mapper.UserMapper;
import com.tutor.platform.service.GovernanceService;
import com.tutor.platform.service.MessageService;
import com.tutor.platform.service.WaitlistService;
import com.tutor.platform.vo.OrderVO;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 订单列表分页单元测试：关键词筛选（订单号/对方姓名/科目）与「再次预约」所需的 tutorInfoId 回填。
 */
class OrderServicePageListTest {

    private AppointmentMapper appointmentMapper;
    private TutorMapper tutorMapper;
    private UserMapper userMapper;
    private SubjectMapper subjectMapper;
    private RescheduleMapper rescheduleMapper;
    private OrderServiceImpl service;

    @BeforeAll
    static void initLambdaCache() {
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), ""), AppointmentEntity.class);
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), ""), UserEntity.class);
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), ""), SubjectEntity.class);
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), ""), TutorEntity.class);
    }

    @BeforeEach
    void setUp() {
        appointmentMapper = mock(AppointmentMapper.class);
        tutorMapper = mock(TutorMapper.class);
        userMapper = mock(UserMapper.class);
        subjectMapper = mock(SubjectMapper.class);
        rescheduleMapper = mock(RescheduleMapper.class);
        service = new OrderServiceImpl(
                appointmentMapper, tutorMapper, userMapper, subjectMapper,
                mock(MessageService.class), rescheduleMapper,
                mock(StringRedisTemplate.class), new ObjectMapper(),
                mock(CacheEvictor.class), mock(GovernanceService.class), mock(WaitlistService.class));
    }

    private AppointmentEntity order(long id, long studentId, long tutorId, long subjectId) {
        AppointmentEntity o = new AppointmentEntity();
        o.setId(id);
        o.setOrderNo("2026122612000000" + id);
        o.setStudentId(studentId);
        o.setTutorId(tutorId);
        o.setSubjectId(subjectId);
        o.setAppointDate(LocalDate.of(2026, 12, 20));
        o.setTimeSlot("09:00-11:00");
        o.setTotalPrice(new BigDecimal("200.00"));
        o.setStatus(3);
        o.setCreateTime(LocalDateTime.of(2026, 12, 20, 10, 0));
        return o;
    }

    private UserEntity user(long id, String realName, String username) {
        UserEntity u = new UserEntity();
        u.setId(id);
        u.setRealName(realName);
        u.setUsername(username);
        return u;
    }

    @Test
    @DisplayName("订单列表关键词：命中老师姓名时拼入 LIKE 条件，并回填 tutorInfoId 与科目名")
    void pageListKeywordMatchesTutorAndFillsTutorInfoId() {
        AppointmentEntity o = order(1L, 4L, 2L, 3L);
        Page<AppointmentEntity> page = new Page<>(1, 10);
        page.setRecords(List.of(o));
        page.setTotal(1);
        when(appointmentMapper.selectPage(any(), any())).thenReturn(page);

        UserEntity teacher = user(2L, "王老师", "tutor01");
        UserEntity student = user(4L, "张同学", "student01");
        when(userMapper.selectList(any())).thenReturn(List.of(teacher));
        when(subjectMapper.selectList(any())).thenReturn(List.of());
        when(userMapper.selectBatchIds(any())).thenReturn(List.of(teacher, student));
        SubjectEntity sub = new SubjectEntity();
        sub.setId(3L);
        sub.setName("数学");
        when(subjectMapper.selectBatchIds(any())).thenReturn(List.of(sub));
        when(rescheduleMapper.selectByOrderIds(any())).thenReturn(List.of());
        TutorEntity tutor = new TutorEntity();
        tutor.setId(9L);
        tutor.setUserId(2L);
        tutor.setStatus(1);
        when(tutorMapper.selectList(any())).thenReturn(List.of(tutor));

        IPage<OrderVO> result = service.pageList(4L, 1, 1, 10, null, null, null, null, "王老师");

        assertEquals(1, result.getRecords().size());
        OrderVO vo = result.getRecords().get(0);
        assertEquals("王老师", vo.getTutorName());
        assertEquals("张同学", vo.getStudentName());
        assertEquals("数学", vo.getSubjectName());
        assertEquals(9L, vo.getTutorInfoId());

        ArgumentCaptor<LambdaQueryWrapper> cap = ArgumentCaptor.forClass(LambdaQueryWrapper.class);
        verify(appointmentMapper).selectPage(any(), cap.capture());
        // MyBatis-Plus 的参数值在生成 SQL 片段时才写入 paramNameValuePairs，需先触发 getSqlSegment()
        String sql = cap.getValue().getSqlSegment();
        boolean hasLike = sql.contains("LIKE") && cap.getValue().getParamNameValuePairs().values().stream()
                .anyMatch(v -> "%王老师%".equals(String.valueOf(v)));
        assertTrue(hasLike, "关键词应拼进 LIKE 条件，实际 SQL：" + sql);
        verify(userMapper, times(1)).selectList(any());
        verify(subjectMapper, times(1)).selectList(any());
    }

    @Test
    @DisplayName("订单列表无关键词：不额外查用户/科目；同一老师多条家教信息优先取已上架那条")
    void pageListWithoutKeywordSkipsKeywordQueriesAndPrefersOnlineTutor() {
        AppointmentEntity o = order(2L, 4L, 2L, 3L);
        Page<AppointmentEntity> page = new Page<>(1, 10);
        page.setRecords(List.of(o));
        page.setTotal(1);
        when(appointmentMapper.selectPage(any(), any())).thenReturn(page);

        UserEntity teacher = user(2L, "王老师", "tutor01");
        when(userMapper.selectBatchIds(any())).thenReturn(List.of(teacher));
        when(subjectMapper.selectBatchIds(any())).thenReturn(List.of());
        when(rescheduleMapper.selectByOrderIds(any())).thenReturn(List.of());
        TutorEntity offline = new TutorEntity();
        offline.setId(5L);
        offline.setUserId(2L);
        offline.setStatus(2);
        TutorEntity online = new TutorEntity();
        online.setId(9L);
        online.setUserId(2L);
        online.setStatus(1);
        when(tutorMapper.selectList(any())).thenReturn(List.of(offline, online));

        IPage<OrderVO> result = service.pageList(4L, 1, 1, 10, null, null, null, null, "   ");

        assertEquals(9L, result.getRecords().get(0).getTutorInfoId());
        verify(userMapper, never()).selectList(any());
        verify(subjectMapper, never()).selectList(any());
    }
}
