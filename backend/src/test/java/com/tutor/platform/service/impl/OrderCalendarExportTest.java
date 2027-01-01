package com.tutor.platform.service.impl;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.tutor.platform.common.BizException;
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
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 学生课程表导出 .ics 服务单测：月份校验、只导出本人有效状态、排序、UTC 换算、字段回退与转义。
 */
class OrderCalendarExportTest {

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

    @Test
    @DisplayName("月份缺失/格式非法/不存在月份返回 400，且不查数据库")
    void invalidMonthReturns400() {
        for (String bad : new String[]{null, "", "   ", "2026-1", "2026/12", "202612", "2026-13", "2026-00", "abcd-ef"}) {
            BizException ex = assertThrows(BizException.class, () -> service.exportCalendarIcs(4L, bad),
                    "should reject month: " + bad);
            assertEquals(400, ex.getCode());
            assertTrue(ex.getMessage() != null && !ex.getMessage().isBlank());
        }
        verify(appointmentMapper, never()).selectList(any());
        verify(userMapper, never()).selectBatchIds(any());
        verify(subjectMapper, never()).selectBatchIds(any());
    }

    @Test
    @DisplayName("只导出本人 1/2/3 状态订单，跳过无效时段/空ID，按日期与开始时间升序并转 UTC，字段缺失回退")
    void exportsOnlyValidOrdersSortedWithFallbacks() {
        List<AppointmentEntity> orders = new ArrayList<>();
        orders.add(order(11L, 4L, 2L, 3L, 1, "2026-12-10", "14:00-16:00", "NO-11", new BigDecimal("200.00")));
        orders.add(order(12L, 4L, 2L, 3L, 3, "2026-12-10", "09:00-11:00", "NO-12", new BigDecimal("100.50")));
        orders.add(order(13L, 4L, 5L, 9L, 2, "2026-12-01", "19:30-21:00", "NO-13", null));
        orders.add(order(21L, 4L, 2L, 3L, 0, "2026-12-05", "09:00-11:00", "NO-21", new BigDecimal("1")));
        orders.add(order(22L, 4L, 2L, 3L, 4, "2026-12-05", "09:00-11:00", "NO-22", new BigDecimal("1")));
        orders.add(order(23L, 4L, 2L, 3L, 5, "2026-12-05", "09:00-11:00", "NO-23", new BigDecimal("1")));
        orders.add(order(24L, 4L, 2L, 3L, null, "2026-12-05", "09:00-11:00", "NO-24", new BigDecimal("1")));
        orders.add(order(14L, 4L, 2L, 3L, 1, "2026-12-15", "bad-slot", "NO-14", new BigDecimal("1")));
        orders.add(order(null, 4L, 2L, 3L, 1, "2026-12-16", "09:00-10:00", "NO-15", new BigDecimal("1")));
        orders.add(order(15L, 4L, 99L, 77L, 3, "2026-12-20", "10:00-12:00", null, null));
        orders.add(order(16L, 4L, 6L, 8L, 1, "2026-12-21", "08:00-09:00", "NO-16", new BigDecimal("0")));
        when(appointmentMapper.selectList(any())).thenReturn(orders);

        UserEntity tutor2 = user(2L, "王老师", "tutor01");
        UserEntity tutor5 = user(5L, null, "t5");
        UserEntity tutor6 = user(6L, "  ", "  ");
        when(userMapper.selectBatchIds(any())).thenReturn(List.of(tutor2, tutor5, tutor6));
        SubjectEntity subject3 = subject(3L, "数学");
        SubjectEntity subject9 = subject(9L, null);
        SubjectEntity subject8 = subject(8L, "  ");
        when(subjectMapper.selectBatchIds(any())).thenReturn(List.of(subject3, subject9, subject8));

        String ics = service.exportCalendarIcs(4L, "2026-12");

        // 只查当前学生、该自然月、状态 1/2/3
        ArgumentCaptor<Wrapper<AppointmentEntity>> captor = ArgumentCaptor.forClass(Wrapper.class);
        verify(appointmentMapper, times(1)).selectList(captor.capture());
        LambdaQueryWrapper<AppointmentEntity> qw = (LambdaQueryWrapper<AppointmentEntity>) captor.getValue();
        // MyBatis-Plus 参数值在生成 SQL 片段时才写入 paramNameValuePairs，需先触发 getSqlSegment()
        String sql = qw.getSqlSegment();
        assertTrue(sql.contains("student_id") && sql.contains("appoint_date") && sql.contains("status"), sql);
        Collection<Object> params = qw.getParamNameValuePairs().values();
        String rawParams = params.toString();
        assertTrue(params.contains(4L), rawParams);
        assertTrue(params.contains(LocalDate.of(2026, 12, 1)), rawParams);
        assertTrue(params.contains(LocalDate.of(2026, 12, 31)), rawParams);
        assertTrue(params.contains(1) && params.contains(2) && params.contains(3), rawParams);

        // 批量回填各一次，避免 N+1
        verify(userMapper, times(1)).selectBatchIds(any());
        verify(subjectMapper, times(1)).selectBatchIds(any());

        assertEquals(5, countOccurrences(ics, "BEGIN:VEVENT\r\n"));
        assertEquals(5, countOccurrences(ics, "END:VEVENT\r\n"));
        assertCrlfOnly(ics);
        assertFalse(ics.contains("NO-21"));
        assertFalse(ics.contains("NO-14"));
        assertFalse(ics.contains("tutor-order-null"));

        // 排序：12-01 19:30 → 12-10 09:00 → 12-10 14:00 → 12-20 10:00 → 12-21 08:00
        int i13 = ics.indexOf("UID:tutor-order-13@tutor-platform");
        int i12 = ics.indexOf("UID:tutor-order-12@tutor-platform");
        int i11 = ics.indexOf("UID:tutor-order-11@tutor-platform");
        int i15 = ics.indexOf("UID:tutor-order-15@tutor-platform");
        int i16 = ics.indexOf("UID:tutor-order-16@tutor-platform");
        assertTrue(i13 >= 0 && i13 < i12 && i12 < i11 && i11 < i15 && i15 < i16,
                "events should be sorted by date and start time");

        // UTC 时间换算（上海 +08:00）
        String ev13 = eventBlock(ics, "tutor-order-13@tutor-platform");
        assertTrue(ev13.contains("DTSTART:20261201T113000Z\r\n"));
        assertTrue(ev13.contains("DTEND:20261201T130000Z\r\n"));
        assertTrue(ev13.contains("SUMMARY:家教课程：未知科目 · t5\r\n"));
        assertTrue(ev13.contains("DESCRIPTION:订单号：NO-13\\n状态：授课中\\n时间：2026-12-01 19:30-21:00\r\n"));
        assertFalse(ev13.contains("金额"));

        String ev12 = eventBlock(ics, "tutor-order-12@tutor-platform");
        assertTrue(ev12.contains("DTSTART:20261210T010000Z\r\n"));
        assertTrue(ev12.contains("DTEND:20261210T030000Z\r\n"));
        assertTrue(ev12.contains("SUMMARY:家教课程：数学 · 王老师\r\n"));
        assertTrue(ev12.contains("DESCRIPTION:订单号：NO-12\\n状态：已完成\\n时间：2026-12-10 09:00-11:00\\n金额：¥100.50\r\n"));

        String ev11 = eventBlock(ics, "tutor-order-11@tutor-platform");
        assertTrue(ev11.contains("DTSTART:20261210T060000Z\r\n"));
        assertTrue(ev11.contains("DTEND:20261210T080000Z\r\n"));
        assertTrue(ev11.contains("状态：已预约"));
        assertTrue(ev11.contains("金额：¥200.00"));

        String ev15 = eventBlock(ics, "tutor-order-15@tutor-platform");
        assertTrue(ev15.contains("SUMMARY:家教课程：未知科目 · 老师\r\n"));
        assertTrue(ev15.contains("DESCRIPTION:订单号：-\\n状态：已完成\\n时间：2026-12-20 10:00-12:00\r\n"));

        String ev16 = eventBlock(ics, "tutor-order-16@tutor-platform");
        assertTrue(ev16.contains("SUMMARY:家教课程：未知科目 · 老师\r\n"));
        assertTrue(ev16.contains("状态：已预约"));
        assertTrue(ev16.contains("金额：¥0.00"));

        // 重复导出 UID 稳定且不重复
        String ics2 = service.exportCalendarIcs(4L, "2026-12");
        assertEquals(5, countOccurrences(ics2, "BEGIN:VEVENT\r\n"));
        for (long id : new long[]{11L, 12L, 13L, 15L, 16L}) {
            assertEquals(1, countOccurrences(ics2, "UID:tutor-order-" + id + "@tutor-platform\r\n"));
        }
    }

    @Test
    @DisplayName("无订单或查询返回 null 时返回合法空日历且不批量查询")
    void emptyOrdersReturnEmptyCalendar() {
        when(appointmentMapper.selectList(any())).thenReturn(List.of());
        String ics = service.exportCalendarIcs(4L, "2026-12");
        assertEquals("BEGIN:VCALENDAR\r\nVERSION:2.0\r\nPRODID:-//TutorPlatform//Course Calendar//CN\r\n"
                + "CALSCALE:GREGORIAN\r\nEND:VCALENDAR\r\n", ics);
        verify(userMapper, never()).selectBatchIds(any());
        verify(subjectMapper, never()).selectBatchIds(any());

        when(appointmentMapper.selectList(any())).thenReturn(null);
        assertEquals(ics, service.exportCalendarIcs(4L, "2026-12"));
    }

    @Test
    @DisplayName("用户可控文本（逗号/分号/反斜杠/换行）按 RFC 5545 转义，长行折行不超过 75 字节")
    void escapesSpecialCharactersAndFoldsLongLines() {
        AppointmentEntity o = order(31L, 4L, 7L, 3L, 1, "2026-12-26", "09:00-11:00",
                "NO;1,2\\3", new BigDecimal("88.8"));
        when(appointmentMapper.selectList(any())).thenReturn(List.of(o));
        when(userMapper.selectBatchIds(any())).thenReturn(List.of(user(7L, "王,老师;\\A\nB" + "很长".repeat(20), "t7")));
        when(subjectMapper.selectBatchIds(any())).thenReturn(List.of(subject(3L, "数学,进阶")));

        String ics = service.exportCalendarIcs(4L, "2026-12");
        assertCrlfOnly(ics);
        for (String physical : ics.split("\r\n")) {
            assertTrue(physical.getBytes(StandardCharsets.UTF_8).length <= 75, "too long: " + physical);
        }
        String unfolded = ics.replace("\r\n ", "");
        assertTrue(unfolded.contains("SUMMARY:家教课程：数学\\,进阶 · 王\\,老师\\;\\\\A\\nB" + "很长".repeat(20) + "\r\n"));
        assertTrue(unfolded.contains("DESCRIPTION:订单号：NO\\;1\\,2\\\\3\\n状态：已预约\\n时间：2026-12-26 09:00-11:00\\n金额：¥88.80\r\n"));
    }

    private String eventBlock(String ics, String uid) {
        int start = ics.indexOf("BEGIN:VEVENT\r\nUID:" + uid);
        assertTrue(start >= 0, "event not found: " + uid);
        int end = ics.indexOf("END:VEVENT\r\n", start);
        // 长行按 RFC 5545 折行（CRLF+空格），展开后再断言逻辑行内容
        return ics.substring(start, end).replace("\r\n ", "");
    }

    private void assertCrlfOnly(String ics) {
        assertTrue(ics.endsWith("\r\n"));
        for (int i = 0; i < ics.length(); i++) {
            if (ics.charAt(i) == '\n') {
                assertTrue(i > 0 && ics.charAt(i - 1) == '\r', "bare LF at " + i);
            }
            if (ics.charAt(i) == '\r') {
                assertTrue(i + 1 < ics.length() && ics.charAt(i + 1) == '\n', "bare CR at " + i);
            }
        }
    }

    private int countOccurrences(String text, String sub) {
        int count = 0;
        int idx = 0;
        while ((idx = text.indexOf(sub, idx)) >= 0) {
            count++;
            idx += sub.length();
        }
        return count;
    }

    private AppointmentEntity order(Long id, Long studentId, Long tutorId, Long subjectId,
                                    Integer status, String date, String slot, String orderNo, BigDecimal price) {
        AppointmentEntity o = new AppointmentEntity();
        o.setId(id);
        o.setStudentId(studentId);
        o.setTutorId(tutorId);
        o.setSubjectId(subjectId);
        o.setStatus(status);
        o.setAppointDate(LocalDate.parse(date));
        o.setTimeSlot(slot);
        o.setOrderNo(orderNo);
        o.setTotalPrice(price);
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
