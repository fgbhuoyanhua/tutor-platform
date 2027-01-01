package com.tutor.platform.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.tutor.platform.common.BizException;
import com.tutor.platform.common.BookingRules;
import com.tutor.platform.common.UserContext;
import com.tutor.platform.dto.TutorAvailabilityExceptionDTO;
import com.tutor.platform.dto.TutorAvailabilitySaveDTO;
import com.tutor.platform.entity.TutorAvailabilityRuleEntity;
import com.tutor.platform.entity.TutorScheduleExceptionEntity;
import com.tutor.platform.entity.UserEntity;
import com.tutor.platform.mapper.TutorAvailabilityRuleMapper;
import com.tutor.platform.mapper.TutorScheduleExceptionMapper;
import com.tutor.platform.mapper.UserMapper;
import com.tutor.platform.service.TutorAvailabilityService;
import com.tutor.platform.vo.TutorAvailabilityExceptionVO;
import com.tutor.platform.vo.TutorAvailabilityRuleVO;
import com.tutor.platform.vo.TutorAvailabilityVO;
import com.tutor.platform.vo.TutorSlotVO;
import com.tutor.platform.vo.TutorUpcomingActiveOrderVO;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 教师可授课时间管理（一期）实现
 * 规则优先级：日期例外 > 周模板（存在任意模板行=已配置） > 默认全部可授课(true)
 */
@Service
@RequiredArgsConstructor
public class TutorAvailabilityServiceImpl implements TutorAvailabilityService {

    private static final int RULE_COUNT = 28;
    private static final int MAX_NOTE_LENGTH = 100;
    private static final int MAX_RANGE_DAYS = BookingRules.MAX_ADVANCE_DAYS;

    private final TutorAvailabilityRuleMapper ruleMapper;
    private final TutorScheduleExceptionMapper exceptionMapper;
    private final UserMapper userMapper;

    @Override
    public TutorAvailabilityVO getMyAvailability(Long tutorUserId) {
        return buildVO(tutorUserId);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public TutorAvailabilityVO saveMyAvailability(Long tutorUserId, TutorAvailabilitySaveDTO dto) {
        List<TutorAvailabilityRuleEntity> entities = validateAndBuildRules(tutorUserId, dto);
        ruleMapper.delete(new LambdaQueryWrapper<TutorAvailabilityRuleEntity>()
                .eq(TutorAvailabilityRuleEntity::getTutorId, tutorUserId));
        for (TutorAvailabilityRuleEntity entity : entities) {
            ruleMapper.insert(entity);
        }
        return buildVO(tutorUserId);
    }

    @Override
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
        return buildVO(tutorUserId);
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
}
