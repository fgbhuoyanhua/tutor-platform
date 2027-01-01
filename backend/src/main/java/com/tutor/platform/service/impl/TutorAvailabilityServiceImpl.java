package com.tutor.platform.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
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
import com.tutor.platform.service.TutorAvailabilityService;
import com.tutor.platform.vo.TutorAvailabilityExceptionVO;
import com.tutor.platform.vo.TutorAvailabilityRuleVO;
import com.tutor.platform.vo.TutorAvailabilityVO;
import com.tutor.platform.vo.TutorSlotVO;
import com.tutor.platform.vo.TutorUpcomingActiveOrderVO;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 教师可授课时间管理（一期）实现
 * 规则优先级：日期例外 > 周模板（存在任意模板行=已配置） > 默认全部可授课(true)
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class TutorAvailabilityServiceImpl implements TutorAvailabilityService {

    private static final int RULE_COUNT = 28;
    private static final int MAX_NOTE_LENGTH = 100;
    private static final int MAX_RANGE_DAYS = BookingRules.MAX_ADVANCE_DAYS;
    private static final List<Integer> ACTIVE_ORDER_STATUS = Arrays.asList(0, 1, 2);

    private final TutorAvailabilityRuleMapper ruleMapper;
    private final TutorScheduleExceptionMapper exceptionMapper;
    private final UserMapper userMapper;
    private final AppointmentMapper appointmentMapper;
    private final WaitlistMapper waitlistMapper;
    private final MessageService messageService;

    @Override
    public TutorAvailabilityVO getMyAvailability(Long tutorUserId) {
        return buildVO(tutorUserId);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public TutorAvailabilityVO saveMyAvailability(Long tutorUserId, TutorAvailabilitySaveDTO dto) {
        List<TutorAvailabilityRuleEntity> entities = validateAndBuildRules(tutorUserId, dto);
        LocalDate today = BookingRules.today();
        LocalDate max = today.plusDays(MAX_RANGE_DAYS);
        // 保存前先算旧生效结果（周模板 + 例外覆盖），用于识别“本次新变成不可授课”的时段
        List<TutorAvailabilityRuleEntity> oldRules = safeList(ruleMapper.selectList(new LambdaQueryWrapper<TutorAvailabilityRuleEntity>()
                .eq(TutorAvailabilityRuleEntity::getTutorId, tutorUserId)));
        List<TutorScheduleExceptionEntity> exRows = safeList(exceptionMapper.selectList(new LambdaQueryWrapper<TutorScheduleExceptionEntity>()
                .eq(TutorScheduleExceptionEntity::getTutorId, tutorUserId)
                .between(TutorScheduleExceptionEntity::getExceptionDate, today, max)));
        Map<String, Boolean> exceptionMap = indexExceptions(exRows);
        Map<String, Boolean> oldEffective = computeEffective(today, max, indexRules(oldRules), !oldRules.isEmpty(), exceptionMap);
        ruleMapper.delete(new LambdaQueryWrapper<TutorAvailabilityRuleEntity>()
                .eq(TutorAvailabilityRuleEntity::getTutorId, tutorUserId));
        Map<String, Boolean> newRuleMap = new HashMap<>();
        for (TutorAvailabilityRuleEntity entity : entities) {
            ruleMapper.insert(entity);
            newRuleMap.put(entity.getWeekday() + "|" + entity.getTimeSlot(), Boolean.TRUE.equals(entity.getEnabled()));
        }
        Map<String, Boolean> newEffective = computeEffective(today, max, newRuleMap, true, exceptionMap);
        dispatchScheduleChange(tutorUserId, diffNewlyUnavailable(oldEffective, newEffective));
        return buildVO(tutorUserId);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public TutorAvailabilityVO saveException(Long tutorUserId, TutorAvailabilityExceptionDTO dto) {
        if (dto == null) {
            throw new BizException(400, "请求参数不能为空");
        }
        LocalDate date = requireExceptionDate(parseDate(dto.getDate(), "日期不能为空"));
        String slot = BookingRules.requireValidSlot(dto.getTimeSlot());
        if (dto.getAvailable() == null) {
            throw new BizException(400, "available不能为空");
        }
        String note = normalizeNote(dto.getNote());
        LocalDate today = BookingRules.today();
        LocalDate max = today.plusDays(MAX_RANGE_DAYS);
        List<TutorAvailabilityRuleEntity> ruleRows = safeList(ruleMapper.selectList(new LambdaQueryWrapper<TutorAvailabilityRuleEntity>()
                .eq(TutorAvailabilityRuleEntity::getTutorId, tutorUserId)));
        List<TutorScheduleExceptionEntity> exRows = safeList(exceptionMapper.selectList(new LambdaQueryWrapper<TutorScheduleExceptionEntity>()
                .eq(TutorScheduleExceptionEntity::getTutorId, tutorUserId)
                .between(TutorScheduleExceptionEntity::getExceptionDate, today, max)));
        Map<String, Boolean> ruleMap = indexRules(ruleRows);
        boolean configured = !ruleRows.isEmpty();
        Map<String, Boolean> oldExMap = indexExceptions(exRows);
        Map<String, Boolean> oldEffective = computeEffective(today, max, ruleMap, configured, oldExMap);
        TutorScheduleExceptionEntity existing = findException(tutorUserId, date, slot);
        if (existing != null) {
            existing.setAvailable(dto.getAvailable());
            existing.setNote(note);
            exceptionMapper.updateById(existing);
        } else {
            TutorScheduleExceptionEntity entity = new TutorScheduleExceptionEntity();
            entity.setTutorId(tutorUserId);
            entity.setExceptionDate(date);
            entity.setTimeSlot(slot);
            entity.setAvailable(dto.getAvailable());
            entity.setNote(note);
            try {
                exceptionMapper.insert(entity);
            } catch (DuplicateKeyException e) {
                // 并发下同 (tutor,date,slot) 唯一键冲突：转为更新，保证 upsert 幂等
                TutorScheduleExceptionEntity concurrent = findException(tutorUserId, date, slot);
                if (concurrent == null) {
                    throw new BizException(500, "保存例外失败，请重试");
                }
                concurrent.setAvailable(dto.getAvailable());
                concurrent.setNote(note);
                exceptionMapper.updateById(concurrent);
            }
        }
        Map<String, Boolean> newExMap = new HashMap<>(oldExMap);
        newExMap.put(date + "|" + slot, dto.getAvailable());
        Map<String, Boolean> newEffective = computeEffective(today, max, ruleMap, configured, newExMap);
        dispatchScheduleChange(tutorUserId, diffNewlyUnavailable(oldEffective, newEffective));
        return buildVO(tutorUserId);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public TutorAvailabilityVO saveExceptionBatch(Long tutorUserId, TutorAvailabilityBatchExceptionDTO dto) {
        if (dto == null) {
            throw new BizException(400, "请求参数不能为空");
        }
        LocalDate start = requireExceptionDate(parseDate(dto.getStartDate(), "开始日期不能为空"));
        LocalDate end = requireExceptionDate(parseDate(dto.getEndDate(), "结束日期不能为空"));
        if (start.isAfter(end)) {
            throw new BizException(400, "开始日期不能晚于结束日期");
        }
        if (dto.getAvailable() == null) {
            throw new BizException(400, "available不能为空");
        }
        String note = normalizeNote(dto.getNote());
        List<String> slots = resolveBatchSlots(dto.getTimeSlots());
        LocalDate today = BookingRules.today();
        LocalDate max = today.plusDays(MAX_RANGE_DAYS);
        List<TutorAvailabilityRuleEntity> ruleRows = safeList(ruleMapper.selectList(new LambdaQueryWrapper<TutorAvailabilityRuleEntity>()
                .eq(TutorAvailabilityRuleEntity::getTutorId, tutorUserId)));
        List<TutorScheduleExceptionEntity> exRows = safeList(exceptionMapper.selectList(new LambdaQueryWrapper<TutorScheduleExceptionEntity>()
                .eq(TutorScheduleExceptionEntity::getTutorId, tutorUserId)
                .between(TutorScheduleExceptionEntity::getExceptionDate, today, max)));
        Map<String, Boolean> ruleMap = indexRules(ruleRows);
        boolean configured = !ruleRows.isEmpty();
        Map<String, Boolean> oldExMap = indexExceptions(exRows);
        Map<String, Boolean> oldEffective = computeEffective(today, max, ruleMap, configured, oldExMap);
        Map<String, TutorScheduleExceptionEntity> existingMap = new HashMap<>();
        for (TutorScheduleExceptionEntity row : exRows) {
            if (row != null && row.getExceptionDate() != null && row.getTimeSlot() != null) {
                existingMap.put(row.getExceptionDate() + "|" + row.getTimeSlot(), row);
            }
        }
        Map<String, Boolean> newExMap = new HashMap<>(oldExMap);
        for (LocalDate d = start; !d.isAfter(end); d = d.plusDays(1)) {
            for (String slot : slots) {
                String key = d + "|" + slot;
                TutorScheduleExceptionEntity existing = existingMap.get(key);
                if (existing != null) {
                    existing.setAvailable(dto.getAvailable());
                    existing.setNote(note);
                    exceptionMapper.updateById(existing);
                } else {
                    TutorScheduleExceptionEntity entity = new TutorScheduleExceptionEntity();
                    entity.setTutorId(tutorUserId);
                    entity.setExceptionDate(d);
                    entity.setTimeSlot(slot);
                    entity.setAvailable(dto.getAvailable());
                    entity.setNote(note);
                    try {
                        exceptionMapper.insert(entity);
                    } catch (DuplicateKeyException e) {
                        // 并发下同 (tutor,date,slot) 唯一键冲突：转为更新，保证批量 upsert 幂等
                        TutorScheduleExceptionEntity concurrent = findException(tutorUserId, d, slot);
                        if (concurrent == null) {
                            throw new BizException(500, "批量保存例外失败，请重试");
                        }
                        concurrent.setAvailable(dto.getAvailable());
                        concurrent.setNote(note);
                        exceptionMapper.updateById(concurrent);
                    }
                    existingMap.put(key, entity);
                }
                newExMap.put(key, dto.getAvailable());
            }
        }
        Map<String, Boolean> newEffective = computeEffective(today, max, ruleMap, configured, newExMap);
        dispatchScheduleChange(tutorUserId, diffNewlyUnavailable(oldEffective, newEffective));
        return buildVO(tutorUserId);
    }

    private List<String> resolveBatchSlots(List<String> raw) {
        if (raw == null || raw.isEmpty()) {
            return new ArrayList<>(BookingRules.TIME_SLOTS);
        }
        Set<String> seen = new LinkedHashSet<>();
        for (String s : raw) {
            String slot = BookingRules.requireValidSlot(s);
            if (!seen.add(slot)) {
                throw new BizException(400, "时段存在重复");
            }
        }
        return new ArrayList<>(seen);
    }

    @Override
    public int cleanupExpiredExceptions(Long tutorUserId) {
        LocalDate today = BookingRules.today();
        LambdaQueryWrapper<TutorScheduleExceptionEntity> qw = new LambdaQueryWrapper<>();
        qw.lt(TutorScheduleExceptionEntity::getExceptionDate, today);
        if (tutorUserId != null) {
            qw.eq(TutorScheduleExceptionEntity::getTutorId, tutorUserId);
        }
        int deleted = exceptionMapper.delete(qw);
        if (deleted > 0) {
            log.info("[教师排班] 已清理过期日期例外 {} 条 tutorUserId={}", deleted, tutorUserId);
        }
        return deleted;
    }

    /** 定时清理历史过期例外（默认每天 03:30，可通过 app.availability.cleanup-cron 覆盖）；异常不外抛避免调度线程终止 */
    @Scheduled(cron = "${app.availability.cleanup-cron:0 30 3 * * ?}")
    public void scheduledCleanupExpiredExceptions() {
        try {
            cleanupExpiredExceptions(null);
        } catch (Exception e) {
            log.warn("[教师排班] 定时清理过期日期例外失败: {}", e.getMessage());
        }
    }

    @Override
    public TutorAvailabilityVO deleteException(Long tutorUserId, String date, String timeSlot) {
        LocalDate d = requireExceptionDate(parseDate(date, "日期不能为空"));
        String slot = BookingRules.requireValidSlot(timeSlot);
        TutorScheduleExceptionEntity existing = findException(tutorUserId, d, slot);
        if (existing == null) {
            throw new BizException(404, "该日期时段没有例外设置");
        }
        exceptionMapper.deleteById(existing.getId());
        return buildVO(tutorUserId);
    }

    @Override
    public List<TutorSlotVO> getAvailableSlots(Long tutorUserId, String startDate, String endDate) {
        LocalDate start = parseDate(startDate, "开始日期不能为空");
        LocalDate end = parseDate(endDate, "结束日期不能为空");
        if (start.isAfter(end)) {
            throw new BizException(400, "开始日期不能晚于结束日期");
        }
        LocalDate today = BookingRules.today();
        LocalDate max = today.plusDays(MAX_RANGE_DAYS);
        if (start.isBefore(today)) {
            throw new BizException(400, "开始日期不能早于今天");
        }
        if (start.isAfter(max)) {
            throw new BizException(400, "开始日期不能超过今天起" + MAX_RANGE_DAYS + "天（最晚 " + max + "）");
        }
        if (end.isAfter(max)) {
            throw new BizException(400, "结束日期不能超过今天起" + MAX_RANGE_DAYS + "天（最晚 " + max + "）");
        }
        if (tutorUserId == null) {
            throw new BizException(404, "老师不存在或不是老师账号");
        }
        UserEntity user = userMapper.selectById(tutorUserId);
        if (user == null || user.getRole() == null || user.getRole() != UserContext.ROLE_TUTOR) {
            throw new BizException(404, "老师不存在或不是老师账号");
        }
        List<TutorAvailabilityRuleEntity> ruleRows = ruleMapper.selectList(new LambdaQueryWrapper<TutorAvailabilityRuleEntity>()
                .eq(TutorAvailabilityRuleEntity::getTutorId, tutorUserId));
        boolean configured = ruleRows != null && !ruleRows.isEmpty();
        Map<String, Boolean> ruleMap = indexRules(ruleRows);
        List<TutorScheduleExceptionEntity> exRows = exceptionMapper.selectList(new LambdaQueryWrapper<TutorScheduleExceptionEntity>()
                .eq(TutorScheduleExceptionEntity::getTutorId, tutorUserId)
                .between(TutorScheduleExceptionEntity::getExceptionDate, start, end));
        Map<String, Boolean> exceptionMap = indexExceptions(exRows);
        List<TutorSlotVO> result = new ArrayList<>();
        for (LocalDate d = start; !d.isAfter(end); d = d.plusDays(1)) {
            int weekday = d.getDayOfWeek().getValue();
            for (String slot : BookingRules.TIME_SLOTS) {
                String key = d + "|" + slot;
                boolean available;
                if (exceptionMap.containsKey(key)) {
                    available = Boolean.TRUE.equals(exceptionMap.get(key));
                } else if (configured) {
                    available = Boolean.TRUE.equals(ruleMap.get(weekday + "|" + slot));
                } else {
                    available = true;
                }
                result.add(TutorSlotVO.builder().date(d).timeSlot(slot).available(available).build());
            }
        }
        return result;
    }

    @Override
    public boolean isAvailable(Long tutorUserId, LocalDate date, String timeSlot) {
        String slot = BookingRules.requireValidSlot(timeSlot);
        if (tutorUserId == null || date == null) {
            return false;
        }
        TutorScheduleExceptionEntity exception = findException(tutorUserId, date, slot);
        if (exception != null) {
            return Boolean.TRUE.equals(exception.getAvailable());
        }
        List<TutorAvailabilityRuleEntity> rows = ruleMapper.selectList(new LambdaQueryWrapper<TutorAvailabilityRuleEntity>()
                .eq(TutorAvailabilityRuleEntity::getTutorId, tutorUserId));
        if (rows == null || rows.isEmpty()) {
            return true;
        }
        int weekday = date.getDayOfWeek().getValue();
        for (TutorAvailabilityRuleEntity row : rows) {
            if (row.getWeekday() != null && row.getWeekday() == weekday && slot.equals(row.getTimeSlot())) {
                return Boolean.TRUE.equals(row.getEnabled());
            }
        }
        return false;
    }

    // ------------------------------------------------------------------
    // 内部辅助
    // ------------------------------------------------------------------
    private List<TutorAvailabilityRuleEntity> validateAndBuildRules(Long tutorUserId, TutorAvailabilitySaveDTO dto) {
        if (dto == null || dto.getRules() == null) {
            throw new BizException(400, "rules不能为空");
        }
        List<TutorAvailabilitySaveDTO.RuleItem> items = dto.getRules();
        if (items.size() != RULE_COUNT) {
            throw new BizException(400, "规则必须恰好28条");
        }
        Set<String> seen = new HashSet<>();
        List<TutorAvailabilityRuleEntity> entities = new ArrayList<>(RULE_COUNT);
        for (TutorAvailabilitySaveDTO.RuleItem item : items) {
            if (item == null) {
                throw new BizException(400, "规则项不能为空");
            }
            Integer weekday = item.getWeekday();
            if (weekday == null || weekday < 1 || weekday > 7) {
                throw new BizException(400, "weekday必须为1-7");
            }
            String slot = BookingRules.requireValidSlot(item.getTimeSlot());
            if (item.getEnabled() == null) {
                throw new BizException(400, "enabled不能为空");
            }
            String key = weekday + "|" + slot;
            if (!seen.add(key)) {
                throw new BizException(400, "规则存在重复的星期时段组合");
            }
            TutorAvailabilityRuleEntity entity = new TutorAvailabilityRuleEntity();
            entity.setTutorId(tutorUserId);
            entity.setWeekday(weekday);
            entity.setTimeSlot(slot);
            entity.setEnabled(item.getEnabled());
            entities.add(entity);
        }
        return entities;
    }

    private TutorAvailabilityVO buildVO(Long tutorUserId) {
        LocalDate today = BookingRules.today();
        LocalDate max = today.plusDays(MAX_RANGE_DAYS);
        List<TutorAvailabilityRuleEntity> ruleRows = ruleMapper.selectList(new LambdaQueryWrapper<TutorAvailabilityRuleEntity>()
                .eq(TutorAvailabilityRuleEntity::getTutorId, tutorUserId));
        boolean configured = ruleRows != null && !ruleRows.isEmpty();
        Map<String, Boolean> ruleMap = indexRules(ruleRows);
        List<TutorAvailabilityRuleVO> rules = new ArrayList<>(RULE_COUNT);
        for (int weekday = 1; weekday <= 7; weekday++) {
            for (String slot : BookingRules.TIME_SLOTS) {
                boolean enabled = configured
                        ? Boolean.TRUE.equals(ruleMap.get(weekday + "|" + slot))
                        : true;
                rules.add(TutorAvailabilityRuleVO.builder()
                        .weekday(weekday)
                        .timeSlot(slot)
                        .enabled(enabled)
                        .build());
            }
        }
        List<TutorScheduleExceptionEntity> exRows = exceptionMapper.selectList(new LambdaQueryWrapper<TutorScheduleExceptionEntity>()
                .eq(TutorScheduleExceptionEntity::getTutorId, tutorUserId)
                .between(TutorScheduleExceptionEntity::getExceptionDate, today, max));
        List<TutorAvailabilityExceptionVO> exceptions = new ArrayList<>();
        if (exRows != null) {
            for (TutorScheduleExceptionEntity e : exRows) {
                if (e == null || e.getExceptionDate() == null) {
                    continue;
                }
                exceptions.add(TutorAvailabilityExceptionVO.builder()
                        .id(e.getId())
                        .date(e.getExceptionDate())
                        .timeSlot(e.getTimeSlot())
                        .available(Boolean.TRUE.equals(e.getAvailable()))
                        .note(e.getNote())
                        .build());
            }
            exceptions.sort(Comparator
                    .comparing(TutorAvailabilityExceptionVO::getDate)
                    .thenComparingInt(e -> slotIndex(e.getTimeSlot())));
        }
        List<TutorUpcomingActiveOrderVO> rawUpcoming = exceptionMapper.countUpcomingActiveOrders(tutorUserId, today, max);
        List<TutorUpcomingActiveOrderVO> upcoming = new ArrayList<>();
        if (rawUpcoming != null) {
            for (TutorUpcomingActiveOrderVO o : rawUpcoming) {
                if (o != null && o.getDate() != null) {
                    upcoming.add(o);
                }
            }
            upcoming.sort(Comparator
                    .comparing(TutorUpcomingActiveOrderVO::getDate)
                    .thenComparingInt(o -> slotIndex(o.getTimeSlot())));
        }
        return TutorAvailabilityVO.builder()
                .templateConfigured(configured)
                .rules(rules)
                .exceptions(exceptions)
                .upcomingActiveOrders(upcoming)
                .build();
    }

    private Map<String, Boolean> indexRules(List<TutorAvailabilityRuleEntity> rows) {
        Map<String, Boolean> map = new HashMap<>();
        if (rows != null) {
            for (TutorAvailabilityRuleEntity row : rows) {
                if (row != null && row.getWeekday() != null && row.getTimeSlot() != null) {
                    map.put(row.getWeekday() + "|" + row.getTimeSlot(), Boolean.TRUE.equals(row.getEnabled()));
                }
            }
        }
        return map;
    }

    private Map<String, Boolean> indexExceptions(List<TutorScheduleExceptionEntity> rows) {
        Map<String, Boolean> map = new HashMap<>();
        if (rows != null) {
            for (TutorScheduleExceptionEntity row : rows) {
                if (row != null && row.getExceptionDate() != null && row.getTimeSlot() != null) {
                    map.put(row.getExceptionDate() + "|" + row.getTimeSlot(), Boolean.TRUE.equals(row.getAvailable()));
                }
            }
        }
        return map;
    }

    private TutorScheduleExceptionEntity findException(Long tutorUserId, LocalDate date, String slot) {
        return exceptionMapper.selectOne(new LambdaQueryWrapper<TutorScheduleExceptionEntity>()
                .eq(TutorScheduleExceptionEntity::getTutorId, tutorUserId)
                .eq(TutorScheduleExceptionEntity::getExceptionDate, date)
                .eq(TutorScheduleExceptionEntity::getTimeSlot, slot));
    }

    private LocalDate parseDate(String raw, String emptyMessage) {
        if (raw == null || raw.trim().isEmpty()) {
            throw new BizException(400, emptyMessage);
        }
        String text = raw.trim();
        try {
            if (text.length() != 10) {
                throw new DateTimeParseException("invalid date length", text, 0);
            }
            return LocalDate.parse(text, DateTimeFormatter.ISO_LOCAL_DATE);
        } catch (DateTimeParseException e) {
            throw new BizException(400, "日期格式不正确，应为YYYY-MM-DD");
        }
    }

    private LocalDate requireExceptionDate(LocalDate date) {
        LocalDate today = BookingRules.today();
        LocalDate max = today.plusDays(MAX_RANGE_DAYS);
        if (date.isBefore(today)) {
            throw new BizException(400, "日期不能早于今天");
        }
        if (date.isAfter(max)) {
            throw new BizException(400, "仅支持设置今天起" + MAX_RANGE_DAYS + "天内的日期（最晚 " + max + "）");
        }
        return date;
    }

    private String normalizeNote(String note) {
        if (note == null) {
            return null;
        }
        String trimmed = note.trim();
        if (trimmed.isEmpty()) {
            return null;
        }
        if (trimmed.length() > MAX_NOTE_LENGTH) {
            throw new BizException(400, "备注不能超过100字");
        }
        return trimmed;
    }

    private int slotIndex(String slot) {
        int idx = BookingRules.TIME_SLOTS.indexOf(slot);
        return idx >= 0 ? idx : Integer.MAX_VALUE;
    }

    private <T> List<T> safeList(List<T> list) {
        return list == null ? new ArrayList<>() : list;
    }

    /** 计算区间内每天×四档的最终可授课结果（例外 > 周模板（已配置时） > 默认 true） */
    private Map<String, Boolean> computeEffective(LocalDate start, LocalDate end, Map<String, Boolean> ruleMap,
                                                  boolean configured, Map<String, Boolean> exceptionMap) {
        Map<String, Boolean> map = new LinkedHashMap<>();
        for (LocalDate d = start; !d.isAfter(end); d = d.plusDays(1)) {
            int weekday = d.getDayOfWeek().getValue();
            for (String slot : BookingRules.TIME_SLOTS) {
                String key = d + "|" + slot;
                boolean available;
                if (exceptionMap.containsKey(key)) {
                    available = Boolean.TRUE.equals(exceptionMap.get(key));
                } else if (configured) {
                    available = Boolean.TRUE.equals(ruleMap.get(weekday + "|" + slot));
                } else {
                    available = true;
                }
                map.put(key, available);
            }
        }
        return map;
    }

    /** 本次变更中从“可授课”变为“不可授课”的日期时段（仅这些需要通知/清理） */
    private List<String[]> diffNewlyUnavailable(Map<String, Boolean> oldEffective, Map<String, Boolean> newEffective) {
        List<String[]> out = new ArrayList<>();
        for (Map.Entry<String, Boolean> entry : oldEffective.entrySet()) {
            boolean was = Boolean.TRUE.equals(entry.getValue());
            boolean now = Boolean.TRUE.equals(newEffective.get(entry.getKey()));
            if (was && !now) {
                String[] parts = entry.getKey().split("\\|", 2);
                out.add(new String[]{parts[0], parts[1]});
            }
        }
        return out;
    }

    /**
     * 老师排班变更导致时段新变为不可授课：
     * 1) 未完成有效订单（0/1/2）不自动取消/改期，给每笔订单学生发一条含订单号的通知；
     * 2) 仍活动候补（0/1）条件更新为已取消(3)，成功取消的给学生发通知；
     * 3) 通知在事务提交后逐条 best-effort 发送，发送失败不影响排班保存；事务回滚不会发送。
     */
    private void dispatchScheduleChange(Long tutorUserId, List<String[]> newlyUnavailable) {
        if (newlyUnavailable.isEmpty()) {
            return;
        }
        List<PendingNotice> notices = new ArrayList<>();
        for (String[] slotKey : newlyUnavailable) {
            LocalDate date = LocalDate.parse(slotKey[0]);
            String slot = slotKey[1];
            List<AppointmentEntity> orders = safeList(appointmentMapper.selectList(new LambdaQueryWrapper<AppointmentEntity>()
                    .eq(AppointmentEntity::getTutorId, tutorUserId)
                    .eq(AppointmentEntity::getAppointDate, date)
                    .eq(AppointmentEntity::getTimeSlot, slot)
                    .in(AppointmentEntity::getStatus, ACTIVE_ORDER_STATUS)));
            for (AppointmentEntity order : orders) {
                if (order == null || order.getStudentId() == null) {
                    continue;
                }
                notices.add(new PendingNotice(order.getStudentId(),
                        "老师调整了可授课时间，您预约的订单号：" + order.getOrderNo() + "（" + slotKey[0] + " " + slot
                                + "）对应时段老师已暂停授课，订单不会自动取消，请尽快与老师沟通调课或联系平台处理。"));
            }
            List<WaitlistEntity> waitlists = safeList(waitlistMapper.selectActiveBySlot(tutorUserId, date, slot));
            for (WaitlistEntity w : waitlists) {
                if (w == null || w.getId() == null || w.getStudentId() == null) {
                    continue;
                }
                if (waitlistMapper.cancelIfActive(w.getId()) == 1) {
                    notices.add(new PendingNotice(w.getStudentId(),
                            "老师调整了可授课时间，您的候补（" + slotKey[0] + " " + slot + "）已取消，请选择其他老师或时段"));
                }
            }
        }
        if (notices.isEmpty()) {
            return;
        }
        runAfterCommit(() -> {
            for (PendingNotice notice : notices) {
                try {
                    messageService.send(0L, notice.toUserId, 3, notice.content);
                } catch (Exception e) {
                    log.warn("[教师排班] 站内通知发送失败（不影响排班保存）toUserId={} err={}",
                            notice.toUserId, e.getMessage());
                }
            }
        });
    }

    private void runAfterCommit(Runnable task) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    task.run();
                }
            });
        } else {
            task.run();
        }
    }

    private static class PendingNotice {
        private final Long toUserId;
        private final String content;

        private PendingNotice(Long toUserId, String content) {
            this.toUserId = toUserId;
            this.content = content;
        }
    }
}
