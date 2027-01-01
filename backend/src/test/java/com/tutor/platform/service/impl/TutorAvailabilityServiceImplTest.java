package com.tutor.platform.service.impl;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.tutor.platform.common.BizException;
import com.tutor.platform.common.BookingRules;
import com.tutor.platform.common.UserContext;
import com.tutor.platform.dto.TutorAvailabilityBatchExceptionDTO;
import com.tutor.platform.dto.TutorAvailabilityExceptionDTO;
import com.tutor.platform.dto.TutorAvailabilitySaveDTO;
import com.tutor.platform.entity.AppointmentEntity;
import com.tutor.platform.entity.TutorAvailabilityRuleEntity;
import com.tutor.platform.entity.TutorScheduleExceptionEntity;
import com.tutor.platform.entity.UserEntity;
import com.tutor.platform.entity.WaitlistEntity;
import com.tutor.platform.mapper.AppointmentMapper;
import com.tutor.platform.mapper.TutorAvailabilityRuleMapper;
import com.tutor.platform.mapper.TutorScheduleExceptionMapper;
import com.tutor.platform.mapper.UserMapper;
import com.tutor.platform.mapper.WaitlistMapper;
import com.tutor.platform.service.MessageService;
import com.tutor.platform.vo.TutorAvailabilityVO;
import com.tutor.platform.vo.TutorSlotVO;
import com.tutor.platform.vo.TutorUpcomingActiveOrderVO;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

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
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * 教师可授课时间管理（一期）Service 纯 Mockito 单测：
 * 默认/已配置/例外优先级、保存校验与事务替换、upsert、删除404、公开区间、isAvailable 纯方法。
 */
@ExtendWith(MockitoExtension.class)
@SuppressWarnings({"unchecked", "rawtypes"})
class TutorAvailabilityServiceImplTest {

    private static final Long TUTOR_ID = 2L;
    private static final String S1 = "09:00-11:00";
    private static final String S2 = "13:00-15:00";
    private static final String S3 = "16:00-18:00";
    private static final String S4 = "19:00-21:00";

    @Mock
    private TutorAvailabilityRuleMapper ruleMapper;
    @Mock
    private TutorScheduleExceptionMapper exceptionMapper;
    @Mock
    private UserMapper userMapper;
    @Mock
    private AppointmentMapper appointmentMapper;
    @Mock
    private WaitlistMapper waitlistMapper;
    @Mock
    private MessageService messageService;

    private TutorAvailabilityServiceImpl service;

    @BeforeAll
    static void initTableInfo() {
        MapperBuilderAssistant assistant = new MapperBuilderAssistant(new MybatisConfiguration(), "");
        TableInfoHelper.initTableInfo(assistant, TutorAvailabilityRuleEntity.class);
        TableInfoHelper.initTableInfo(assistant, TutorScheduleExceptionEntity.class);
        TableInfoHelper.initTableInfo(assistant, AppointmentEntity.class);
    }

    @BeforeEach
    void setUp() {
        service = new TutorAvailabilityServiceImpl(ruleMapper, exceptionMapper, userMapper,
                appointmentMapper, waitlistMapper, messageService);
    }

    // ------------------------------------------------------------------
    // helpers
    // ------------------------------------------------------------------
    private List<TutorAvailabilitySaveDTO.RuleItem> validItems(boolean enabled) {
        List<TutorAvailabilitySaveDTO.RuleItem> items = new ArrayList<>();
        for (int wd = 1; wd <= 7; wd++) {
            for (String slot : BookingRules.TIME_SLOTS) {
                TutorAvailabilitySaveDTO.RuleItem item = new TutorAvailabilitySaveDTO.RuleItem();
                item.setWeekday(wd);
                item.setTimeSlot(slot);
                item.setEnabled(enabled);
                items.add(item);
            }
        }
        return items;
    }

    private TutorAvailabilitySaveDTO dto(List<TutorAvailabilitySaveDTO.RuleItem> items) {
        TutorAvailabilitySaveDTO dto = new TutorAvailabilitySaveDTO();
        dto.setRules(items);
        return dto;
    }

    private List<TutorAvailabilityRuleEntity> ruleRows(boolean enabled) {
        List<TutorAvailabilityRuleEntity> rows = new ArrayList<>();
        for (int wd = 1; wd <= 7; wd++) {
            for (String slot : BookingRules.TIME_SLOTS) {
                TutorAvailabilityRuleEntity e = new TutorAvailabilityRuleEntity();
                e.setId((long) (wd * 10 + BookingRules.TIME_SLOTS.indexOf(slot)));
                e.setTutorId(TUTOR_ID);
                e.setWeekday(wd);
                e.setTimeSlot(slot);
                e.setEnabled(enabled);
                rows.add(e);
            }
        }
        return rows;
    }

    private void stubBuildVOResult(List<TutorAvailabilityRuleEntity> rules, List<TutorScheduleExceptionEntity> exceptions,
                                   List<TutorUpcomingActiveOrderVO> upcoming) {
        when(ruleMapper.selectList(any())).thenReturn(rules);
        when(exceptionMapper.selectList(any())).thenReturn(exceptions);
        when(exceptionMapper.countUpcomingActiveOrders(anyLong(), any(), any())).thenReturn(upcoming);
    }

    private void stubEmptyBuildVO() {
        stubBuildVOResult(new ArrayList<>(), new ArrayList<>(), new ArrayList<>());
    }

    private TutorAvailabilityExceptionDTO exceptionDto(String date, String slot, Boolean available, String note) {
        TutorAvailabilityExceptionDTO dto = new TutorAvailabilityExceptionDTO();
        dto.setDate(date);
        dto.setTimeSlot(slot);
        dto.setAvailable(available);
        dto.setNote(note);
        return dto;
    }

    private TutorAvailabilityBatchExceptionDTO batchDto(String start, String end, List<String> slots,
                                                        Boolean available, String note) {
        TutorAvailabilityBatchExceptionDTO dto = new TutorAvailabilityBatchExceptionDTO();
        dto.setStartDate(start);
        dto.setEndDate(end);
        dto.setTimeSlots(slots);
        dto.setAvailable(available);
        dto.setNote(note);
        return dto;
    }

    private TutorScheduleExceptionEntity exceptionEntity(Long id, LocalDate date, String slot, Boolean available, String note) {
        TutorScheduleExceptionEntity e = new TutorScheduleExceptionEntity();
        e.setId(id);
        e.setTutorId(TUTOR_ID);
        e.setExceptionDate(date);
        e.setTimeSlot(slot);
        e.setAvailable(available);
        e.setNote(note);
        return e;
    }

    private AppointmentEntity order(Long id, Long studentId, String orderNo, Integer status) {
        AppointmentEntity o = new AppointmentEntity();
        o.setId(id);
        o.setStudentId(studentId);
        o.setTutorId(TUTOR_ID);
        o.setOrderNo(orderNo);
        o.setStatus(status);
        return o;
    }

    private WaitlistEntity waitlistRow(Long id, Long studentId, Integer status) {
        WaitlistEntity w = new WaitlistEntity();
        w.setId(id);
        w.setStudentId(studentId);
        w.setTutorId(TUTOR_ID);
        w.setStatus(status);
        return w;
    }

    private UserEntity user(Long id, Integer role) {
        UserEntity u = new UserEntity();
        u.setId(id);
        u.setRole(role);
        return u;
    }

    private void assertBiz(int code, String message, Runnable action) {
        BizException e = assertThrows(BizException.class, action::run);
        assertEquals(code, e.getCode());
        if (message != null) {
            assertEquals(message, e.getMessage());
        }
    }

    // ------------------------------------------------------------------
    // getMyAvailability
    // ------------------------------------------------------------------
    @Test
    @DisplayName("GET 未配置模板：templateConfigured=false，恒返回28条默认全true且顺序固定")
    void getMyAvailabilityDefaultAllTrue() {
        stubEmptyBuildVO();

        TutorAvailabilityVO vo = service.getMyAvailability(TUTOR_ID);

        assertFalse(vo.getTemplateConfigured());
        assertEquals(28, vo.getRules().size());
        assertTrue(vo.getRules().stream().allMatch(r -> Boolean.TRUE.equals(r.getEnabled())));
        assertEquals(1, vo.getRules().get(0).getWeekday());
        assertEquals(S1, vo.getRules().get(0).getTimeSlot());
        assertEquals(7, vo.getRules().get(27).getWeekday());
        assertEquals(S4, vo.getRules().get(27).getTimeSlot());
        assertTrue(vo.getExceptions().isEmpty());
        assertTrue(vo.getUpcomingActiveOrders().isEmpty());
    }

    @Test
    @DisplayName("GET 已配置模板+例外+订单计数：排序正确、全false保持configured、脏行/null列表安全")
    void getMyAvailabilityConfiguredWithExceptionsAndUpcoming() {
        List<TutorAvailabilityRuleEntity> rows = ruleRows(false);
        rows.get(0).setEnabled(true); // weekday1 + 09:00-11:00 唯一开启
        rows.add(null); // 脏行
        TutorAvailabilityRuleEntity dirty = new TutorAvailabilityRuleEntity();
        dirty.setWeekday(null);
        dirty.setTimeSlot(S1);
        rows.add(dirty);
        TutorAvailabilityRuleEntity dirty2 = new TutorAvailabilityRuleEntity();
        dirty2.setWeekday(1);
        dirty2.setTimeSlot(null);
        rows.add(dirty2);

        LocalDate today = BookingRules.today();
        List<TutorScheduleExceptionEntity> exRows = new ArrayList<>();
        exRows.add(exceptionEntity(12L, today.plusDays(2), S3, false, "出差"));
        exRows.add(exceptionEntity(11L, today, S4, true, null));
        exRows.add(null);
        TutorScheduleExceptionEntity dirtyEx = new TutorScheduleExceptionEntity();
        dirtyEx.setExceptionDate(null);
        dirtyEx.setTimeSlot(S1);
        exRows.add(dirtyEx);
        TutorScheduleExceptionEntity unknownSlot = exceptionEntity(13L, today.plusDays(1), "00:00-01:00", false, "x");
        exRows.add(unknownSlot);

        List<TutorUpcomingActiveOrderVO> upcoming = new ArrayList<>();
        upcoming.add(TutorUpcomingActiveOrderVO.builder().date(today.plusDays(1)).timeSlot(S2).count(2).build());
        upcoming.add(TutorUpcomingActiveOrderVO.builder().date(today).timeSlot(S1).count(1).build());
        upcoming.add(TutorUpcomingActiveOrderVO.builder().date(today).timeSlot("00:00-01:00").count(3).build());
        stubBuildVOResult(rows, exRows, upcoming);

        TutorAvailabilityVO vo = service.getMyAvailability(TUTOR_ID);

        assertTrue(vo.getTemplateConfigured());
        assertEquals(28, vo.getRules().size());
        assertTrue(vo.getRules().get(0).getEnabled());
        assertFalse(vo.getRules().get(1).getEnabled());
        assertFalse(vo.getRules().get(27).getEnabled());
        // 例外排序：today(S4) -> today+1(未知时段排最后) -> today+2(S3)
        assertEquals(3, vo.getExceptions().size());
        assertEquals(today, vo.getExceptions().get(0).getDate());
        assertEquals(S4, vo.getExceptions().get(0).getTimeSlot());
        assertNull(vo.getExceptions().get(0).getNote());
        assertEquals(today.plusDays(2), vo.getExceptions().get(2).getDate());
        assertEquals(12L, vo.getExceptions().get(2).getId());
        // 订单计数排序：today(S1) -> today(未知时段排最后) -> today+1(S2)
        assertEquals(3, vo.getUpcomingActiveOrders().size());
        assertEquals(today, vo.getUpcomingActiveOrders().get(0).getDate());
        assertEquals(S1, vo.getUpcomingActiveOrders().get(0).getTimeSlot());
        assertEquals(1, vo.getUpcomingActiveOrders().get(0).getCount());
        assertEquals(today, vo.getUpcomingActiveOrders().get(1).getDate());
        assertEquals("00:00-01:00", vo.getUpcomingActiveOrders().get(1).getTimeSlot());
        assertEquals(today.plusDays(1), vo.getUpcomingActiveOrders().get(2).getDate());
        assertEquals(S2, vo.getUpcomingActiveOrders().get(2).getTimeSlot());
        assertEquals(2, vo.getUpcomingActiveOrders().get(2).getCount());
    }

    @Test
    @DisplayName("GET 列表返回 null 时安全降级：默认28条全true、exceptions/upcoming为空")
    void getMyAvailabilityNullListsFallback() {
        stubBuildVOResult(null, null, null);

        TutorAvailabilityVO vo = service.getMyAvailability(TUTOR_ID);

        assertFalse(vo.getTemplateConfigured());
        assertEquals(28, vo.getRules().size());
        assertTrue(vo.getExceptions().isEmpty());
        assertTrue(vo.getUpcomingActiveOrders().isEmpty());
    }

    @Test
    @DisplayName("GET 脏数据防御：例外/订单计数中的 null 元素、null 日期、null 时段安全过滤")
    void getMyAvailabilityDirtyRowsFiltered() {
        LocalDate today = BookingRules.today();
        List<TutorScheduleExceptionEntity> exRows = new ArrayList<>();
        exRows.add(exceptionEntity(21L, today, null, false, "空时段"));
        exRows.add(null);
        exRows.add(exceptionEntity(22L, null, S1, false, "空日期"));
        List<TutorUpcomingActiveOrderVO> upcoming = new ArrayList<>();
        upcoming.add(null);
        upcoming.add(TutorUpcomingActiveOrderVO.builder().date(null).timeSlot(S1).count(9).build());
        upcoming.add(TutorUpcomingActiveOrderVO.builder().date(today).timeSlot(S2).count(4).build());
        stubBuildVOResult(new ArrayList<>(), exRows, upcoming);

        TutorAvailabilityVO vo = service.getMyAvailability(TUTOR_ID);

        // 例外仅保留 date 非空的行（timeSlot=null 的脏行也安全保留且不抛异常）
        assertEquals(1, vo.getExceptions().size());
        assertNull(vo.getExceptions().get(0).getTimeSlot());
        assertEquals(21L, vo.getExceptions().get(0).getId());
        // 订单计数过滤 null 元素与 null 日期，仅剩有效一条
        assertEquals(1, vo.getUpcomingActiveOrders().size());
        assertEquals(today, vo.getUpcomingActiveOrders().get(0).getDate());
        assertEquals(4, vo.getUpcomingActiveOrders().get(0).getCount());
    }

    // ------------------------------------------------------------------
    // saveMyAvailability
    // ------------------------------------------------------------------
    @Test
    @DisplayName("保存模板：成功先删该老师旧模板再插入28条并返回最新VO")
    void saveMyAvailabilityReplacesAllRows() {
        List<TutorAvailabilityRuleEntity> saved = ruleRows(false);
        saved.get(0).setEnabled(true);
        saved.get(1).setEnabled(true);
        stubBuildVOResult(saved, new ArrayList<>(), new ArrayList<>());

        TutorAvailabilityVO vo = service.saveMyAvailability(TUTOR_ID, dto(validItems(false)));

        verify(ruleMapper).delete(any(LambdaQueryWrapper.class));
        ArgumentCaptor<TutorAvailabilityRuleEntity> captor = ArgumentCaptor.forClass(TutorAvailabilityRuleEntity.class);
        verify(ruleMapper, times(28)).insert(captor.capture());
        List<TutorAvailabilityRuleEntity> inserted = captor.getAllValues();
        assertEquals(28, inserted.size());
        assertEquals(TUTOR_ID, inserted.get(0).getTutorId());
        assertTrue(inserted.stream().allMatch(e -> Boolean.FALSE.equals(e.getEnabled())));
        assertTrue(vo.getTemplateConfigured());
        assertEquals(28, vo.getRules().size());
    }

    @Test
    @DisplayName("保存模板校验：null/非28条/空项/weekday非法/时段非法/enabled为空/重复组合 → 400 且不写库")
    void saveMyAvailabilityValidation() {
        assertBiz(400, "rules不能为空", () -> service.saveMyAvailability(TUTOR_ID, null));
        assertBiz(400, "rules不能为空", () -> service.saveMyAvailability(TUTOR_ID, new TutorAvailabilitySaveDTO()));
        assertBiz(400, "规则必须恰好28条", () -> service.saveMyAvailability(TUTOR_ID, dto(new ArrayList<>())));
        List<TutorAvailabilitySaveDTO.RuleItem> shortList = validItems(true);
        shortList.remove(0);
        assertBiz(400, "规则必须恰好28条", () -> service.saveMyAvailability(TUTOR_ID, dto(shortList)));

        List<TutorAvailabilitySaveDTO.RuleItem> withNull = validItems(true);
        withNull.set(3, null);
        assertBiz(400, "规则项不能为空", () -> service.saveMyAvailability(TUTOR_ID, dto(withNull)));

        List<TutorAvailabilitySaveDTO.RuleItem> nullWeekday = validItems(true);
        nullWeekday.get(0).setWeekday(null);
        assertBiz(400, "weekday必须为1-7", () -> service.saveMyAvailability(TUTOR_ID, dto(nullWeekday)));

        List<TutorAvailabilitySaveDTO.RuleItem> zeroWeekday = validItems(true);
        zeroWeekday.get(0).setWeekday(0);
        assertBiz(400, "weekday必须为1-7", () -> service.saveMyAvailability(TUTOR_ID, dto(zeroWeekday)));

        List<TutorAvailabilitySaveDTO.RuleItem> eightWeekday = validItems(true);
        eightWeekday.get(0).setWeekday(8);
        assertBiz(400, "weekday必须为1-7", () -> service.saveMyAvailability(TUTOR_ID, dto(eightWeekday)));

        List<TutorAvailabilitySaveDTO.RuleItem> badSlot = validItems(true);
        badSlot.get(0).setTimeSlot("10:00-12:00");
        assertBiz(400, null, () -> service.saveMyAvailability(TUTOR_ID, dto(badSlot)));

        List<TutorAvailabilitySaveDTO.RuleItem> nullEnabled = validItems(true);
        nullEnabled.get(0).setEnabled(null);
        assertBiz(400, "enabled不能为空", () -> service.saveMyAvailability(TUTOR_ID, dto(nullEnabled)));

        List<TutorAvailabilitySaveDTO.RuleItem> duplicate = validItems(true);
        duplicate.get(1).setWeekday(1);
        duplicate.get(1).setTimeSlot(S1);
        assertBiz(400, "规则存在重复的星期时段组合", () -> service.saveMyAvailability(TUTOR_ID, dto(duplicate)));

        verify(ruleMapper, never()).delete(any());
        verify(ruleMapper, never()).insert(any());
    }

    // ------------------------------------------------------------------
    // saveException
    // ------------------------------------------------------------------
    @Test
    @DisplayName("例外新增：不存在则 insert，note 去空格、空串存 null")
    void saveExceptionInsertNew() {
        LocalDate date = BookingRules.today().plusDays(3);
        when(exceptionMapper.selectOne(any())).thenReturn(null);
        stubEmptyBuildVO();

        TutorAvailabilityVO vo = service.saveException(TUTOR_ID, exceptionDto(date.toString(), S1, false, "  出差  "));

        ArgumentCaptor<TutorScheduleExceptionEntity> captor = ArgumentCaptor.forClass(TutorScheduleExceptionEntity.class);
        verify(exceptionMapper).insert(captor.capture());
        verify(exceptionMapper, never()).updateById(any());
        TutorScheduleExceptionEntity saved = captor.getValue();
        assertEquals(TUTOR_ID, saved.getTutorId());
        assertEquals(date, saved.getExceptionDate());
        assertEquals(S1, saved.getTimeSlot());
        assertFalse(saved.getAvailable());
        assertEquals("出差", saved.getNote());
        assertNotNull(vo);

        // 空白备注归一为 null
        when(exceptionMapper.selectOne(any())).thenReturn(null);
        service.saveException(TUTOR_ID, exceptionDto(date.toString(), S2, true, "   "));
        ArgumentCaptor<TutorScheduleExceptionEntity> captor2 = ArgumentCaptor.forClass(TutorScheduleExceptionEntity.class);
        verify(exceptionMapper, times(2)).insert(captor2.capture());
        assertNull(captor2.getAllValues().get(1).getNote());
    }

    @Test
    @DisplayName("例外更新：同 date+slot 已存在则 updateById 覆盖 available/note，不新增行")
    void saveExceptionUpdateExisting() {
        LocalDate date = BookingRules.today();
        TutorScheduleExceptionEntity existing = exceptionEntity(7L, date, S1, false, "旧备注");
        when(exceptionMapper.selectOne(any())).thenReturn(existing);
        stubEmptyBuildVO();

        service.saveException(TUTOR_ID, exceptionDto(date.toString(), S1, true, "临时加开"));

        verify(exceptionMapper, never()).insert(any());
        verify(exceptionMapper).updateById(existing);
        assertTrue(existing.getAvailable());
        assertEquals("临时加开", existing.getNote());
    }

    @Test
    @DisplayName("例外并发唯一键冲突：捕获 DuplicateKeyException 后重试更新；重试仍不存在返回500")
    void saveExceptionDuplicateKeyRetry() {
        LocalDate date = BookingRules.today().plusDays(1);
        TutorScheduleExceptionEntity concurrent = exceptionEntity(9L, date, S2, false, null);
        when(exceptionMapper.selectOne(any())).thenReturn(null, concurrent);
        doThrow(new DuplicateKeyException("dup")).when(exceptionMapper).insert(any());
        stubEmptyBuildVO();

        service.saveException(TUTOR_ID, exceptionDto(date.toString(), S2, true, "加开"));

        verify(exceptionMapper).updateById(concurrent);
        assertTrue(concurrent.getAvailable());
        assertEquals("加开", concurrent.getNote());

        // 重试仍查不到 → 500
        TutorAvailabilityServiceImpl svc2 = new TutorAvailabilityServiceImpl(ruleMapper, exceptionMapper, userMapper,
                appointmentMapper, waitlistMapper, messageService);
        when(exceptionMapper.selectOne(any())).thenReturn(null, (TutorScheduleExceptionEntity) null);
        doThrow(new DuplicateKeyException("dup2")).when(exceptionMapper).insert(any());
        assertBiz(500, "保存例外失败，请重试",
                () -> svc2.saveException(TUTOR_ID, exceptionDto(date.toString(), S3, false, null)));
    }

    @Test
    @DisplayName("例外参数校验：null/dto空/日期缺失/格式错/过去/超30天/时段错/available空/备注超100 → 400")
    void saveExceptionValidation() {
        assertBiz(400, "请求参数不能为空", () -> service.saveException(TUTOR_ID, null));
        assertBiz(400, "日期不能为空", () -> service.saveException(TUTOR_ID, exceptionDto(null, S1, false, null)));
        assertBiz(400, "日期不能为空", () -> service.saveException(TUTOR_ID, exceptionDto("   ", S1, false, null)));
        assertBiz(400, "日期格式不正确，应为YYYY-MM-DD",
                () -> service.saveException(TUTOR_ID, exceptionDto("2027-1-5", S1, false, null)));
        assertBiz(400, "日期格式不正确，应为YYYY-MM-DD",
                () -> service.saveException(TUTOR_ID, exceptionDto("2027-02-30", S1, false, null)));
        assertBiz(400, "日期不能早于今天",
                () -> service.saveException(TUTOR_ID, exceptionDto(BookingRules.today().minusDays(1).toString(), S1, false, null)));
        assertBiz(400, "仅支持设置今天起30天内的日期（最晚 " + BookingRules.today().plusDays(30) + "）",
                () -> service.saveException(TUTOR_ID, exceptionDto(BookingRules.today().plusDays(31).toString(), S1, false, null)));
        assertBiz(400, null, () -> service.saveException(TUTOR_ID, exceptionDto(BookingRules.today().toString(), "10:00-12:00", false, null)));
        assertBiz(400, null, () -> service.saveException(TUTOR_ID, exceptionDto(BookingRules.today().toString(), null, false, null)));
        assertBiz(400, "available不能为空", () -> service.saveException(TUTOR_ID, exceptionDto(BookingRules.today().toString(), S1, null, null)));
        String note101 = new String(new char[101]).replace('\0', '字');
        assertBiz(400, "备注不能超过100字", () -> service.saveException(TUTOR_ID, exceptionDto(BookingRules.today().toString(), S1, false, note101)));
        // 100 字合法
        String note100 = new String(new char[100]).replace('\0', '字');
        when(exceptionMapper.selectOne(any())).thenReturn(null);
        stubEmptyBuildVO();
        service.saveException(TUTOR_ID, exceptionDto(BookingRules.today().toString(), S1, false, note100));
        verify(exceptionMapper).insert(any());
        // 边界 today+30 合法
        service.saveException(TUTOR_ID, exceptionDto(BookingRules.today().plusDays(30).toString(), S2, true, null));
    }

    // ------------------------------------------------------------------
    // deleteException
    // ------------------------------------------------------------------
    @Test
    @DisplayName("删除例外：存在则删除并返回最新VO；不存在返回404；参数非法400")
    void deleteExceptionBranches() {
        LocalDate date = BookingRules.today();
        TutorScheduleExceptionEntity existing = exceptionEntity(15L, date, S1, false, "x");
        when(exceptionMapper.selectOne(any())).thenReturn(existing);
        stubEmptyBuildVO();

        TutorAvailabilityVO vo = service.deleteException(TUTOR_ID, date.toString(), S1);

        verify(exceptionMapper).deleteById(15L);
        assertNotNull(vo);

        when(exceptionMapper.selectOne(any())).thenReturn(null);
        assertBiz(404, "该日期时段没有例外设置", () -> service.deleteException(TUTOR_ID, date.toString(), S2));

        assertBiz(400, "日期不能为空", () -> service.deleteException(TUTOR_ID, null, S1));
        assertBiz(400, "日期格式不正确，应为YYYY-MM-DD", () -> service.deleteException(TUTOR_ID, "2027-1-1", S1));
        assertBiz(400, "日期不能早于今天", () -> service.deleteException(TUTOR_ID, BookingRules.today().minusDays(1).toString(), S1));
        assertBiz(400, null, () -> service.deleteException(TUTOR_ID, date.toString(), "bad-slot"));
    }

    // ------------------------------------------------------------------
    // getAvailableSlots
    // ------------------------------------------------------------------
    @Test
    @DisplayName("公开区间：未配置模板默认全部可约，返回每日×四档且顺序正确")
    void getAvailableSlotsDefaultAllTrue() {
        when(userMapper.selectById(TUTOR_ID)).thenReturn(user(TUTOR_ID, UserContext.ROLE_TUTOR));
        when(ruleMapper.selectList(any())).thenReturn(new ArrayList<>());
        when(exceptionMapper.selectList(any())).thenReturn(new ArrayList<>());
        LocalDate start = BookingRules.today();
        LocalDate end = start.plusDays(1);

        List<TutorSlotVO> slots = service.getAvailableSlots(TUTOR_ID, start.toString(), end.toString());

        assertEquals(8, slots.size());
        assertEquals(start, slots.get(0).getDate());
        assertEquals(S1, slots.get(0).getTimeSlot());
        assertTrue(slots.get(0).getAvailable());
        assertEquals(S4, slots.get(3).getTimeSlot());
        assertEquals(end, slots.get(7).getDate());
        assertEquals(S4, slots.get(7).getTimeSlot());
        assertTrue(slots.stream().allMatch(s -> Boolean.TRUE.equals(s.getAvailable())));
    }

    @Test
    @DisplayName("公开区间：已配置模板按模板；日期例外覆盖模板（停课覆盖开启、加开覆盖关闭）；null行安全")
    void getAvailableSlotsTemplateAndExceptionOverride() {
        LocalDate date = BookingRules.today();
        int wd = date.getDayOfWeek().getValue();
        List<TutorAvailabilityRuleEntity> rows = ruleRows(false);
        // 开启该 weekday 的 S1/S2，关闭 S3/S4
        for (TutorAvailabilityRuleEntity row : rows) {
            if (row.getWeekday() == wd) {
                row.setEnabled(S1.equals(row.getTimeSlot()) || S2.equals(row.getTimeSlot()));
            }
        }
        rows.add(null);
        List<TutorScheduleExceptionEntity> exRows = new ArrayList<>();
        exRows.add(exceptionEntity(1L, date, S1, false, "停课")); // 覆盖开启 -> false
        exRows.add(exceptionEntity(2L, date, S3, true, "加开"));  // 覆盖关闭 -> true
        exRows.add(null);
        when(userMapper.selectById(TUTOR_ID)).thenReturn(user(TUTOR_ID, UserContext.ROLE_TUTOR));
        when(ruleMapper.selectList(any())).thenReturn(rows);
        when(exceptionMapper.selectList(any())).thenReturn(exRows);

        List<TutorSlotVO> slots = service.getAvailableSlots(TUTOR_ID, date.toString(), date.toString());

        assertEquals(4, slots.size());
        assertFalse(slots.get(0).getAvailable());
        assertTrue(slots.get(1).getAvailable());
        assertTrue(slots.get(2).getAvailable());
        assertFalse(slots.get(3).getAvailable());
    }

    @Test
    @DisplayName("公开区间：规则/例外查询返回 null 时按未配置默认 true 安全处理")
    void getAvailableSlotsNullLists() {
        LocalDate date = BookingRules.today();
        when(userMapper.selectById(TUTOR_ID)).thenReturn(user(TUTOR_ID, UserContext.ROLE_TUTOR));
        when(ruleMapper.selectList(any())).thenReturn(null);
        when(exceptionMapper.selectList(any())).thenReturn(null);

        List<TutorSlotVO> slots = service.getAvailableSlots(TUTOR_ID, date.toString(), date.toString());

        assertEquals(4, slots.size());
        assertTrue(slots.stream().allMatch(s -> Boolean.TRUE.equals(s.getAvailable())));
    }

    @Test
    @DisplayName("公开区间参数/老师校验：日期非法/超范围/倒序/老师不存在或非role=2 → 400/404")
    void getAvailableSlotsValidation() {
        LocalDate today = BookingRules.today();
        assertBiz(400, "开始日期不能为空", () -> service.getAvailableSlots(TUTOR_ID, null, today.toString()));
        assertBiz(400, "开始日期不能为空", () -> service.getAvailableSlots(TUTOR_ID, "  ", today.toString()));
        assertBiz(400, "结束日期不能为空", () -> service.getAvailableSlots(TUTOR_ID, today.toString(), null));
        assertBiz(400, "日期格式不正确，应为YYYY-MM-DD", () -> service.getAvailableSlots(TUTOR_ID, "2027-1-1", today.toString()));
        assertBiz(400, "日期格式不正确，应为YYYY-MM-DD", () -> service.getAvailableSlots(TUTOR_ID, today.toString(), "bad"));
        assertBiz(400, "开始日期不能晚于结束日期", () -> service.getAvailableSlots(TUTOR_ID, today.plusDays(1).toString(), today.toString()));
        assertBiz(400, "开始日期不能早于今天", () -> service.getAvailableSlots(TUTOR_ID, today.minusDays(1).toString(), today.toString()));
        assertBiz(400, "开始日期不能超过今天起30天（最晚 " + today.plusDays(30) + "）",
                () -> service.getAvailableSlots(TUTOR_ID, today.plusDays(31).toString(), today.plusDays(31).toString()));
        assertBiz(400, "结束日期不能超过今天起30天（最晚 " + today.plusDays(30) + "）",
                () -> service.getAvailableSlots(TUTOR_ID, today.toString(), today.plusDays(31).toString()));

        assertBiz(404, "老师不存在或不是老师账号", () -> service.getAvailableSlots(null, today.toString(), today.toString()));
        when(userMapper.selectById(99L)).thenReturn(null);
        assertBiz(404, "老师不存在或不是老师账号", () -> service.getAvailableSlots(99L, today.toString(), today.toString()));
        when(userMapper.selectById(98L)).thenReturn(user(98L, null));
        assertBiz(404, "老师不存在或不是老师账号", () -> service.getAvailableSlots(98L, today.toString(), today.toString()));
        when(userMapper.selectById(4L)).thenReturn(user(4L, UserContext.ROLE_STUDENT));
        assertBiz(404, "老师不存在或不是老师账号", () -> service.getAvailableSlots(4L, today.toString(), today.toString()));
    }

    // ------------------------------------------------------------------
    // isAvailable
    // ------------------------------------------------------------------
    @Test
    @DisplayName("isAvailable 纯方法：非法时段400、null参数false、例外优先、未配置默认true")
    void isAvailableExceptionAndDefault() {
        assertBiz(400, "请选择时间段", () -> service.isAvailable(TUTOR_ID, BookingRules.today(), null));
        assertBiz(400, null, () -> service.isAvailable(TUTOR_ID, BookingRules.today(), "bad"));
        assertFalse(service.isAvailable(null, BookingRules.today(), S1));
        assertFalse(service.isAvailable(TUTOR_ID, null, S1));

        LocalDate date = LocalDate.of(2027, 1, 4); // 周一
        when(exceptionMapper.selectOne(any())).thenReturn(exceptionEntity(1L, date, S1, false, null));
        assertFalse(service.isAvailable(TUTOR_ID, date, S1));
        when(exceptionMapper.selectOne(any())).thenReturn(exceptionEntity(2L, date, S1, true, null));
        assertTrue(service.isAvailable(TUTOR_ID, date, S1));

        when(exceptionMapper.selectOne(any())).thenReturn(null);
        when(ruleMapper.selectList(any())).thenReturn(new ArrayList<>());
        assertTrue(service.isAvailable(TUTOR_ID, date, S1));
        when(ruleMapper.selectList(any())).thenReturn(null);
        assertTrue(service.isAvailable(TUTOR_ID, date, S1));
    }

    @Test
    @DisplayName("isAvailable 纯方法：已配置模板按 weekday+slot 返回，缺失行/空weekday安全")
    void isAvailableConfiguredTemplate() {
        LocalDate monday = LocalDate.of(2027, 1, 4); // 周一 weekday=1
        List<TutorAvailabilityRuleEntity> rows = new ArrayList<>();
        TutorAvailabilityRuleEntity nullWeekday = new TutorAvailabilityRuleEntity();
        nullWeekday.setWeekday(null);
        nullWeekday.setTimeSlot(S1);
        nullWeekday.setEnabled(true);
        rows.add(nullWeekday);
        TutorAvailabilityRuleEntity otherWeekday = new TutorAvailabilityRuleEntity();
        otherWeekday.setWeekday(2);
        otherWeekday.setTimeSlot(S1);
        otherWeekday.setEnabled(true);
        rows.add(otherWeekday);
        TutorAvailabilityRuleEntity off = new TutorAvailabilityRuleEntity();
        off.setWeekday(1);
        off.setTimeSlot(S1);
        off.setEnabled(false);
        rows.add(off);
        TutorAvailabilityRuleEntity on = new TutorAvailabilityRuleEntity();
        on.setWeekday(1);
        on.setTimeSlot(S2);
        on.setEnabled(true);
        rows.add(on);
        when(exceptionMapper.selectOne(any())).thenReturn(null);
        when(ruleMapper.selectList(any())).thenReturn(rows);

        assertFalse(service.isAvailable(TUTOR_ID, monday, S1));
        assertTrue(service.isAvailable(TUTOR_ID, monday, S2));
        // 已配置模板但缺少该格 → 保守不可授课
        assertFalse(service.isAvailable(TUTOR_ID, monday, S3));
    }

    // ------------------------------------------------------------------
    // 二期：排班变更通知活跃订单 / 清理候补（事务提交后 best-effort）
    // ------------------------------------------------------------------
    @Test
    @DisplayName("保存模板新关闭时段：活跃订单各一条含订单号通知，候补0/1取消并通知一次")
    void saveMyAvailabilityNotifiesOrdersAndCancelsWaitlist() {
        LocalDate today = BookingRules.today();
        int wd = today.getDayOfWeek().getValue();
        List<TutorAvailabilityRuleEntity> oldRows = ruleRows(true);
        List<TutorAvailabilityRuleEntity> newRows = ruleRows(true);
        List<TutorAvailabilitySaveDTO.RuleItem> items = validItems(true);
        for (TutorAvailabilitySaveDTO.RuleItem item : items) {
            if (item.getWeekday() == wd && S1.equals(item.getTimeSlot())) {
                item.setEnabled(false);
            }
        }
        for (TutorAvailabilityRuleEntity row : newRows) {
            if (row.getWeekday() == wd && S1.equals(row.getTimeSlot())) {
                row.setEnabled(false);
            }
        }
        when(ruleMapper.selectList(any())).thenReturn(oldRows, newRows);
        when(exceptionMapper.selectList(any())).thenReturn(new ArrayList<>());
        when(exceptionMapper.countUpcomingActiveOrders(anyLong(), any(), any())).thenReturn(new ArrayList<>());

        AppointmentEntity activeOrder = order(1L, 10L, "T20270101000001", 1);
        java.util.concurrent.atomic.AtomicInteger orderCalls = new java.util.concurrent.atomic.AtomicInteger();
        when(appointmentMapper.selectList(any())).thenAnswer(inv ->
                orderCalls.getAndIncrement() == 0 ? List.of(activeOrder) : null);
        WaitlistEntity w0 = waitlistRow(100L, 11L, 0);
        WaitlistEntity w1 = waitlistRow(101L, 12L, 1);
        java.util.concurrent.atomic.AtomicInteger waitCalls = new java.util.concurrent.atomic.AtomicInteger();
        when(waitlistMapper.selectActiveBySlot(anyLong(), any(), anyString())).thenAnswer(inv ->
                waitCalls.getAndIncrement() == 0 ? List.of(w0, w1) : null);
        when(waitlistMapper.cancelIfActive(100L)).thenReturn(1);
        when(waitlistMapper.cancelIfActive(101L)).thenReturn(1);

        TutorAvailabilityVO vo = service.saveMyAvailability(TUTOR_ID, dto(items));

        assertNotNull(vo);
        verify(ruleMapper).delete(any(LambdaQueryWrapper.class));
        verify(ruleMapper, times(28)).insert(any(TutorAvailabilityRuleEntity.class));
        // 区间内同 weekday 的 S1 共 5 天（today,+7,+14,+21,+28）新变为不可授课
        verify(appointmentMapper, times(5)).selectList(any(LambdaQueryWrapper.class));
        verify(waitlistMapper, times(5)).selectActiveBySlot(anyLong(), any(), anyString());
        verify(messageService, times(3)).send(anyLong(), anyLong(), anyInt(), anyString());
        verify(messageService).send(eq(0L), eq(10L), eq(3),
                contains("订单号：T20270101000001"));
        verify(messageService).send(eq(0L), eq(10L), eq(3),
                contains("订单不会自动取消"));
        verify(messageService).send(eq(0L), eq(11L), eq(3),
                contains("您的候补（" + today + " " + S1 + "）已取消"));
        verify(messageService).send(eq(0L), eq(12L), eq(3),
                contains("您的候补（" + today + " " + S1 + "）已取消"));
    }

    @Test
    @DisplayName("重复保存相同模板：无新变为不可授课时段，不查订单/候补、不重复通知")
    void saveMyAvailabilityRepeatSaveDoesNotNotifyAgain() {
        LocalDate today = BookingRules.today();
        int wd = today.getDayOfWeek().getValue();
        List<TutorAvailabilityRuleEntity> rows = ruleRows(true);
        List<TutorAvailabilitySaveDTO.RuleItem> items = validItems(true);
        for (TutorAvailabilitySaveDTO.RuleItem item : items) {
            if (item.getWeekday() == wd && S1.equals(item.getTimeSlot())) {
                item.setEnabled(false);
            }
        }
        for (TutorAvailabilityRuleEntity row : rows) {
            if (row.getWeekday() == wd && S1.equals(row.getTimeSlot())) {
                row.setEnabled(false);
            }
        }
        stubBuildVOResult(rows, new ArrayList<>(), new ArrayList<>());

        TutorAvailabilityVO vo = service.saveMyAvailability(TUTOR_ID, dto(items));

        assertNotNull(vo);
        verify(ruleMapper).delete(any(LambdaQueryWrapper.class));
        verify(ruleMapper, times(28)).insert(any(TutorAvailabilityRuleEntity.class));
        verifyNoInteractions(appointmentMapper, waitlistMapper, messageService);
    }

    @Test
    @DisplayName("重新开放模板时段（false→true）：不属于新变为不可授课，不通知")
    void saveMyAvailabilityReopenDoesNotNotify() {
        LocalDate today = BookingRules.today();
        int wd = today.getDayOfWeek().getValue();
        List<TutorAvailabilityRuleEntity> oldRows = ruleRows(true);
        for (TutorAvailabilityRuleEntity row : oldRows) {
            if (row.getWeekday() == wd && S1.equals(row.getTimeSlot())) {
                row.setEnabled(false);
            }
        }
        List<TutorAvailabilityRuleEntity> newRows = ruleRows(true);
        when(ruleMapper.selectList(any())).thenReturn(oldRows, newRows);
        when(exceptionMapper.selectList(any())).thenReturn(new ArrayList<>());
        when(exceptionMapper.countUpcomingActiveOrders(anyLong(), any(), any())).thenReturn(new ArrayList<>());

        service.saveMyAvailability(TUTOR_ID, dto(validItems(true)));

        verify(ruleMapper, times(28)).insert(any(TutorAvailabilityRuleEntity.class));
        verifyNoInteractions(appointmentMapper, waitlistMapper, messageService);
    }

    @Test
    @DisplayName("保存模板：旧规则/例外查询返回 null 时按未配置默认处理，安全不通知")
    void saveMyAvailabilityNullOldLists() {
        when(ruleMapper.selectList(any())).thenReturn(null);
        when(exceptionMapper.selectList(any())).thenReturn(null);
        when(exceptionMapper.countUpcomingActiveOrders(anyLong(), any(), any())).thenReturn(null);

        TutorAvailabilityVO vo = service.saveMyAvailability(TUTOR_ID, dto(validItems(true)));

        assertFalse(vo.getTemplateConfigured());
        assertEquals(28, vo.getRules().size());
        verify(ruleMapper, times(28)).insert(any(TutorAvailabilityRuleEntity.class));
        verifyNoInteractions(appointmentMapper, waitlistMapper, messageService);
    }

    @Test
    @DisplayName("保存停课例外：新变为不可授课的日期时段通知活跃订单并取消候补")
    void saveExceptionNotifiesOrdersAndCancelsWaitlist() {
        LocalDate date = BookingRules.today().plusDays(2);
        when(ruleMapper.selectList(any())).thenReturn(ruleRows(true));
        when(exceptionMapper.selectList(any())).thenReturn(new ArrayList<>());
        when(exceptionMapper.selectOne(any())).thenReturn(null);
        when(exceptionMapper.countUpcomingActiveOrders(anyLong(), any(), any())).thenReturn(new ArrayList<>());
        AppointmentEntity activeOrder = order(2L, 20L, "T20270101000002", 0);
        when(appointmentMapper.selectList(any())).thenReturn(List.of(activeOrder));
        WaitlistEntity w = waitlistRow(200L, 21L, 0);
        when(waitlistMapper.selectActiveBySlot(TUTOR_ID, date, S2)).thenReturn(List.of(w));
        when(waitlistMapper.cancelIfActive(200L)).thenReturn(1);

        service.saveException(TUTOR_ID, exceptionDto(date.toString(), S2, false, "出差"));

        verify(exceptionMapper).insert(any(TutorScheduleExceptionEntity.class));
        verify(messageService, times(2)).send(anyLong(), anyLong(), anyInt(), anyString());
        verify(messageService).send(0L, 20L, 3,
                "老师调整了可授课时间，您预约的订单号：T20270101000002（" + date + " " + S2
                        + "）对应时段老师已暂停授课，订单不会自动取消，请尽快与老师沟通调课或联系平台处理。");
        verify(messageService).send(0L, 21L, 3,
                "老师调整了可授课时间，您的候补（" + date + " " + S2 + "）已取消，请选择其他老师或时段");
    }

    @Test
    @DisplayName("保存例外重新开放(true)：不触发停课通知/候补清理")
    void saveExceptionReopenDoesNotNotify() {
        LocalDate date = BookingRules.today().plusDays(1);
        TutorScheduleExceptionEntity oldEx = exceptionEntity(31L, date, S2, false, "旧停课");
        when(ruleMapper.selectList(any())).thenReturn(ruleRows(true));
        when(exceptionMapper.selectList(any())).thenReturn(List.of(oldEx));
        when(exceptionMapper.selectOne(any())).thenReturn(oldEx);
        when(exceptionMapper.countUpcomingActiveOrders(anyLong(), any(), any())).thenReturn(new ArrayList<>());

        service.saveException(TUTOR_ID, exceptionDto(date.toString(), S2, true, "恢复"));

        verify(exceptionMapper).updateById(oldEx);
        verifyNoInteractions(appointmentMapper, waitlistMapper, messageService);
    }

    @Test
    @DisplayName("模板已关闭的时段再保存停课例外：旧生效已不可授课，不重复通知")
    void saveExceptionOnAlreadyClosedSlotDoesNotNotify() {
        LocalDate date = BookingRules.today().plusDays(3);
        int wd = date.getDayOfWeek().getValue();
        List<TutorAvailabilityRuleEntity> rows = ruleRows(true);
        for (TutorAvailabilityRuleEntity row : rows) {
            if (row.getWeekday() == wd && S2.equals(row.getTimeSlot())) {
                row.setEnabled(false);
            }
        }
        when(ruleMapper.selectList(any())).thenReturn(rows);
        when(exceptionMapper.selectList(any())).thenReturn(new ArrayList<>());
        when(exceptionMapper.selectOne(any())).thenReturn(null);
        when(exceptionMapper.countUpcomingActiveOrders(anyLong(), any(), any())).thenReturn(new ArrayList<>());

        service.saveException(TUTOR_ID, exceptionDto(date.toString(), S2, false, "重复停课"));

        verify(exceptionMapper).insert(any(TutorScheduleExceptionEntity.class));
        verifyNoInteractions(appointmentMapper, waitlistMapper, messageService);
    }

    @Test
    @DisplayName("例外优先于模板：旧例外把关闭时段加开，再保存停课例外属于新变为不可授课并通知")
    void saveExceptionOverridesOpenExceptionToClosedNotifies() {
        LocalDate date = BookingRules.today().plusDays(4);
        int wd = date.getDayOfWeek().getValue();
        List<TutorAvailabilityRuleEntity> rows = ruleRows(true);
        for (TutorAvailabilityRuleEntity row : rows) {
            if (row.getWeekday() == wd && S3.equals(row.getTimeSlot())) {
                row.setEnabled(false);
            }
        }
        TutorScheduleExceptionEntity oldEx = exceptionEntity(41L, date, S3, true, "加开");
        when(ruleMapper.selectList(any())).thenReturn(rows);
        when(exceptionMapper.selectList(any())).thenReturn(List.of(oldEx));
        when(exceptionMapper.selectOne(any())).thenReturn(oldEx);
        when(exceptionMapper.countUpcomingActiveOrders(anyLong(), any(), any())).thenReturn(new ArrayList<>());
        AppointmentEntity activeOrder = order(3L, 30L, "T20270101000003", 2);
        when(appointmentMapper.selectList(any())).thenReturn(List.of(activeOrder));

        service.saveException(TUTOR_ID, exceptionDto(date.toString(), S3, false, "停课"));

        verify(exceptionMapper).updateById(oldEx);
        verify(waitlistMapper).selectActiveBySlot(TUTOR_ID, date, S3);
        verify(messageService, times(1)).send(anyLong(), anyLong(), anyInt(), anyString());
        verify(messageService).send(0L, 30L, 3,
                "老师调整了可授课时间，您预约的订单号：T20270101000003（" + date + " " + S3
                        + "）对应时段老师已暂停授课，订单不会自动取消，请尽快与老师沟通调课或联系平台处理。");
    }

    @Test
    @DisplayName("通知发送异常不影响排班保存：逐条 try-catch，后续通知继续尝试")
    void saveExceptionMessageFailureDoesNotBreakSave() {
        LocalDate date = BookingRules.today().plusDays(5);
        when(ruleMapper.selectList(any())).thenReturn(new ArrayList<>());
        when(exceptionMapper.selectList(any())).thenReturn(new ArrayList<>());
        when(exceptionMapper.selectOne(any())).thenReturn(null);
        when(exceptionMapper.countUpcomingActiveOrders(anyLong(), any(), any())).thenReturn(new ArrayList<>());
        AppointmentEntity activeOrder = order(4L, 40L, "T20270101000004", 1);
        when(appointmentMapper.selectList(any())).thenReturn(List.of(activeOrder));
        WaitlistEntity w = waitlistRow(400L, 41L, 1);
        when(waitlistMapper.selectActiveBySlot(TUTOR_ID, date, S4)).thenReturn(List.of(w));
        when(waitlistMapper.cancelIfActive(400L)).thenReturn(1);
        doThrow(new RuntimeException("msg down")).doNothing()
                .when(messageService).send(anyLong(), anyLong(), anyInt(), anyString());

        TutorAvailabilityVO vo = service.saveException(TUTOR_ID, exceptionDto(date.toString(), S4, false, "停课"));

        assertNotNull(vo);
        verify(exceptionMapper).insert(any(TutorScheduleExceptionEntity.class));
        verify(waitlistMapper).cancelIfActive(400L);
        verify(messageService, times(2)).send(anyLong(), anyLong(), anyInt(), anyString());
    }

    @Test
    @DisplayName("事务同步：通知注册到 afterCommit，提交前不发消息，提交后才发送")
    void notificationsSentOnlyAfterCommit() {
        LocalDate date = BookingRules.today().plusDays(6);
        when(ruleMapper.selectList(any())).thenReturn(new ArrayList<>());
        when(exceptionMapper.selectList(any())).thenReturn(new ArrayList<>());
        when(exceptionMapper.selectOne(any())).thenReturn(null);
        when(exceptionMapper.countUpcomingActiveOrders(anyLong(), any(), any())).thenReturn(new ArrayList<>());
        AppointmentEntity activeOrder = order(5L, 50L, "T20270101000005", 1);
        when(appointmentMapper.selectList(any())).thenReturn(List.of(activeOrder));
        when(waitlistMapper.selectActiveBySlot(TUTOR_ID, date, S1)).thenReturn(new ArrayList<>());

        TransactionSynchronizationManager.initSynchronization();
        try {
            service.saveException(TUTOR_ID, exceptionDto(date.toString(), S1, false, null));
            verifyNoInteractions(messageService);
            List<TransactionSynchronization> syncs = TransactionSynchronizationManager.getSynchronizations();
            assertEquals(1, syncs.size());
            syncs.get(0).afterCommit();
            verify(messageService).send(eq(0L), eq(50L), eq(3), contains("订单号：T20270101000005"));
        } finally {
            TransactionSynchronizationManager.clearSynchronization();
        }
    }

    @Test
    @DisplayName("事务回滚：未执行 afterCommit 则不发任何消息")
    void notificationsNotSentWhenTransactionRollsBack() {
        LocalDate date = BookingRules.today().plusDays(6);
        when(ruleMapper.selectList(any())).thenReturn(new ArrayList<>());
        when(exceptionMapper.selectList(any())).thenReturn(new ArrayList<>());
        when(exceptionMapper.selectOne(any())).thenReturn(null);
        when(exceptionMapper.countUpcomingActiveOrders(anyLong(), any(), any())).thenReturn(new ArrayList<>());
        AppointmentEntity activeOrder = order(6L, 60L, "T20270101000006", 1);
        when(appointmentMapper.selectList(any())).thenReturn(List.of(activeOrder));
        when(waitlistMapper.selectActiveBySlot(TUTOR_ID, date, S2)).thenReturn(new ArrayList<>());

        TransactionSynchronizationManager.initSynchronization();
        try {
            service.saveException(TUTOR_ID, exceptionDto(date.toString(), S2, false, null));
            verifyNoInteractions(messageService);
        } finally {
            TransactionSynchronizationManager.clearSynchronization();
        }
        verifyNoInteractions(messageService);
    }

    @Test
    @DisplayName("停课通知脏数据防御：null 元素/空学生跳过，cancelIfActive=0 不通知")
    void saveExceptionDirtyRowsSkipped() {
        LocalDate date = BookingRules.today().plusDays(7);
        when(ruleMapper.selectList(any())).thenReturn(new ArrayList<>());
        when(exceptionMapper.selectList(any())).thenReturn(new ArrayList<>());
        when(exceptionMapper.selectOne(any())).thenReturn(null);
        when(exceptionMapper.countUpcomingActiveOrders(anyLong(), any(), any())).thenReturn(new ArrayList<>());
        AppointmentEntity nullStudent = order(7L, null, "T20270101000007", 1);
        when(appointmentMapper.selectList(any())).thenReturn(java.util.Arrays.asList(null, nullStudent));
        WaitlistEntity nullId = waitlistRow(null, 60L, 0);
        WaitlistEntity nullStudentW = waitlistRow(601L, null, 0);
        WaitlistEntity notCancelled = waitlistRow(602L, 62L, 0);
        when(waitlistMapper.selectActiveBySlot(TUTOR_ID, date, S1))
                .thenReturn(java.util.Arrays.asList(null, nullId, nullStudentW, notCancelled));
        when(waitlistMapper.cancelIfActive(602L)).thenReturn(0);

        service.saveException(TUTOR_ID, exceptionDto(date.toString(), S1, false, null));

        verify(waitlistMapper).cancelIfActive(602L);
        verify(waitlistMapper, never()).cancelIfActive(601L);
        verifyNoInteractions(messageService);
    }

    @Test
    @DisplayName("保存例外：旧例外含 null/空日期/空时段脏行时索引安全跳过，不误判为停课")
    void saveExceptionIndexesDirtyOldExceptionsSafely() {
        LocalDate date = BookingRules.today().plusDays(9);
        TutorScheduleExceptionEntity nullDate = exceptionEntity(51L, null, S1, false, null);
        TutorScheduleExceptionEntity nullSlot = exceptionEntity(52L, date, null, false, null);
        TutorScheduleExceptionEntity valid = exceptionEntity(53L, date, S1, false, "旧停课");
        when(ruleMapper.selectList(any())).thenReturn(new ArrayList<>());
        when(exceptionMapper.selectList(any())).thenReturn(java.util.Arrays.asList(null, nullDate, nullSlot, valid));
        when(exceptionMapper.selectOne(any())).thenReturn(null);
        when(exceptionMapper.countUpcomingActiveOrders(anyLong(), any(), any())).thenReturn(new ArrayList<>());
        when(appointmentMapper.selectList(any())).thenReturn(null);
        when(waitlistMapper.selectActiveBySlot(TUTOR_ID, date, S2)).thenReturn(null);

        service.saveException(TUTOR_ID, exceptionDto(date.toString(), S2, false, "新停课"));

        verify(exceptionMapper).insert(any(TutorScheduleExceptionEntity.class));
        verify(appointmentMapper).selectList(any(LambdaQueryWrapper.class));
        verifyNoInteractions(messageService);
    }

    @Test
    @DisplayName("GET 例外排序：同一天多条例外按四档时段顺序稳定排序")
    void getMyAvailabilitySortsSameDateExceptionsBySlot() {
        LocalDate date = BookingRules.today().plusDays(2);
        List<TutorScheduleExceptionEntity> exRows = new ArrayList<>();
        exRows.add(exceptionEntity(62L, date, S4, false, "晚"));
        exRows.add(exceptionEntity(61L, date, S1, false, "早"));
        stubBuildVOResult(new ArrayList<>(), exRows, new ArrayList<>());

        TutorAvailabilityVO vo = service.getMyAvailability(TUTOR_ID);

        assertEquals(2, vo.getExceptions().size());
        assertEquals(S1, vo.getExceptions().get(0).getTimeSlot());
        assertEquals(S4, vo.getExceptions().get(1).getTimeSlot());
    }

    // ------------------------------------------------------------------
    // 批量日期例外 / 历史例外清理
    // ------------------------------------------------------------------
    @Test
    @DisplayName("批量停课：区间×四档插入例外，活跃订单/候补仅通知一次")
    void saveExceptionBatchAllSlotsNotifiesOnce() {
        LocalDate start = BookingRules.today().plusDays(2);
        LocalDate end = start.plusDays(1);
        when(ruleMapper.selectList(any())).thenReturn(new ArrayList<>());
        when(exceptionMapper.selectList(any())).thenReturn(new ArrayList<>());
        when(exceptionMapper.countUpcomingActiveOrders(anyLong(), any(), any())).thenReturn(new ArrayList<>());
        AppointmentEntity activeOrder = order(8L, 80L, "T20270101000008", 1);
        java.util.concurrent.atomic.AtomicInteger orderCalls = new java.util.concurrent.atomic.AtomicInteger();
        when(appointmentMapper.selectList(any())).thenAnswer(inv ->
                orderCalls.getAndIncrement() == 0 ? List.of(activeOrder) : null);
        WaitlistEntity w = waitlistRow(800L, 81L, 0);
        java.util.concurrent.atomic.AtomicInteger waitCalls = new java.util.concurrent.atomic.AtomicInteger();
        when(waitlistMapper.selectActiveBySlot(anyLong(), any(), anyString())).thenAnswer(inv ->
                waitCalls.getAndIncrement() == 0 ? List.of(w) : null);
        when(waitlistMapper.cancelIfActive(800L)).thenReturn(1);

        TutorAvailabilityVO vo = service.saveExceptionBatch(TUTOR_ID,
                batchDto(start.toString(), end.toString(), null, false, "  国庆停课  "));

        assertNotNull(vo);
        ArgumentCaptor<TutorScheduleExceptionEntity> captor = ArgumentCaptor.forClass(TutorScheduleExceptionEntity.class);
        verify(exceptionMapper, times(8)).insert(captor.capture());
        assertTrue(captor.getAllValues().stream().allMatch(e -> Boolean.FALSE.equals(e.getAvailable()) && "国庆停课".equals(e.getNote())));
        verify(appointmentMapper, times(8)).selectList(any(LambdaQueryWrapper.class));
        verify(waitlistMapper, times(8)).selectActiveBySlot(anyLong(), any(), anyString());
        verify(messageService, times(2)).send(anyLong(), anyLong(), anyInt(), anyString());
        verify(messageService).send(eq(0L), eq(80L), eq(3), contains("订单号：T20270101000008"));
        verify(messageService).send(eq(0L), eq(81L), eq(3), contains("您的候补（" + start + " " + S1 + "）已取消"));
    }

    @Test
    @DisplayName("批量加开：已有例外覆盖更新、缺失插入，重新开放不通知")
    void saveExceptionBatchUpdatesExistingAndReopenNoNotify() {
        LocalDate date = BookingRules.today().plusDays(3);
        TutorScheduleExceptionEntity existing = exceptionEntity(77L, date, S1, false, "旧停课");
        when(ruleMapper.selectList(any())).thenReturn(ruleRows(true));
        when(exceptionMapper.selectList(any())).thenReturn(List.of(existing));
        when(exceptionMapper.countUpcomingActiveOrders(anyLong(), any(), any())).thenReturn(new ArrayList<>());

        TutorAvailabilityVO vo = service.saveExceptionBatch(TUTOR_ID,
                batchDto(date.toString(), date.toString(), null, true, "恢复"));

        assertNotNull(vo);
        verify(exceptionMapper).updateById(existing);
        assertTrue(existing.getAvailable());
        assertEquals("恢复", existing.getNote());
        verify(exceptionMapper, times(3)).insert(any(TutorScheduleExceptionEntity.class));
        verifyNoInteractions(appointmentMapper, waitlistMapper, messageService);
    }

    @Test
    @DisplayName("批量例外并发唯一键冲突：捕获后重试更新；重试仍不存在返回500")
    void saveExceptionBatchDuplicateKeyRetry() {
        LocalDate date = BookingRules.today().plusDays(4);
        TutorScheduleExceptionEntity concurrent = exceptionEntity(88L, date, S2, false, null);
        when(ruleMapper.selectList(any())).thenReturn(ruleRows(true));
        when(exceptionMapper.selectList(any())).thenReturn(new ArrayList<>());
        when(exceptionMapper.selectOne(any())).thenReturn(concurrent, (TutorScheduleExceptionEntity) null);
        when(exceptionMapper.countUpcomingActiveOrders(anyLong(), any(), any())).thenReturn(new ArrayList<>());
        doThrow(new DuplicateKeyException("dup")).when(exceptionMapper).insert(any());

        service.saveExceptionBatch(TUTOR_ID, batchDto(date.toString(), date.toString(), List.of(S2), true, "加开"));
        verify(exceptionMapper).updateById(concurrent);
        assertTrue(concurrent.getAvailable());

        TutorAvailabilityServiceImpl svc2 = new TutorAvailabilityServiceImpl(ruleMapper, exceptionMapper, userMapper,
                appointmentMapper, waitlistMapper, messageService);
        assertBiz(500, "批量保存例外失败，请重试",
                () -> svc2.saveExceptionBatch(TUTOR_ID, batchDto(date.toString(), date.toString(), List.of(S3), false, null)));
    }

    @Test
    @DisplayName("批量例外参数校验：空参数/日期/范围/available/时段非法或重复/备注超长均400且不写库")
    void saveExceptionBatchValidation() {
        LocalDate today = BookingRules.today();
        String d = today.toString();
        assertBiz(400, "请求参数不能为空", () -> service.saveExceptionBatch(TUTOR_ID, null));
        assertBiz(400, "开始日期不能为空", () -> service.saveExceptionBatch(TUTOR_ID, batchDto(null, d, null, false, null)));
        assertBiz(400, "开始日期不能为空", () -> service.saveExceptionBatch(TUTOR_ID, batchDto("  ", d, null, false, null)));
        assertBiz(400, "日期格式不正确，应为YYYY-MM-DD", () -> service.saveExceptionBatch(TUTOR_ID, batchDto("2027-1-5", d, null, false, null)));
        assertBiz(400, "结束日期不能为空", () -> service.saveExceptionBatch(TUTOR_ID, batchDto(d, null, null, false, null)));
        assertBiz(400, "日期格式不正确，应为YYYY-MM-DD", () -> service.saveExceptionBatch(TUTOR_ID, batchDto(d, "bad", null, false, null)));
        assertBiz(400, "日期不能早于今天", () -> service.saveExceptionBatch(TUTOR_ID, batchDto(today.minusDays(1).toString(), d, null, false, null)));
        assertBiz(400, "仅支持设置今天起30天内的日期（最晚 " + today.plusDays(30) + "）",
                () -> service.saveExceptionBatch(TUTOR_ID, batchDto(d, today.plusDays(31).toString(), null, false, null)));
        assertBiz(400, "开始日期不能晚于结束日期", () -> service.saveExceptionBatch(TUTOR_ID, batchDto(today.plusDays(2).toString(), today.plusDays(1).toString(), null, false, null)));
        assertBiz(400, "available不能为空", () -> service.saveExceptionBatch(TUTOR_ID, batchDto(d, d, null, null, null)));
        assertBiz(400, null, () -> service.saveExceptionBatch(TUTOR_ID, batchDto(d, d, List.of("10:00-12:00"), false, null)));
        assertBiz(400, "时段存在重复", () -> service.saveExceptionBatch(TUTOR_ID, batchDto(d, d, List.of(S1, S1), false, null)));
        String note101 = new String(new char[101]).replace('\0', '字');
        assertBiz(400, "备注不能超过100字", () -> service.saveExceptionBatch(TUTOR_ID, batchDto(d, d, null, false, note101)));
        verifyNoInteractions(ruleMapper, exceptionMapper, appointmentMapper, waitlistMapper, messageService);
    }

    @Test
    @DisplayName("批量例外脏旧数据与 null 时段列表安全处理，单时段批量按指定时段写入")
    void saveExceptionBatchDirtyRowsAndSingleSlot() {
        LocalDate date = BookingRules.today().plusDays(5);
        TutorScheduleExceptionEntity dirty = exceptionEntity(91L, null, S1, false, null);
        when(ruleMapper.selectList(any())).thenReturn(new ArrayList<>());
        when(exceptionMapper.selectList(any())).thenReturn(java.util.Arrays.asList(null, dirty));
        when(exceptionMapper.countUpcomingActiveOrders(anyLong(), any(), any())).thenReturn(new ArrayList<>());
        when(appointmentMapper.selectList(any())).thenReturn(null);
        when(waitlistMapper.selectActiveBySlot(TUTOR_ID, date, S3)).thenReturn(null);

        service.saveExceptionBatch(TUTOR_ID, batchDto(date.toString(), date.toString(), List.of(" " + S3 + " "), false, null));

        verify(exceptionMapper, times(1)).insert(any(TutorScheduleExceptionEntity.class));
        verify(appointmentMapper).selectList(any(LambdaQueryWrapper.class));
        verify(waitlistMapper).selectActiveBySlot(TUTOR_ID, date, S3);
        verifyNoInteractions(messageService);
    }

    @Test
    @DisplayName("批量例外：空时段列表按四档全部处理，旧例外空时段脏行安全跳过")
    void saveExceptionBatchEmptySlotsAndDirtySlotRow() {
        LocalDate date = BookingRules.today().plusDays(6);
        TutorScheduleExceptionEntity dirtySlot = exceptionEntity(92L, date, null, false, null);
        when(ruleMapper.selectList(any())).thenReturn(new ArrayList<>());
        when(exceptionMapper.selectList(any())).thenReturn(java.util.Arrays.asList(null, dirtySlot));
        when(exceptionMapper.countUpcomingActiveOrders(anyLong(), any(), any())).thenReturn(new ArrayList<>());

        service.saveExceptionBatch(TUTOR_ID, batchDto(date.toString(), date.toString(), Collections.emptyList(), true, null));

        verify(exceptionMapper, times(4)).insert(any(TutorScheduleExceptionEntity.class));
        verifyNoInteractions(appointmentMapper, waitlistMapper, messageService);
    }

    @Test
    @DisplayName("清理过期例外：按老师/全局删除并返回条数，0条安全")
    void cleanupExpiredExceptionsBranches() {
        when(exceptionMapper.delete(any())).thenReturn(3, 0);

        assertEquals(3, service.cleanupExpiredExceptions(TUTOR_ID));
        assertEquals(0, service.cleanupExpiredExceptions(null));
        verify(exceptionMapper, times(2)).delete(any());
    }

    @Test
    @DisplayName("定时清理过期例外：正常调用并吞掉异常不外抛")
    void scheduledCleanupExpiredExceptionsBranches() {
        when(exceptionMapper.delete(any())).thenReturn(1).thenThrow(new RuntimeException("db"));

        service.scheduledCleanupExpiredExceptions();
        service.scheduledCleanupExpiredExceptions();
        verify(exceptionMapper, times(2)).delete(any());
    }

    @Test
    @DisplayName("停课通知列表查询返回 null：按空安全处理，不通知")
    void saveExceptionNullDispatchLists() {
        LocalDate date = BookingRules.today().plusDays(8);
        when(ruleMapper.selectList(any())).thenReturn(null);
        when(exceptionMapper.selectList(any())).thenReturn(null);
        when(exceptionMapper.selectOne(any())).thenReturn(null);
        when(exceptionMapper.countUpcomingActiveOrders(anyLong(), any(), any())).thenReturn(null);
        when(appointmentMapper.selectList(any())).thenReturn(null);
        when(waitlistMapper.selectActiveBySlot(TUTOR_ID, date, S2)).thenReturn(null);

        service.saveException(TUTOR_ID, exceptionDto(date.toString(), S2, false, null));

        verify(appointmentMapper).selectList(any(LambdaQueryWrapper.class));
        verify(waitlistMapper).selectActiveBySlot(TUTOR_ID, date, S2);
        verifyNoInteractions(messageService);
    }
}
