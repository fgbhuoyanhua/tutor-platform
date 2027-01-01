package com.tutor.platform.service.impl;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.tutor.platform.common.CacheEvictor;
import com.tutor.platform.config.TeachTimeoutProperties;
import com.tutor.platform.entity.AppointmentEntity;
import com.tutor.platform.entity.MessageEntity;
import com.tutor.platform.mapper.AppointmentMapper;
import com.tutor.platform.mapper.MessageMapper;
import com.tutor.platform.mapper.SubjectMapper;
import com.tutor.platform.mapper.UserMapper;
import com.tutor.platform.service.GovernanceService;
import com.tutor.platform.service.MessageService;
import com.tutor.platform.service.TeachingTimeoutService.ScanResult;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * 授课中超时扫描 TeachingTimeoutServiceImpl 单测：
 * 三阶段幂等、阈值边界、null 回退、单条异常隔离、消息失败不回滚、通知可被 relatedOrderNo 正则解析。
 */
class TeachingTimeoutServiceImplTest {

    private static final Long ORDER_ID = 9901L;
    private static final Long STUDENT_ID = 101L;
    private static final Long TUTOR_ID = 201L;
    private static final String ORDER_NO = "20261226990001";

    private AppointmentMapper appointmentMapper;
    private UserMapper userMapper;
    private SubjectMapper subjectMapper;
    private MessageService messageService;
    private GovernanceService governanceService;
    private CacheEvictor cacheEvictor;
    private TeachTimeoutProperties props;
    private TeachingTimeoutServiceImpl service;

    private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 26, 12, 0, 0);

    @BeforeAll
    static void initMybatisPlusCache() {
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), ""),
                MessageEntity.class);
    }

    @BeforeEach
    void setUp() {
        appointmentMapper = mock(AppointmentMapper.class);
        userMapper = mock(UserMapper.class);
        subjectMapper = mock(SubjectMapper.class);
        messageService = mock(MessageService.class);
        governanceService = mock(GovernanceService.class);
        cacheEvictor = mock(CacheEvictor.class);
        props = new TeachTimeoutProperties();
        props.setEnabled(true);
        service = new TeachingTimeoutServiceImpl(appointmentMapper, userMapper, subjectMapper,
                messageService, governanceService, cacheEvictor, props);
    }

    private AppointmentEntity teachingOrder(LocalDateTime start, LocalDateTime createTime, Integer finishRemindCount) {
        AppointmentEntity o = new AppointmentEntity();
        o.setId(ORDER_ID);
        o.setOrderNo(ORDER_NO);
        o.setStudentId(STUDENT_ID);
        o.setTutorId(TUTOR_ID);
        o.setSubjectId(1L);
        o.setAppointDate(LocalDate.of(2026, 12, 20));
        o.setTimeSlot("09:00-11:00");
        o.setTotalPrice(new BigDecimal("120.00"));
        o.setStatus(2);
        o.setStartTime(start);
        o.setCreateTime(createTime);
        o.setFinishRemindCount(finishRemindCount);
        o.setRemindCount(3); // 故意设置待确认提醒计数为 3，验证授课超时绝不复用/污染它
        return o;
    }

    // ==================== 开关与定时入口 ====================

    @Test
    @DisplayName("enabled=false 时 scheduledScan 和 scanOnce 都直接返回，不查库不发消息")
    void disabledReturnsImmediately() {
        props.setEnabled(false);
        service.scheduledScan();
        ScanResult r = service.scanOnce(NOW);
        assertEquals(0, r.scanned());
        assertEquals(0, r.failed());
        verifyNoInteractions(appointmentMapper, messageService, governanceService, cacheEvictor);
    }

    @Test
    @DisplayName("scheduledScan：正常委托 scanOnce；内部查询异常被捕获记录不外抛")
    void scheduledScanDelegatesAndSwallows() {
        when(appointmentMapper.selectTeachingTimeoutBefore(any(), anyInt()))
                .thenThrow(new RuntimeException("db down"));
        // scanOnce 内部捕获查询异常，scheduledScan 不向外抛
        service.scheduledScan();
        verify(appointmentMapper).selectTeachingTimeoutBefore(any(), eq(200));

        org.mockito.Mockito.reset(appointmentMapper);
        when(appointmentMapper.selectTeachingTimeoutBefore(any(), anyInt())).thenReturn(List.of());
        service.scheduledScan();
        verify(appointmentMapper, times(1)).selectTeachingTimeoutBefore(any(), eq(200));

        // 覆盖 scheduledScan 最外层 catch：即使 scanOnce 抛出未预期异常也不会让调度线程退出
        TeachingTimeoutServiceImpl spyService = org.mockito.Mockito.spy(service);
        org.mockito.Mockito.doThrow(new RuntimeException("unexpected boom")).when(spyService).scanOnce(any());
        spyService.scheduledScan();
        org.mockito.Mockito.verify(spyService).scanOnce(any());
    }

    // ==================== 查询边界与空值 ====================

    @Test
    @DisplayName("查询抛异常返回 failed=1；查询返回 null/空列表返回 empty，不抛错")
    void queryExceptionNullAndEmpty() {
        when(appointmentMapper.selectTeachingTimeoutBefore(any(), anyInt()))
                .thenThrow(new IllegalStateException("sql error"));
        ScanResult err = service.scanOnce(NOW);
        assertEquals(0, err.scanned());
        assertEquals(1, err.failed());
        verifyNoInteractions(messageService, governanceService, cacheEvictor);

        org.mockito.Mockito.reset(appointmentMapper);
        when(appointmentMapper.selectTeachingTimeoutBefore(any(), anyInt())).thenReturn(null);
        assertEquals(0, service.scanOnce(NOW).scanned());

        when(appointmentMapper.selectTeachingTimeoutBefore(any(), anyInt())).thenReturn(List.of());
        assertEquals(ScanResult.empty(), service.scanOnce(NOW));
    }

    @Test
    @DisplayName("scanOnce(null) 使用当前时间；候选门槛取 remind-after，limit 取 batchSize")
    void nullNowAndCandidateWindow() {
        props.setBatchSize(37);
        props.setRemindAfter(Duration.ofDays(3));
        when(appointmentMapper.selectTeachingTimeoutBefore(any(), anyInt())).thenReturn(List.of());

        LocalDateTime before = LocalDateTime.now();
        service.scanOnce(null);
        LocalDateTime after = LocalDateTime.now();

        ArgumentCaptor<LocalDateTime> deadlineCap = ArgumentCaptor.forClass(LocalDateTime.class);
        verify(appointmentMapper).selectTeachingTimeoutBefore(deadlineCap.capture(), eq(37));
        LocalDateTime actualDeadline = deadlineCap.getValue();
        assertFalse(actualDeadline.isBefore(before.minusDays(3)));
        assertFalse(actualDeadline.isAfter(after.minusDays(3)));
    }

    @Test
    @DisplayName("列表混入 null 订单：计入 failed 但不影响同批其他正常订单")
    void nullElementInListDoesNotBreakBatch() {
        AppointmentEntity ok = teachingOrder(NOW.minusDays(4), NOW.minusDays(4), 0);
        List<AppointmentEntity> list = Arrays.asList(null, ok);
        when(appointmentMapper.selectTeachingTimeoutBefore(any(), anyInt())).thenReturn(list);
        when(appointmentMapper.markFinishRemindIfLower(ORDER_ID, 1, NOW)).thenReturn(1);

        ScanResult r = service.scanOnce(NOW);
        assertEquals(2, r.scanned());
        assertEquals(1, r.failed());
        assertEquals(1, r.remindedT1());
        verify(messageService, times(1)).send(eq(0L), eq(STUDENT_ID), eq(3), anyString());
    }

    // ==================== 阶段边界与幂等 ====================

    @Test
    @DisplayName("阈值边界精确断言：T1/T2/T3 恰好满视为到期，早 1 秒不到期，晚 1 秒到期")
    void exactThresholdBoundaries() {
        LocalDateTime start = LocalDateTime.of(2026, 12, 1, 8, 0, 0);
        AppointmentEntity o = teachingOrder(start, start, 0);
        when(appointmentMapper.selectTeachingTimeoutBefore(any(), anyInt())).thenReturn(List.of(o));

        // T1：早 1 秒不发；恰好等于发；晚 1 秒发
        assertEquals(0, service.scanOnce(start.plusDays(3).minusSeconds(1)).remindedT1());
        when(appointmentMapper.markFinishRemindIfLower(eq(ORDER_ID), eq(1), any())).thenReturn(1);
        assertEquals(1, service.scanOnce(start.plusDays(3)).remindedT1());
        assertEquals(1, service.scanOnce(start.plusDays(3).plusSeconds(1)).remindedT1());

        // T2：计数已为 1 的前提下，早 1 秒不发、恰好等于发、晚 1 秒发
        o.setFinishRemindCount(1);
        when(appointmentMapper.markFinishRemindIfLower(eq(ORDER_ID), eq(2), any())).thenReturn(1);
        assertEquals(0, service.scanOnce(start.plusDays(7).minusSeconds(1)).escalatedT2());
        assertEquals(1, service.scanOnce(start.plusDays(7)).escalatedT2());
        assertEquals(1, service.scanOnce(start.plusDays(7).plusSeconds(1)).escalatedT2());

        // T3：计数已为 2 的前提下，早 1 秒不完成、恰好等于完成
        o.setFinishRemindCount(2);
        when(appointmentMapper.finishTeachingIfTimeout(eq(ORDER_ID), any())).thenReturn(1);
        assertEquals(0, service.scanOnce(start.plusDays(14).minusSeconds(1)).autoFinished());
        assertEquals(1, service.scanOnce(start.plusDays(14)).autoFinished());
    }

    @Test
    @DisplayName("非授课中/null 状态/null 开始与创建时间均安全跳过；各档提醒计数已到位不重复发")
    void statusAndCountGuards() {
        AppointmentEntity notTeaching1 = teachingOrder(NOW.minusDays(20), NOW.minusDays(20), 0);
        notTeaching1.setStatus(3);
        AppointmentEntity notTeaching2 = teachingOrder(NOW.minusDays(20), NOW.minusDays(20), 0);
        notTeaching2.setStatus(null);
        AppointmentEntity noTime = teachingOrder(null, null, 0);
        AppointmentEntity t3CountDone = teachingOrder(NOW.minusDays(20), NOW.minusDays(20), 3);
        AppointmentEntity t2CountDone = teachingOrder(NOW.minusDays(8), NOW.minusDays(8), 2);
        AppointmentEntity t1CountDone = teachingOrder(NOW.minusDays(4), NOW.minusDays(4), 1);
        // t1CountDone 未满 7 天但 count=1 → 不再发 T1
        t1CountDone.setStartTime(NOW.minusDays(4));

        when(appointmentMapper.selectTeachingTimeoutBefore(any(), anyInt())).thenReturn(
                List.of(notTeaching1, notTeaching2, noTime, t3CountDone, t2CountDone, t1CountDone));
        ScanResult r = service.scanOnce(NOW);
        assertEquals(6, r.scanned());
        assertEquals(0, r.remindedT1());
        assertEquals(0, r.escalatedT2());
        assertEquals(0, r.autoFinished());
        assertEquals(0, r.failed());
        verifyNoInteractions(messageService, governanceService, cacheEvictor);
    }

    @Test
    @DisplayName("start_time 为 null 时回退 create_time 起算，finishRemindCount 为 null 按 0 处理")
    void nullStartTimeFallbackToCreateTime() {
        LocalDateTime createTime = NOW.minusDays(4);
        AppointmentEntity o = teachingOrder(null, createTime, null);
        when(appointmentMapper.selectTeachingTimeoutBefore(any(), anyInt())).thenReturn(List.of(o));
        when(appointmentMapper.markFinishRemindIfLower(ORDER_ID, 1, NOW)).thenReturn(1);

        ScanResult r = service.scanOnce(NOW);
        assertEquals(1, r.remindedT1());
        verify(appointmentMapper).markFinishRemindIfLower(ORDER_ID, 1, NOW);
        ArgumentCaptor<String> contentCap = ArgumentCaptor.forClass(String.class);
        verify(messageService).send(eq(0L), eq(STUDENT_ID), eq(3), contentCap.capture());
        assertTrue(contentCap.getValue().contains("订单号：" + ORDER_NO));
        assertTrue(contentCap.getValue().contains(String.valueOf(createTime)));
        assertNull(o.getFinishRemindCount(), "服务不改实体内存值，完全依赖数据库条件更新");
    }

    // ==================== T1 ====================

    @Test
    @DisplayName("T1：只提醒学生一次（含订单号、开始时间、确认与异议提示），不通知老师不扣分；条件更新失败不发")
    void t1RemindsStudentOnlyOnceAndOnlyOnSuccess() {
        AppointmentEntity o = teachingOrder(NOW.minusDays(3), NOW.minusDays(3), 0);
        when(appointmentMapper.selectTeachingTimeoutBefore(any(), anyInt())).thenReturn(List.of(o));

        // 第一次：条件更新成功 -> 发 1 条给学生的系统通知
        when(appointmentMapper.markFinishRemindIfLower(ORDER_ID, 1, NOW)).thenReturn(1);
        ScanResult r1 = service.scanOnce(NOW);
        assertEquals(1, r1.remindedT1());
        ArgumentCaptor<String> contentCap = ArgumentCaptor.forClass(String.class);
        verify(messageService, times(1)).send(eq(0L), eq(STUDENT_ID), eq(3), contentCap.capture());
        String msg = contentCap.getValue();
        assertTrue(msg.contains("订单号：" + ORDER_NO));
        assertTrue(msg.contains("开始时间："));
        assertTrue(msg.contains("我的订单"));
        assertTrue(msg.contains("暂勿确认"));
        verify(messageService, never()).send(anyLong(), eq(TUTOR_ID), anyInt(), anyString());
        verify(governanceService, never()).onOrderFinished(anyLong());
        assertEquals(Integer.valueOf(3), o.getRemindCount(), "绝不碰待确认 remind_count");

        // 第二次模拟重复扫描（计数已被置 1，nextStage 不再返回 1）
        o.setFinishRemindCount(1);
        ScanResult r2 = service.scanOnce(NOW);
        assertEquals(0, r2.remindedT1());
        verify(messageService, times(1)).send(anyLong(), anyLong(), anyInt(), anyString());
    }

    @Test
    @DisplayName("T1：条件更新返回 0（并发已被处理）不发消息")
    void t1ConditionalUpdateZeroSendsNothing() {
        AppointmentEntity o = teachingOrder(NOW.minusDays(3), NOW.minusDays(3), 0);
        when(appointmentMapper.selectTeachingTimeoutBefore(any(), anyInt())).thenReturn(List.of(o));
        when(appointmentMapper.markFinishRemindIfLower(ORDER_ID, 1, NOW)).thenReturn(0);
        ScanResult r = service.scanOnce(NOW);
        assertEquals(0, r.remindedT1());
        verifyNoInteractions(messageService);
    }

    // ==================== T2 ====================

    @Test
    @DisplayName("T2：满 7 天未确认置计数 2 并通知学生已转管理员，只发一次；条件更新 0 不发")
    void t2EscalatesToAdminOnce() {
        AppointmentEntity o = teachingOrder(NOW.minusDays(8), NOW.minusDays(8), 1);
        when(appointmentMapper.selectTeachingTimeoutBefore(any(), anyInt())).thenReturn(List.of(o));
        when(appointmentMapper.markFinishRemindIfLower(ORDER_ID, 2, NOW)).thenReturn(1);

        ScanResult r1 = service.scanOnce(NOW);
        assertEquals(1, r1.escalatedT2());
        ArgumentCaptor<String> cap = ArgumentCaptor.forClass(String.class);
        verify(messageService, times(1)).send(eq(0L), eq(STUDENT_ID), eq(3), cap.capture());
        assertTrue(cap.getValue().contains("订单号：" + ORDER_NO));
        assertTrue(cap.getValue().contains("转管理员跟进"));
        verify(messageService, never()).send(anyLong(), eq(TUTOR_ID), anyInt(), anyString());
        verify(governanceService, never()).onOrderFinished(anyLong());

        // 计数已 2，重复扫描不再发
        o.setFinishRemindCount(2);
        assertEquals(0, service.scanOnce(NOW).escalatedT2());
        verify(messageService, times(1)).send(anyLong(), anyLong(), anyInt(), anyString());

        // 条件更新返回 0 的场景（新订单同样阈值但并发更新失败）
        o.setFinishRemindCount(1);
        when(appointmentMapper.markFinishRemindIfLower(ORDER_ID, 2, NOW)).thenReturn(0);
        assertEquals(0, service.scanOnce(NOW).escalatedT2());
        verify(messageService, times(1)).send(anyLong(), anyLong(), anyInt(), anyString());
    }

    @Test
    @DisplayName("durationText 各粒度（天/小时/分钟/秒/非正数兜底 1 秒）文案正确输出")
    void durationTextGranularityBranches() {
        AppointmentEntity o = teachingOrder(NOW.minusDays(2), NOW.minusDays(2), 1);
        when(appointmentMapper.selectTeachingTimeoutBefore(any(), anyInt())).thenReturn(List.of(o));
        when(appointmentMapper.markFinishRemindIfLower(eq(ORDER_ID), eq(2), any())).thenReturn(1);

        Duration[] durations = {Duration.ofDays(3), Duration.ofHours(25), Duration.ofMinutes(90), Duration.ofSeconds(45), Duration.ofSeconds(-10)};
        String[] expected = {"3 天", "25 小时", "90 分钟", "45 秒", "1 秒"};
        for (int i = 0; i < durations.length; i++) {
            o.setStartTime(NOW.minusDays(2)); // 保证超过 interventionAfter 且小于 autoFinishAfter(14d) 需分别控制
            props.setInterventionAfter(durations[i]);
            // 确保 start + interventionAfter <= NOW 且 start + autoFinishAfter > NOW（3 天时长除外单独设置）
            if (durations[i].toDays() >= 3) {
                o.setStartTime(NOW.minusDays(4)); // 4 天前 > 3 天且 < 7 天（若 interventionAfter=3d 则 4d >= 3d 触发 T2）
            } else {
                o.setStartTime(NOW.minusDays(2));
            }
            o.setFinishRemindCount(1);
            ArgumentCaptor<String> cap = ArgumentCaptor.forClass(String.class);
            service.scanOnce(NOW);
            verify(messageService, org.mockito.Mockito.atLeastOnce()).send(eq(0L), eq(STUDENT_ID), eq(3), cap.capture());
            List<String> all = cap.getAllValues();
            String last = all.get(all.size() - 1);
            assertTrue(last.contains(expected[i]), "期望文案包含 " + expected[i] + "，实际：" + last);
        }
    }

    // ==================== T3 ====================

    @Test
    @DisplayName("T3：CAS 成功 → 信用+1 一次、清看板缓存、双方各收到含订单号的通知、不触发违规；下轮不再处理")
    void t3AutoFinishSuccessSideEffectsOnce() {
        AppointmentEntity o = teachingOrder(NOW.minusDays(15), NOW.minusDays(15), 2);
        when(appointmentMapper.selectTeachingTimeoutBefore(any(), anyInt())).thenReturn(List.of(o));
        when(appointmentMapper.finishTeachingIfTimeout(ORDER_ID, NOW)).thenReturn(1);

        ScanResult r1 = service.scanOnce(NOW);
        assertEquals(1, r1.autoFinished());
        verify(governanceService, times(1)).onOrderFinished(TUTOR_ID);
        verify(cacheEvictor, times(1)).evictDashboard(TUTOR_ID);
        verifyNoMoreCreditOrViolation();

        ArgumentCaptor<String> toStu = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<String> toTut = ArgumentCaptor.forClass(String.class);
        verify(messageService).send(eq(0L), eq(STUDENT_ID), eq(3), toStu.capture());
        verify(messageService).send(eq(0L), eq(TUTOR_ID), eq(3), toTut.capture());
        assertTrue(toStu.getValue().contains("订单号：" + ORDER_NO));
        assertTrue(toStu.getValue().contains("自动确认完成"));
        assertTrue(toStu.getValue().contains("评价"));
        assertTrue(toTut.getValue().contains("订单号：" + ORDER_NO));
        assertTrue(toTut.getValue().contains("长期未确认"));

        // 重复扫描（数据库已 status=3 不会被查出；即便旧快照再传一次，CAS 返回 0 也不重复加分）
        when(appointmentMapper.finishTeachingIfTimeout(ORDER_ID, NOW)).thenReturn(0);
        ScanResult r2 = service.scanOnce(NOW);
        assertEquals(0, r2.autoFinished());
        verify(governanceService, times(1)).onOrderFinished(anyLong());
        verify(messageService, times(2)).send(anyLong(), anyLong(), anyInt(), anyString());
    }

    private void verifyNoMoreCreditOrViolation() {
        // governanceService 只允许调用 onOrderFinished 一次，绝不 recordViolation
        verify(governanceService, times(1)).onOrderFinished(anyLong());
        org.mockito.Mockito.verifyNoMoreInteractions(governanceService);
    }

    @Test
    @DisplayName("T3：CAS 返回 0（学生/管理员刚完成）→ 不加分、不清缓存、不发消息")
    void t3CasZeroNoSideEffects() {
        AppointmentEntity o = teachingOrder(NOW.minusDays(15), NOW.minusDays(15), 2);
        when(appointmentMapper.selectTeachingTimeoutBefore(any(), anyInt())).thenReturn(List.of(o));
        when(appointmentMapper.finishTeachingIfTimeout(ORDER_ID, NOW)).thenReturn(0);

        ScanResult r = service.scanOnce(NOW);
        assertEquals(0, r.autoFinished());
        verifyNoInteractions(governanceService, cacheEvictor, messageService);
    }

    @Test
    @DisplayName("异常隔离与消息降级：单条处理异常计入 failed 不影响后续；消息/信用/缓存异常不回滚已完成的 T3")
    void perOrderExceptionIsolationAndSafeSideEffects() {
        AppointmentEntity bad = teachingOrder(NOW.minusDays(4), NOW.minusDays(4), 0);
        bad.setId(1111L);
        AppointmentEntity goodT3 = teachingOrder(NOW.minusDays(16), NOW.minusDays(16), 2);
        goodT3.setId(2222L);
        goodT3.setOrderNo("20261226990002");

        when(appointmentMapper.selectTeachingTimeoutBefore(any(), anyInt())).thenReturn(List.of(bad, goodT3));
        when(appointmentMapper.markFinishRemindIfLower(eq(1111L), eq(1), any())).thenThrow(new RuntimeException("update fail"));
        when(appointmentMapper.finishTeachingIfTimeout(eq(2222L), any())).thenReturn(1);
        // 信用分异常 + 缓存异常 + 学生消息异常都不能影响订单完成计数与老师通知流程
        doThrow(new RuntimeException("credit fail")).when(governanceService).onOrderFinished(TUTOR_ID);
        doThrow(new RuntimeException("redis fail")).when(cacheEvictor).evictDashboard(TUTOR_ID);
        doThrow(new RuntimeException("msg fail")).when(messageService).send(eq(0L), eq(STUDENT_ID), eq(3), anyString());

        ScanResult r = service.scanOnce(NOW);
        assertEquals(2, r.scanned());
        assertEquals(1, r.failed());
        assertEquals(1, r.autoFinished());
        verify(governanceService).onOrderFinished(TUTOR_ID);
        verify(cacheEvictor).evictDashboard(TUTOR_ID);
        verify(messageService).send(eq(0L), eq(TUTOR_ID), eq(3), anyString());
    }

    @Test
    @DisplayName("T1/T2 消息发送异常被 safeSend 吞掉，不抛出也不计处理失败")
    void t1T2MessageFailureSwallowed() {
        AppointmentEntity o = teachingOrder(NOW.minusDays(3), NOW.minusDays(3), 0);
        when(appointmentMapper.selectTeachingTimeoutBefore(any(), anyInt())).thenReturn(List.of(o));
        when(appointmentMapper.markFinishRemindIfLower(ORDER_ID, 1, NOW)).thenReturn(1);
        doThrow(new RuntimeException("msg down")).when(messageService).send(anyLong(), anyLong(), anyInt(), anyString());

        ScanResult r = service.scanOnce(NOW);
        assertEquals(1, r.remindedT1());
        assertEquals(0, r.failed());
    }

    // ==================== 与 MessageServiceImpl 正则解析真实联动 ====================

    @Test
    @DisplayName("T1/T2/T3 所有通知正文均可被 MessageServiceImpl.listByUser 解析出正确 relatedOrderNo，且长度 < 500")
    void notificationsParseRelatedOrderNoThroughRealMessageService() {
        List<String> produced = new ArrayList<>();

        // 依次触发 T1、T2、T3（T3 学生+老师两条）
        AppointmentEntity o = teachingOrder(NOW.minusDays(3), NOW.minusDays(3), 0);
        when(appointmentMapper.selectTeachingTimeoutBefore(any(), anyInt())).thenReturn(List.of(o));
        when(appointmentMapper.markFinishRemindIfLower(eq(ORDER_ID), anyInt(), any())).thenAnswer(inv -> {
            o.setFinishRemindCount(inv.getArgument(1));
            return 1;
        });
        when(appointmentMapper.finishTeachingIfTimeout(eq(ORDER_ID), any())).thenAnswer(inv -> {
            o.setStatus(3);
            return 1;
        });
        org.mockito.Mockito.doAnswer(inv -> {
            produced.add(inv.getArgument(3));
            return null;
        }).when(messageService).send(anyLong(), anyLong(), anyInt(), anyString());

        service.scanOnce(NOW);                    // T1
        o.setStartTime(NOW.minusDays(8)); o.setStatus(2); o.setFinishRemindCount(1);
        service.scanOnce(NOW);                    // T2
        o.setStartTime(NOW.minusDays(15)); o.setStatus(2); o.setFinishRemindCount(2);
        service.scanOnce(NOW);                    // T3

        assertEquals(4, produced.size(), "应产出 T1 一条、T2 一条、T3 双方两条");

        // 把捕获的真实通知文本交给真实 MessageServiceImpl.listByUser 走正则解析
        List<MessageEntity> rows = produced.stream().map(text -> {
            assertTrue(text.length() < 500, "通知长度需小于 500 字列宽，防止截断");
            MessageEntity m = new MessageEntity();
            m.setType(3);
            m.setFromId(0L);
            m.setToId(STUDENT_ID);
            m.setContent(text);
            return m;
        }).collect(java.util.stream.Collectors.toList());

        MessageMapper msgMapper = mock(MessageMapper.class);
        when(msgMapper.selectList(any())).thenReturn(rows);
        MessageServiceImpl realMsgService = new MessageServiceImpl(msgMapper,
                mock(UserMapper.class), mock(com.tutor.platform.mapper.TutorMapper.class), mock(SubjectMapper.class),
                mock(com.tutor.platform.realtime.RealtimeEventPublisher.class));

        List<MessageEntity> listed = realMsgService.listByUser(STUDENT_ID);
        assertEquals(4, listed.size());
        for (MessageEntity m : listed) {
            assertEquals(ORDER_NO, m.getRelatedOrderNo(), "通知必须能被解析出关联订单号：" + m.getContent());
        }
    }
}
