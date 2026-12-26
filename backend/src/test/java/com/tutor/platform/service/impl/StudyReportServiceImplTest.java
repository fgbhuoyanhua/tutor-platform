package com.tutor.platform.service.impl;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.tutor.platform.common.PageResult;
import com.tutor.platform.entity.AppointmentEntity;
import com.tutor.platform.entity.StudyReportEntity;
import com.tutor.platform.entity.SubjectEntity;
import com.tutor.platform.entity.UserEntity;
import com.tutor.platform.mapper.AppointmentMapper;
import com.tutor.platform.mapper.StudyReportMapper;
import com.tutor.platform.mapper.SubjectMapper;
import com.tutor.platform.mapper.UserMapper;
import com.tutor.platform.vo.StudyReportSummaryVO;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 学生学习报告汇总：仅本人、排序、分页收敛、批量回填避免 N+1、缺失关联优雅降级。
 */
class StudyReportServiceImplTest {

    private StudyReportMapper reportMapper;
    private AppointmentMapper appointmentMapper;
    private UserMapper userMapper;
    private SubjectMapper subjectMapper;
    private StudyReportServiceImpl service;

    @BeforeAll
    static void initLambdaCache() {
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), ""), StudyReportEntity.class);
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), ""), AppointmentEntity.class);
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), ""), UserEntity.class);
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), ""), SubjectEntity.class);
    }

    @BeforeEach
    void setUp() {
        reportMapper = mock(StudyReportMapper.class);
        appointmentMapper = mock(AppointmentMapper.class);
        userMapper = mock(UserMapper.class);
        subjectMapper = mock(SubjectMapper.class);
        service = new StudyReportServiceImpl(reportMapper, appointmentMapper, userMapper, subjectMapper);
    }

    @Test
    @DisplayName("mine：仅查当前学生、按更新时间回退创建时间倒序，批量回填订单/老师/科目并优雅降级")
    void mineMapsFieldsWithFallbacksAndBatches() {
        LocalDateTime t1 = LocalDateTime.of(2026, 12, 1, 10, 0);
        LocalDateTime t2 = LocalDateTime.of(2026, 12, 2, 10, 0);
        LocalDateTime t3 = LocalDateTime.of(2026, 12, 3, 10, 0);
        List<StudyReportEntity> records = new ArrayList<>();
        records.add(report(101L, 11L, 4L, 2L, "报告1", t1, t3));
        records.add(report(102L, 12L, 4L, 3L, "报告2", t2, null));
        records.add(report(103L, 999L, 4L, 5L, "报告3", t1, t2));
        records.add(report(104L, null, 4L, null, "报告4", t1, null));
        records.add(report(105L, 13L, 4L, 77L, "报告5", t1, t1));
        Page<StudyReportEntity> page = new Page<>(1, 10, 25);
        page.setRecords(records);
        doReturn(page).when(reportMapper).selectPage(any(Page.class), any(Wrapper.class));

        AppointmentEntity o11 = order(11L, 2L, 3L, "NO-11", "2026-12-01", "09:00-11:00", 3);
        AppointmentEntity o12 = order(12L, 3L, 4L, "NO-12", "2026-12-02", "14:00-16:00", 3);
        AppointmentEntity o13 = order(13L, null, null, "NO-13", "2026-12-03", "19:00-21:00", 2);
        when(appointmentMapper.selectBatchIds(any())).thenReturn(List.of(o11, o12, o13));

        UserEntity u2 = user(2L, "王老师", "t2");
        UserEntity u3 = user(3L, null, "t3");
        UserEntity u5 = user(5L, "  ", "  ");
        when(userMapper.selectBatchIds(any())).thenReturn(List.of(u2, u3, u5));
        SubjectEntity s3 = subject(3L, "数学");
        SubjectEntity s4 = subject(4L, "  ");
        when(subjectMapper.selectBatchIds(any())).thenReturn(List.of(s3, s4));

        PageResult<StudyReportSummaryVO> res = service.mine(4L, 1L, 10L);

        // 查询条件：仅当前学生 + 稳定排序（update_time 为空回退 create_time）
        ArgumentCaptor<Wrapper<StudyReportEntity>> captor = ArgumentCaptor.forClass(Wrapper.class);
        verify(reportMapper, times(1)).selectPage(any(Page.class), captor.capture());
        LambdaQueryWrapper<StudyReportEntity> qw = (LambdaQueryWrapper<StudyReportEntity>) captor.getValue();
        String sql = qw.getSqlSegment();
        assertTrue(sql.contains("student_id"), sql);
        assertTrue(sql.contains("COALESCE(update_time, create_time) DESC, id DESC"), sql);
        Collection<Object> params = qw.getParamNameValuePairs().values();
        assertTrue(params.contains(4L), params.toString());

        // 批量回填各一次，避免 N+1
        verify(appointmentMapper, times(1)).selectBatchIds(any());
        verify(userMapper, times(1)).selectBatchIds(any());
        verify(subjectMapper, times(1)).selectBatchIds(any());

        assertEquals(25L, res.getTotal());
        assertEquals(1L, res.getPage());
        assertEquals(10L, res.getSize());
        assertEquals(5, res.getRecords().size());

        StudyReportSummaryVO v1 = res.getRecords().get(0);
        assertEquals(101L, v1.getId());
        assertEquals(11L, v1.getOrderId());
        assertEquals("NO-11", v1.getOrderNo());
        assertEquals(2L, v1.getTutorId());
        assertEquals("王老师", v1.getTutorName());
        assertEquals(3L, v1.getSubjectId());
        assertEquals("数学", v1.getSubjectName());
        assertEquals(LocalDate.of(2026, 12, 1), v1.getAppointDate());
        assertEquals("09:00-11:00", v1.getTimeSlot());
        assertEquals(3, v1.getStatus());
        assertEquals("报告1", v1.getContent());
        assertEquals(t1, v1.getCreateTime());
        assertEquals(t3, v1.getUpdateTime());

        StudyReportSummaryVO v2 = res.getRecords().get(1);
        assertEquals("NO-12", v2.getOrderNo());
        assertEquals(3L, v2.getTutorId());
        assertEquals("t3", v2.getTutorName());
        assertEquals(4L, v2.getSubjectId());
        assertEquals("未知科目", v2.getSubjectName());
        assertNull(v2.getUpdateTime());

        // 订单缺失：orderNo/appointDate/timeSlot/status 为 null，老师回退报告 teacherId，科目回退未知科目
        StudyReportSummaryVO v3 = res.getRecords().get(2);
        assertEquals(999L, v3.getOrderId());
        assertNull(v3.getOrderNo());
        assertEquals(5L, v3.getTutorId());
        assertEquals("老师", v3.getTutorName());
        assertNull(v3.getSubjectId());
        assertEquals("未知科目", v3.getSubjectName());
        assertNull(v3.getAppointDate());
        assertNull(v3.getTimeSlot());
        assertNull(v3.getStatus());
        assertEquals("报告3", v3.getContent());

        // 订单与老师 ID 均缺失
        StudyReportSummaryVO v4 = res.getRecords().get(3);
        assertNull(v4.getOrderId());
        assertNull(v4.getOrderNo());
        assertNull(v4.getTutorId());
        assertEquals("老师", v4.getTutorName());
        assertNull(v4.getSubjectId());
        assertEquals("未知科目", v4.getSubjectName());

        // 订单存在但 tutorId 为空 → 回退报告 teacherId；用户不存在 → 老师
        StudyReportSummaryVO v5 = res.getRecords().get(4);
        assertEquals(13L, v5.getOrderId());
        assertEquals("NO-13", v5.getOrderNo());
        assertEquals(77L, v5.getTutorId());
        assertEquals("老师", v5.getTutorName());
        assertNull(v5.getSubjectId());
        assertEquals("未知科目", v5.getSubjectName());
        assertEquals(2, v5.getStatus());
    }

    @Test
    @DisplayName("mine：页码/页大小收敛（0→1/10，负数→1，超上限→200）")
    void mineNormalizesPageAndSize() {
        Page<StudyReportEntity> page = new Page<>(1, 10, 0);
        page.setRecords(new ArrayList<>());
        doReturn(page).when(reportMapper).selectPage(any(Page.class), any(Wrapper.class));

        PageResult<StudyReportSummaryVO> r1 = service.mine(4L, 0L, 0L);
        assertEquals(1L, r1.getPage());
        assertEquals(10L, r1.getSize());
        assertEquals(0L, r1.getTotal());
        assertTrue(r1.getRecords().isEmpty());

        PageResult<StudyReportSummaryVO> r2 = service.mine(4L, -3L, 999L);
        assertEquals(1L, r2.getPage());
        assertEquals(200L, r2.getSize());

        ArgumentCaptor<Page> pageCaptor = ArgumentCaptor.forClass(Page.class);
        verify(reportMapper, times(2)).selectPage(pageCaptor.capture(), any(Wrapper.class));
        assertEquals(1L, pageCaptor.getAllValues().get(0).getCurrent());
        assertEquals(10L, pageCaptor.getAllValues().get(0).getSize());
        assertEquals(1L, pageCaptor.getAllValues().get(1).getCurrent());
        assertEquals(200L, pageCaptor.getAllValues().get(1).getSize());

        // 空结果不批量查询订单/用户/科目
        verify(appointmentMapper, never()).selectBatchIds(any());
        verify(userMapper, never()).selectBatchIds(any());
        verify(subjectMapper, never()).selectBatchIds(any());
    }

    @Test
    @DisplayName("mine：分页结果或 records 为 null 时降级为空列表，不抛异常")
    void mineToleratesNullPageAndNullRecords() {
        doReturn(null).when(reportMapper).selectPage(any(Page.class), any(Wrapper.class));
        PageResult<StudyReportSummaryVO> r1 = service.mine(4L, 1L, 10L);
        assertEquals(0L, r1.getTotal());
        assertNotNull(r1.getRecords());
        assertTrue(r1.getRecords().isEmpty());

        Page<StudyReportEntity> page = new Page<>(1, 10, 0);
        page.setRecords(null);
        doReturn(page).when(reportMapper).selectPage(any(Page.class), any(Wrapper.class));
        PageResult<StudyReportSummaryVO> r2 = service.mine(4L, 1L, 10L);
        assertEquals(0L, r2.getTotal());
        assertTrue(r2.getRecords().isEmpty());
    }

    private StudyReportEntity report(Long id, Long orderId, Long studentId, Long teacherId,
                                     String content, LocalDateTime createTime, LocalDateTime updateTime) {
        StudyReportEntity r = new StudyReportEntity();
        r.setId(id);
        r.setOrderId(orderId);
        r.setStudentId(studentId);
        r.setTeacherId(teacherId);
        r.setContent(content);
        r.setCreateTime(createTime);
        r.setUpdateTime(updateTime);
        return r;
    }

    private AppointmentEntity order(Long id, Long tutorId, Long subjectId, String orderNo,
                                    String date, String slot, Integer status) {
        AppointmentEntity o = new AppointmentEntity();
        o.setId(id);
        o.setTutorId(tutorId);
        o.setSubjectId(subjectId);
        o.setOrderNo(orderNo);
        o.setAppointDate(LocalDate.parse(date));
        o.setTimeSlot(slot);
        o.setStatus(status);
        return o;
    }

    private UserEntity user(Long id, String realName, String username) {
        UserEntity u = new UserEntity();
        u.setId(id);
        u.setRealName(realName);
        u.setUsername(username);
        return u;
    }

    private SubjectEntity subject(Long id, String name) {
        SubjectEntity s = new SubjectEntity();
        s.setId(id);
        s.setName(name);
        return s;
    }
}
