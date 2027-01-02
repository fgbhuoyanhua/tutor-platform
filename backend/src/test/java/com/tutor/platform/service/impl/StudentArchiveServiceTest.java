package com.tutor.platform.service.impl;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.tutor.platform.common.BizException;
import com.tutor.platform.common.BookingRules;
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
import com.tutor.platform.vo.StudentArchiveVO;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * 老师端学生学习档案 / 成长汇总服务单测：
 * 口径（仅本人学生、完成类仅 status=3）、课时×2、金额求和、学科学时排序、近6个月趋势补0、
 * 报告/评价隔离与均分、非本人学生 404 不泄露数据、空结构与脏数据容错。
 */
class StudentArchiveServiceTest {

    private static final Long TUTOR_ID = 2L;
    private static final Long STUDENT_ID = 4L;
    private static final DateTimeFormatter MONTH_FMT = DateTimeFormatter.ofPattern("yyyy-MM");

    private AppointmentMapper appointmentMapper;
    private UserMapper userMapper;
    private SubjectMapper subjectMapper;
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
        userMapper = mock(UserMapper.class);
        subjectMapper = mock(SubjectMapper.class);
        service = new OrderServiceImpl(
                appointmentMapper, mock(TutorMapper.class), userMapper, subjectMapper,
                mock(MessageService.class), mock(RescheduleMapper.class),
                mock(StringRedisTemplate.class), new ObjectMapper(),
                mock(CacheEvictor.class), mock(GovernanceService.class), mock(WaitlistService.class),
                mock(com.tutor.platform.service.TutorAvailabilityService.class));
    }

    private Map<String, Object> map(Object... kv) {
        Map<String, Object> m = new HashMap<>();
        for (int i = 0; i + 1 < kv.length; i += 2) {
            m.put(String.valueOf(kv[i]), kv[i + 1]);
        }
        return m;
    }

    private Map<String, Object> summary(long orderCount, long finished, long waiting, LocalDate lastDate) {
        return map("student_id", STUDENT_ID, "order_count", orderCount, "finished_count", finished,
                "waiting_count", waiting, "last_date", lastDate);
    }

    private StudentArchiveVO.SubjectHoursVO subjectRow(Long subjectId, String name, Long count, BigDecimal amount) {
        return StudentArchiveVO.SubjectHoursVO.builder()
                .subjectId(subjectId).subjectName(name).finishedCount(count).amount(amount).build();
    }

    private UserEntity user(Long id, String realName) {
        UserEntity u = new UserEntity();
        u.setId(id);
        u.setRealName(realName);
        return u;
    }

    @Test
    @DisplayName("正常聚合：概览同口径、完成课时×2、金额求和、学科学时按次数降序、近6个月补0、报告与评价均分")
    void aggregatesArchiveForCompletedOrders() {
        when(appointmentMapper.myStudentSummary(TUTOR_ID, STUDENT_ID))
                .thenReturn(summary(5, 3, 2, LocalDate.of(2026, 12, 20)));
        when(userMapper.selectById(STUDENT_ID)).thenReturn(user(STUDENT_ID, "张同学"));
        // 故意按次数升序返回，验证服务层会按完成次数/课时从高到低排序
        when(appointmentMapper.studentArchiveSubjectHours(TUTOR_ID, STUDENT_ID)).thenReturn(List.of(
                subjectRow(3L, "英语", 1L, new BigDecimal("100.50")),
                subjectRow(2L, "数学", 2L, new BigDecimal("200.00"))));

        YearMonth cur = YearMonth.from(LocalDate.now(ZoneId.of("Asia/Shanghai")));
        String curKey = cur.format(MONTH_FMT);
        String twoAgoKey = cur.minusMonths(2).format(MONTH_FMT);
        when(appointmentMapper.studentArchiveMonthlyCounts(eq(TUTOR_ID), eq(STUDENT_ID),
                eq(cur.minusMonths(5).atDay(1)), eq(cur.atEndOfMonth())))
                .thenReturn(List.of(map("month", curKey, "finishedCount", 2L),
                        map("month", twoAgoKey, "finishedCount", 1L)));

        StudentArchiveVO.ReportItemVO report1 = StudentArchiveVO.ReportItemVO.builder()
                .id(11L).orderId(101L).orderNo("NO-101").subjectName("数学")
                .appointDate(LocalDate.of(2026, 12, 1)).timeSlot("09:00-11:00")
                .content("报告正文一").build();
        StudentArchiveVO.ReportItemVO report2 = StudentArchiveVO.ReportItemVO.builder()
                .id(12L).orderId(102L).orderNo("NO-102").subjectName(null)
                .appointDate(LocalDate.of(2026, 12, 10)).timeSlot("13:00-15:00")
                .content("报告正文二").build();
        when(appointmentMapper.studentArchiveReports(TUTOR_ID, STUDENT_ID)).thenReturn(List.of(report1, report2));

        StudentArchiveVO.EvaluationItemVO eval1 = StudentArchiveVO.EvaluationItemVO.builder()
                .id(21L).orderId(101L).orderNo("NO-101").subjectName("数学")
                .score(5).content("讲得很清楚").reply("谢谢").build();
        StudentArchiveVO.EvaluationItemVO eval2 = StudentArchiveVO.EvaluationItemVO.builder()
                .id(22L).orderId(102L).orderNo("NO-102").subjectName("英语")
                .score(4).content("不错").reply(null).build();
        when(appointmentMapper.studentArchiveEvaluations(TUTOR_ID, STUDENT_ID)).thenReturn(List.of(eval1, eval2));

        StudentArchiveVO vo = service.studentArchive(TUTOR_ID, STUDENT_ID);

        // 基础概览与 MyStudentVO 同口径
        assertEquals(STUDENT_ID, vo.getStudentId());
        assertEquals("张同学", vo.getStudentName());
        assertEquals(5L, vo.getOrderCount());
        assertEquals(3L, vo.getFinishedCount());
        assertEquals(2L, vo.getWaitingCount());
        assertEquals("2026-12-20", vo.getLastDate());

        // 课时与金额
        assertEquals(6L, vo.getFinishedHours());
        assertEquals(0, new BigDecimal("300.50").compareTo(vo.getTotalAmount()));
        assertEquals(2, vo.getTotalAmount().scale());

        // 学科学时：次数/课时从高到低
        assertEquals(2, vo.getSubjectHours().size());
        StudentArchiveVO.SubjectHoursVO first = vo.getSubjectHours().get(0);
        assertEquals(2L, first.getSubjectId());
        assertEquals("数学", first.getSubjectName());
        assertEquals(2L, first.getFinishedCount());
        assertEquals(4L, first.getHours());
        assertEquals(0, new BigDecimal("200.00").compareTo(first.getAmount()));
        StudentArchiveVO.SubjectHoursVO second = vo.getSubjectHours().get(1);
        assertEquals("英语", second.getSubjectName());
        assertEquals(1L, second.getFinishedCount());
        assertEquals(2L, second.getHours());
        assertEquals(0, new BigDecimal("100.50").compareTo(second.getAmount()));

        // 近 6 个月趋势：连续 6 个自然月（含当月），无课补 0
        assertEquals(6, vo.getMonthlyTrend().size());
        for (int i = 0; i < 6; i++) {
            YearMonth expectMonth = cur.minusMonths(5 - i);
            StudentArchiveVO.MonthlyTrendVO t = vo.getMonthlyTrend().get(i);
            assertEquals(expectMonth.format(MONTH_FMT), t.getMonth());
            long expectCnt = t.getMonth().equals(curKey) ? 2L : (t.getMonth().equals(twoAgoKey) ? 1L : 0L);
            assertEquals(expectCnt, t.getFinishedCount());
            assertEquals(expectCnt * 2, t.getHours());
        }

        // 学习报告与评价
        assertEquals(2L, vo.getReportCount());
        assertEquals(2, vo.getReports().size());
        assertEquals("报告正文一", vo.getReports().get(0).getContent());
        assertEquals("未知科目", vo.getReports().get(1).getSubjectName());
        assertEquals(2L, vo.getEvaluationCount());
        assertEquals(0, new BigDecimal("4.50").compareTo(vo.getAverageScore()));
        assertEquals(2, vo.getEvaluations().size());
        assertEquals("谢谢", vo.getEvaluations().get(0).getReply());

        verify(userMapper).selectById(STUDENT_ID);
        verify(appointmentMapper).studentArchiveSubjectHours(TUTOR_ID, STUDENT_ID);
        verify(appointmentMapper).studentArchiveMonthlyCounts(TUTOR_ID, STUDENT_ID,
                cur.minusMonths(5).atDay(1), cur.atEndOfMonth());
        verify(appointmentMapper).studentArchiveReports(TUTOR_ID, STUDENT_ID);
        verify(appointmentMapper).studentArchiveEvaluations(TUTOR_ID, STUDENT_ID);
    }

    @Test
    @DisplayName("非本人学生：返回 404 且不查学生姓名/报告/评价等任何明细（不泄露数据）；null 学生 400 不查库")
    void rejectsNonStudentWithoutLeakingData() {
        when(appointmentMapper.myStudentSummary(TUTOR_ID, 99L)).thenReturn(null);

        BizException ex = assertThrows(BizException.class, () -> service.studentArchive(TUTOR_ID, 99L));
        assertEquals(404, ex.getCode());
        assertTrue(ex.getMessage() != null && ex.getMessage().contains("不是您的学生"));
        verify(appointmentMapper).myStudentSummary(TUTOR_ID, 99L);
        verifyNoInteractions(userMapper);
        verify(appointmentMapper, never()).studentArchiveSubjectHours(any(), any());
        verify(appointmentMapper, never()).studentArchiveMonthlyCounts(any(), any(), any(), any());
        verify(appointmentMapper, never()).studentArchiveReports(any(), any());
        verify(appointmentMapper, never()).studentArchiveEvaluations(any(), any());

        AppointmentMapper freshMapper = mock(AppointmentMapper.class);
        OrderServiceImpl fresh = new OrderServiceImpl(
                freshMapper, mock(TutorMapper.class), mock(UserMapper.class), mock(SubjectMapper.class),
                mock(MessageService.class), mock(RescheduleMapper.class),
                mock(StringRedisTemplate.class), new ObjectMapper(),
                mock(CacheEvictor.class), mock(GovernanceService.class), mock(WaitlistService.class),
                mock(com.tutor.platform.service.TutorAvailabilityService.class));
        BizException nullEx = assertThrows(BizException.class, () -> fresh.studentArchive(TUTOR_ID, null));
        assertEquals(400, nullEx.getCode());
        verifyNoInteractions(freshMapper);
    }

    @Test
    @DisplayName("无完成订单/无报告/无评价：返回空结构（课时 0、金额 0.00、趋势 6 个 0、均分 null），不报错")
    void emptyCompletedStudentReturnsEmptyStructures() {
        when(appointmentMapper.myStudentSummary(TUTOR_ID, STUDENT_ID))
                .thenReturn(summary(1, 0, 1, null));
        when(userMapper.selectById(STUDENT_ID)).thenReturn(null);
        when(appointmentMapper.studentArchiveSubjectHours(TUTOR_ID, STUDENT_ID)).thenReturn(null);
        when(appointmentMapper.studentArchiveMonthlyCounts(eq(TUTOR_ID), eq(STUDENT_ID), any(), any())).thenReturn(null);
        when(appointmentMapper.studentArchiveReports(TUTOR_ID, STUDENT_ID)).thenReturn(null);
        when(appointmentMapper.studentArchiveEvaluations(TUTOR_ID, STUDENT_ID)).thenReturn(null);

        StudentArchiveVO vo = service.studentArchive(TUTOR_ID, STUDENT_ID);

        assertEquals(STUDENT_ID, vo.getStudentId());
        assertEquals("未知", vo.getStudentName());
        assertEquals(1L, vo.getOrderCount());
        assertEquals(0L, vo.getFinishedCount());
        assertEquals(1L, vo.getWaitingCount());
        assertNull(vo.getLastDate());
        assertEquals(0L, vo.getFinishedHours());
        assertNotNull(vo.getTotalAmount());
        assertEquals(0, BigDecimal.ZERO.compareTo(vo.getTotalAmount()));
        assertEquals(2, vo.getTotalAmount().scale());
        assertTrue(vo.getSubjectHours().isEmpty());
        assertEquals(6, vo.getMonthlyTrend().size());
        for (StudentArchiveVO.MonthlyTrendVO t : vo.getMonthlyTrend()) {
            assertEquals(0L, t.getFinishedCount());
            assertEquals(0L, t.getHours());
        }
        assertEquals(0L, vo.getReportCount());
        assertTrue(vo.getReports().isEmpty());
        assertEquals(0L, vo.getEvaluationCount());
        assertNull(vo.getAverageScore());
        assertTrue(vo.getEvaluations().isEmpty());
    }

    @Test
    @DisplayName("脏数据容错：跳过 null/0 次数行、缺失科目名回退未知科目、金额 null 归 0、同次数按科目ID升序、评分 null 不计入均分")
    void handlesDirtyRowsAndScoreFallback() {
        when(appointmentMapper.myStudentSummary(TUTOR_ID, STUDENT_ID))
                .thenReturn(summary(3, 3, 0, LocalDate.of(2027, 1, 1)));
        when(userMapper.selectById(STUDENT_ID)).thenReturn(user(STUDENT_ID, "李同学"));
        List<StudentArchiveVO.SubjectHoursVO> subjects = new ArrayList<>(Arrays.asList(
                null,
                subjectRow(2L, "  ", 1L, null),
                subjectRow(5L, "物理", 1L, new BigDecimal("10.00")),
                subjectRow(3L, "化学", 1L, new BigDecimal("20.00")),
                subjectRow(7L, "无效零次数", 0L, new BigDecimal("5.00"))));
        when(appointmentMapper.studentArchiveSubjectHours(TUTOR_ID, STUDENT_ID)).thenReturn(subjects);

        YearMonth cur = YearMonth.from(BookingRules.today());
        String curKey = cur.format(MONTH_FMT);
        List<Map<String, Object>> monthly = new ArrayList<>(Arrays.asList(
                null,
                map("month", null, "finishedCount", 9L),
                map("month", curKey, "finishedCount", null),
                map("month", "2000-01", "finishedCount", 8L)));
        when(appointmentMapper.studentArchiveMonthlyCounts(eq(TUTOR_ID), eq(STUDENT_ID), any(), any()))
                .thenReturn(monthly);

        List<StudentArchiveVO.ReportItemVO> reports = new ArrayList<>(Arrays.asList(
                null,
                StudentArchiveVO.ReportItemVO.builder().id(1L).orderId(1L).subjectName("   ").content("x").build()));
        when(appointmentMapper.studentArchiveReports(TUTOR_ID, STUDENT_ID)).thenReturn(reports);

        List<StudentArchiveVO.EvaluationItemVO> evals = new ArrayList<>(Arrays.asList(
                null,
                StudentArchiveVO.EvaluationItemVO.builder().id(1L).orderId(1L).subjectName(null).score(null).content("无评分脏数据").build(),
                StudentArchiveVO.EvaluationItemVO.builder().id(2L).orderId(2L).subjectName("数学").score(4).content("好").build()));
        when(appointmentMapper.studentArchiveEvaluations(TUTOR_ID, STUDENT_ID)).thenReturn(evals);

        StudentArchiveVO vo = service.studentArchive(TUTOR_ID, STUDENT_ID);

        // 3 个有效科目（同 1 次）：按科目 ID 升序 2→3→5；金额 20+10+0=30.00
        assertEquals(3, vo.getSubjectHours().size());
        assertEquals(2L, vo.getSubjectHours().get(0).getSubjectId());
        assertEquals("未知科目", vo.getSubjectHours().get(0).getSubjectName());
        assertEquals(0, BigDecimal.ZERO.compareTo(vo.getSubjectHours().get(0).getAmount()));
        assertEquals(2L, vo.getSubjectHours().get(0).getHours());
        assertEquals(3L, vo.getSubjectHours().get(1).getSubjectId());
        assertEquals("化学", vo.getSubjectHours().get(1).getSubjectName());
        assertEquals(5L, vo.getSubjectHours().get(2).getSubjectId());
        assertEquals("物理", vo.getSubjectHours().get(2).getSubjectName());
        assertEquals(0, new BigDecimal("30.00").compareTo(vo.getTotalAmount()));

        // 当月 count=null 视为 0；区间外/空月份忽略
        assertEquals(0L, vo.getMonthlyTrend().get(5).getFinishedCount());
        assertEquals(curKey, vo.getMonthlyTrend().get(5).getMonth());

        // 报告 null 行跳过、空白科目回退
        assertEquals(1L, vo.getReportCount());
        assertEquals("未知科目", vo.getReports().get(0).getSubjectName());

        // 评价 null 行跳过、科目回退、null 评分不计入均分：count=2，均分=4.00
        assertEquals(2L, vo.getEvaluationCount());
        assertEquals(0, new BigDecimal("4.00").compareTo(vo.getAverageScore()));
        assertEquals("未知科目", vo.getEvaluations().get(0).getSubjectName());
    }

    @Test
    @DisplayName("聚合字段 null 回退：概览计数缺省 0、科目次数 null 跳过、科目/评价名为 null 或空白回退未知科目")
    void nullFieldsFallbackToZeroAndUnknownSubject() {
        when(appointmentMapper.myStudentSummary(TUTOR_ID, STUDENT_ID))
                .thenReturn(map("student_id", STUDENT_ID, "order_count", null, "finished_count", null,
                        "waiting_count", null, "last_date", null));
        when(userMapper.selectById(STUDENT_ID)).thenReturn(user(STUDENT_ID, "王同学"));
        when(appointmentMapper.studentArchiveSubjectHours(TUTOR_ID, STUDENT_ID)).thenReturn(Arrays.asList(
                subjectRow(2L, "无次数", null, new BigDecimal("9.00")),
                subjectRow(3L, null, 1L, new BigDecimal("5.00"))));
        when(appointmentMapper.studentArchiveMonthlyCounts(eq(TUTOR_ID), eq(STUDENT_ID), any(), any()))
                .thenReturn(new ArrayList<>());
        when(appointmentMapper.studentArchiveReports(TUTOR_ID, STUDENT_ID)).thenReturn(new ArrayList<>());
        when(appointmentMapper.studentArchiveEvaluations(TUTOR_ID, STUDENT_ID)).thenReturn(List.of(
                StudentArchiveVO.EvaluationItemVO.builder()
                        .id(31L).orderId(301L).subjectName("  ").score(5).content("很好").build()));

        StudentArchiveVO vo = service.studentArchive(TUTOR_ID, STUDENT_ID);

        assertEquals(0L, vo.getOrderCount());
        assertEquals(0L, vo.getFinishedCount());
        assertEquals(0L, vo.getWaitingCount());
        assertNull(vo.getLastDate());
        assertEquals(0L, vo.getFinishedHours());
        assertEquals(1, vo.getSubjectHours().size());
        assertEquals("未知科目", vo.getSubjectHours().get(0).getSubjectName());
        assertEquals(0, new BigDecimal("5.00").compareTo(vo.getTotalAmount()));
        assertEquals(1L, vo.getEvaluationCount());
        assertEquals("未知科目", vo.getEvaluations().get(0).getSubjectName());
        assertEquals(0, new BigDecimal("5.00").compareTo(vo.getAverageScore()));
    }
}
