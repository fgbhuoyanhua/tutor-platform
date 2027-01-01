package com.tutor.platform.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.tutor.platform.common.BizException;
import com.tutor.platform.common.BookingRules;
import com.tutor.platform.common.UserContext;
import com.tutor.platform.config.WaitlistProperties;
import com.tutor.platform.dto.WaitlistCreateDTO;
import com.tutor.platform.entity.SubjectEntity;
import com.tutor.platform.entity.TutorEntity;
import com.tutor.platform.entity.UserEntity;
import com.tutor.platform.entity.WaitlistEntity;
import com.tutor.platform.mapper.AppointmentMapper;
import com.tutor.platform.mapper.SubjectMapper;
import com.tutor.platform.mapper.TutorMapper;
import com.tutor.platform.mapper.UserMapper;
import com.tutor.platform.mapper.WaitlistMapper;
import com.tutor.platform.service.MessageService;
import com.tutor.platform.service.TutorAvailabilityService;
import com.tutor.platform.service.WaitlistService;
import com.tutor.platform.vo.TutorSlotVO;
import com.tutor.platform.vo.WaitlistSlotVO;
import com.tutor.platform.vo.WaitlistVO;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

/**
 * 候补队列实现。
 *
 * <p>并发安全关键：
 * <ul>
 *   <li>通知队首用条件更新 {@code UPDATE ... SET status=1 WHERE id=? AND status=0}，
 *       只有影响行数为 1 的线程发消息，重复扫描/并发释放不会重复通知；</li>
 *   <li>过期扫描同样用 {@code WHERE status=1} 条件更新，置为已过期后再顺延通知下一个。</li>
 * </ul>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class WaitlistServiceImpl implements WaitlistService {

    private static final DateTimeFormatter TIME_FMT = DateTimeFormatter.ofPattern("HH:mm");

    private final WaitlistMapper waitlistMapper;
    private final AppointmentMapper appointmentMapper;
    private final TutorMapper tutorMapper;
    private final UserMapper userMapper;
    private final SubjectMapper subjectMapper;
    private final MessageService messageService;
    private final WaitlistProperties props;
    private final TutorAvailabilityService tutorAvailabilityService;

    @Override
    public Long join(Long studentId, WaitlistCreateDTO dto) {
        if (dto == null || dto.getTutorId() == null || dto.getAppointDate() == null
                || !StringUtils.hasText(dto.getTimeSlot())) {
            throw new BizException(400, "请选择家教、日期与时间段");
        }
        String slot = BookingRules.requireValidSlot(dto.getTimeSlot());
        LocalDate appointDate = BookingRules.requireValidDate(dto.getAppointDate());
        TutorEntity tutor = tutorMapper.selectById(dto.getTutorId());
        if (tutor == null || tutor.getStatus() == null || tutor.getStatus() != 1) {
            throw new BizException(400, "家教信息不存在或未上架");
        }
        if (tutor.getUserId().equals(studentId)) {
            throw new BizException(400, "不能预约自己的家教信息");
        }
        // 教师可授课时间（二期生效）：不可授课时段不允许候补
        if (!tutorAvailabilityService.isAvailable(tutor.getUserId(), appointDate, slot)) {
            throw new BizException(400, "老师在该时段不可授课，无法候补");
        }
        // 只有时段已被占用（status 0/1/2/3）才允许候补；空闲时直接下单即可
        if (appointmentMapper.countConflict(tutor.getUserId(), appointDate, slot) <= 0) {
            throw new BizException(400, "该时段当前可预约，请直接下单，无需候补");
        }
        // 学生本人同时段已有预约 → 与下单同口径拒绝
        if (appointmentMapper.countStudentConflict(studentId, appointDate, slot, null) > 0) {
            throw new BizException(400, "你在这个时段已有其他课程，请选择其他时间");
        }
        if (waitlistMapper.countActive(studentId, tutor.getUserId(), appointDate, slot) > 0) {
            throw new BizException(409, "你已在该时段候补，请勿重复加入");
        }
        WaitlistEntity w = new WaitlistEntity();
        w.setStudentId(studentId);
        w.setTutorId(tutor.getUserId());
        w.setAppointDate(appointDate);
        w.setTimeSlot(slot);
        w.setStatus(0);
        w.setCreateTime(LocalDateTime.now());
        try {
            waitlistMapper.insert(w);
        } catch (DuplicateKeyException ex) {
            throw new BizException(409, "你已在该时段候补，请勿重复加入");
        }
        return w.getId();
    }

    @Override
    public List<WaitlistVO> my(Long studentId) {
        return toVOs(waitlistMapper.selectByStudent(studentId), false);
    }

    @Override
    public List<WaitlistSlotVO> availableSlots(Long studentId, Long tutorId) {
        if (tutorId == null) {
            throw new BizException(400, "请选择家教");
        }
        TutorEntity tutor = tutorMapper.selectById(tutorId);
        if (tutor == null || tutor.getStatus() == null || tutor.getStatus() != 1) {
            throw new BizException(400, "家教信息不存在或未上架");
        }
        if (Objects.equals(tutor.getUserId(), studentId)) {
            throw new BizException(400, "不能预约自己的家教信息");
        }
        LocalDate from = BookingRules.today();
        LocalDate to = from.plusDays(BookingRules.MAX_ADVANCE_DAYS);
        List<Map<String, Object>> rows = appointmentMapper.selectOccupiedSlots(tutor.getUserId(), from, to);
        List<WaitlistSlotVO> result = new ArrayList<>();
        if (rows == null || rows.isEmpty()) {
            return result;
        }
        // 批量取老师区间可授课时间，避免逐行调用 isAvailable 造成 N+1；不可授课时段从候补列表过滤掉
        Map<String, Boolean> availability = new HashMap<>();
        List<TutorSlotVO> slotList = tutorAvailabilityService.getAvailableSlots(
                tutor.getUserId(), from.toString(), to.toString());
        if (slotList != null) {
            for (TutorSlotVO s : slotList) {
                if (s != null && s.getDate() != null && s.getTimeSlot() != null) {
                    availability.put(s.getDate() + "|" + s.getTimeSlot(), Boolean.TRUE.equals(s.getAvailable()));
                }
            }
        }
        for (Map<String, Object> row : rows) {
            LocalDate date = row.get("appointDate") == null ? null
                    : LocalDate.parse(row.get("appointDate").toString());
            String slot = row.get("timeSlot") == null ? null : row.get("timeSlot").toString();
            if (date == null || !BookingRules.isValidSlot(slot)) {
                continue;
            }
            if (date.isBefore(from) || date.isAfter(to)) {
                continue;
            }
            String trimmedSlot = slot.trim();
            if (!Boolean.TRUE.equals(availability.get(date + "|" + trimmedSlot))) {
                continue;
            }
            // 学生自己在该时段已有订单/课程则不可候补
            if (appointmentMapper.countStudentConflict(studentId, date, slot.trim(), null) > 0) {
                continue;
            }
            // 已在该时段候补则不可重复候补
            if (waitlistMapper.countActive(studentId, tutor.getUserId(), date, slot.trim()) > 0) {
                continue;
            }
            long waiting = waitlistMapper.countActiveBySlot(tutor.getUserId(), date, slot.trim());
            result.add(WaitlistSlotVO.builder()
                    .tutorId(tutor.getId())
                    .appointDate(date)
                    .timeSlot(slot.trim())
                    .waitCount(waiting)
                    .queueLength(waiting)
                    .build());
        }
        return result;
    }

    @Override
    public List<WaitlistVO> tutorList(Long requesterId, Integer role, Long tutorUserId) {
        Long queryTutor = tutorUserId;
        if (role == null || role != UserContext.ROLE_ADMIN) {
            queryTutor = requesterId;
        }
        return toVOs(waitlistMapper.selectQueue(queryTutor), true);
    }

    private List<WaitlistVO> toVOs(List<WaitlistEntity> list, boolean includeStudent) {
        if (list == null || list.isEmpty()) {
            return Collections.emptyList();
        }
        List<Long> tutorUserIds = list.stream().map(WaitlistEntity::getTutorId)
                .filter(Objects::nonNull).distinct().collect(Collectors.toList());
        Map<Long, UserEntity> userMap = tutorUserIds.isEmpty() ? Collections.emptyMap()
                : userMapper.selectBatchIds(tutorUserIds).stream()
                .collect(Collectors.toMap(UserEntity::getId, u -> u));
        List<TutorEntity> tutors = tutorUserIds.isEmpty() ? Collections.emptyList()
                : tutorMapper.selectList(new LambdaQueryWrapper<TutorEntity>()
                .in(TutorEntity::getUserId, tutorUserIds)
                .orderByDesc(TutorEntity::getId));
        Map<Long, TutorEntity> tutorByUser = new java.util.LinkedHashMap<>();
        for (TutorEntity t : tutors) {
            tutorByUser.putIfAbsent(t.getUserId(), t);
        }
        List<Long> subjectIds = tutors.stream().map(TutorEntity::getSubjectId)
                .filter(Objects::nonNull).distinct().collect(Collectors.toList());
        Map<Long, SubjectEntity> subjectMap = subjectIds.isEmpty() ? Collections.emptyMap()
                : subjectMapper.selectBatchIds(subjectIds).stream()
                .collect(Collectors.toMap(SubjectEntity::getId, s -> s));
        Map<Long, UserEntity> studentMap = Collections.emptyMap();
        if (includeStudent) {
            List<Long> studentIds = list.stream().map(WaitlistEntity::getStudentId)
                    .filter(Objects::nonNull).distinct().collect(Collectors.toList());
            studentMap = studentIds.isEmpty() ? Collections.emptyMap()
                    : userMapper.selectBatchIds(studentIds).stream()
                    .collect(Collectors.toMap(UserEntity::getId, u -> u));
        }
        List<WaitlistVO> result = new ArrayList<>();
        for (WaitlistEntity w : list) {
            UserEntity u = userMap.get(w.getTutorId());
            TutorEntity t = tutorByUser.get(w.getTutorId());
            SubjectEntity s = t == null ? null : subjectMap.get(t.getSubjectId());
            Integer pos = null;
            if (w.getStatus() != null && (w.getStatus() == 0 || w.getStatus() == 1)) {
                pos = (int) waitlistMapper.countAhead(w.getTutorId(), w.getAppointDate(), w.getTimeSlot(),
                        w.getCreateTime(), w.getId());
            }
            UserEntity stu = w.getStudentId() == null ? null : studentMap.get(w.getStudentId());
            result.add(WaitlistVO.builder()
                    .id(w.getId())
                    .tutorId(t == null ? null : t.getId())
                    .tutorUserId(w.getTutorId())
                    .tutorName(u == null ? null : u.getRealName())
                    .subjectName(s == null ? null : s.getName())
                    .appointDate(w.getAppointDate())
                    .timeSlot(w.getTimeSlot())
                    .status(w.getStatus())
                    .statusLabel(statusLabel(w.getStatus()))
                    .createTime(w.getCreateTime())
                    .notifiedAt(w.getNotifiedAt())
                    .expireTime(w.getExpireTime())
                    .studentId(w.getStudentId())
                    .studentName(stu == null ? null : stu.getRealName())
                    .queuePosition(pos)
                    .build());
        }
        return result;
    }

    @Override
    public void cancel(Long studentId, Long waitlistId) {
        WaitlistEntity w = waitlistId == null ? null : waitlistMapper.selectById(waitlistId);
        if (w == null) {
            throw new BizException(404, "候补记录不存在");
        }
        if (!Objects.equals(w.getStudentId(), studentId)) {
            throw new BizException(403, "无权取消该候补");
        }
        Integer st = w.getStatus();
        if (st == null || (st != 0 && st != 1)) {
            throw new BizException(400, "当前状态不可取消");
        }
        if (waitlistMapper.cancelOwn(waitlistId, studentId) == 0) {
            throw new BizException(400, "候补状态已变化，请刷新后重试");
        }
        // 已通知的候补被学生主动取消：若时段仍空闲，顺延通知下一个等待者
        if (st == 1) {
            try {
                onSlotReleased(w.getTutorId(), w.getAppointDate(), w.getTimeSlot());
            } catch (Exception e) {
                log.warn("[候补队列] 取消后顺延通知失败: {}", e.getMessage());
            }
        }
    }

    @Override
    public void onSlotReleased(Long tutorUserId, LocalDate appointDate, String timeSlot) {
        if (tutorUserId == null || appointDate == null || timeSlot == null) {
            return;
        }
        // 教师可授课时间（二期生效）：时段已不可授课时绝不能通知“有名额请下单”，
        // 同时取消该时段仍活动的候补（等待中/已通知）并通知学生，避免永久卡死。
        boolean available;
        try {
            available = tutorAvailabilityService.isAvailable(tutorUserId, appointDate, timeSlot);
        } catch (Exception e) {
            log.warn("[候补队列] 检查老师可授课时间失败，跳过释放通知: {}", e.getMessage());
            return;
        }
        if (!available) {
            cancelActiveForUnavailableSlot(tutorUserId, appointDate, timeSlot);
            return;
        }
        // 时段仍被其他有效订单占用时不通知（等待者继续排队，等真正释放时再通知）
        if (appointmentMapper.countConflict(tutorUserId, appointDate, timeSlot) > 0) {
            return;
        }
        List<WaitlistEntity> waiting = waitlistMapper.selectWaiting(tutorUserId, appointDate, timeSlot);
        if (waiting == null || waiting.isEmpty()) {
            return;
        }
        // 只处理队首一条：CAS 失败说明已被其他并发线程抢先处理，直接返回，避免同一次释放各通知一人
        WaitlistEntity head = waiting.get(0);
        LocalDateTime now = LocalDateTime.now();
        LocalDateTime expire = now.plusMinutes(props.getExpireMinutes());
        UserEntity tutorUser = userMapper.selectById(tutorUserId);
        String tutorName = tutorUser == null || !StringUtils.hasText(tutorUser.getRealName())
                ? "老师" : tutorUser.getRealName();
        try {
            if (waitlistMapper.markNotifiedIfWaiting(head.getId(), now, expire) == 1) {
                String content = "你候补的 " + tutorName + " " + appointDate + " " + timeSlot
                        + " 时段已释放，请在 " + props.getExpireMinutes() + " 分钟内（" + expire.format(TIME_FMT)
                        + " 前）尽快下单预约，逾期将顺延通知下一位候补同学";
                safeSend(head.getStudentId(), content);
                log.info("[候补队列] 已通知队首 waitlistId={} studentId={} tutorUserId={} {} {}",
                        head.getId(), head.getStudentId(), tutorUserId, appointDate, timeSlot);
            }
        } catch (DuplicateKeyException ex) {
            // 唯一索引 uk_waitlist_notified 兜底：同一时段已有「已通知」候补，本次释放不再重复通知
            log.info("[候补队列] 同一时段已有已通知候补，跳过本次通知 tutorUserId={} {} {}", tutorUserId, appointDate, timeSlot);
        }
    }

    @Override
    public void onOrderCreated(Long studentId, Long tutorUserId, LocalDate appointDate, String timeSlot) {
        if (studentId == null || tutorUserId == null || appointDate == null || timeSlot == null) {
            return;
        }
        int rows = waitlistMapper.markConverted(studentId, tutorUserId, appointDate, timeSlot);
        int superseded = waitlistMapper.supersedeOtherNotified(studentId, tutorUserId, appointDate, timeSlot);
        if (rows > 0 || superseded > 0) {
            log.info("[候补队列] 下单转化 studentId={} tutorUserId={} {} {} rows={} superseded={}",
                    studentId, tutorUserId, appointDate, timeSlot, rows, superseded);
        }
    }

    @Override
    public int expireOnce(LocalDateTime now) {
        LocalDateTime at = now == null ? LocalDateTime.now() : now;
        List<WaitlistEntity> expired = waitlistMapper.selectExpired(at);
        if (expired == null || expired.isEmpty()) {
            return 0;
        }
        int count = 0;
        for (WaitlistEntity w : expired) {
            try {
                if (waitlistMapper.markExpiredIfNotified(w.getId()) == 1) {
                    count++;
                    log.info("[候补队列] 候补过期 waitlistId={} studentId={}", w.getId(), w.getStudentId());
                    // 过期后顺延通知下一个等待者（内部会先确认时段仍空闲）
                    onSlotReleased(w.getTutorId(), w.getAppointDate(), w.getTimeSlot());
                }
            } catch (Exception e) {
                log.error("[候补队列] 处理过期候补 {} 失败: {}", w.getId(), e.getMessage(), e);
            }
        }
        return count;
    }

    /**
     * 定时入口：只调用可测试的 expireOnce，异常不外抛，避免调度线程被终止。
     */
    @Scheduled(fixedDelayString = "${app.waitlist.scan-interval-ms:60000}")
    public void scheduledExpire() {
        if (!props.isEnabled()) {
            return;
        }
        try {
            int n = expireOnce(LocalDateTime.now());
            if (n > 0) {
                log.info("[候补队列] 过期扫描完成 expired={}", n);
            }
        } catch (Exception e) {
            log.error("[候补队列] 过期扫描失败: {}", e.getMessage(), e);
        }
    }

    private void safeSend(Long toId, String content) {
        try {
            messageService.send(0L, toId, 3, content);
        } catch (Exception e) {
            log.warn("[候补队列] 站内消息发送失败（不影响队列状态）: {}", e.getMessage());
        }
    }

    /** 时段已不可授课：取消该时段仍活动的候补（0/1→3），每条只处理/通知一次 */
    private void cancelActiveForUnavailableSlot(Long tutorUserId, LocalDate appointDate, String timeSlot) {
        List<WaitlistEntity> active = waitlistMapper.selectActiveBySlot(tutorUserId, appointDate, timeSlot);
        if (active == null || active.isEmpty()) {
            return;
        }
        for (WaitlistEntity w : active) {
            if (w == null || w.getId() == null || w.getStudentId() == null) {
                continue;
            }
            if (waitlistMapper.cancelIfActive(w.getId()) == 1) {
                safeSend(w.getStudentId(), "老师调整了可授课时间，您的候补（" + appointDate + " " + timeSlot
                        + "）已取消，请选择其他老师或时段");
                log.info("[候补队列] 老师停课取消候补 waitlistId={} studentId={} tutorUserId={} {} {}",
                        w.getId(), w.getStudentId(), tutorUserId, appointDate, timeSlot);
            }
        }
    }

    public static String statusLabel(Integer status) {
        if (status == null) {
            return "未知";
        }
        switch (status) {
            case 0: return "等待中";
            case 1: return "已通知";
            case 2: return "已转化";
            case 3: return "已取消";
            case 4: return "已过期";
            default: return "未知";
        }
    }
}