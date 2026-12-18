package com.tutor.platform.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.tutor.platform.common.BizException;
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
import com.tutor.platform.service.WaitlistService;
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

    @Override
    public Long join(Long studentId, WaitlistCreateDTO dto) {
        if (dto == null || dto.getTutorId() == null || dto.getAppointDate() == null
                || !StringUtils.hasText(dto.getTimeSlot())) {
            throw new BizException(400, "请选择家教、日期与时间段");
        }
        String slot = dto.getTimeSlot().trim();
        if (!slot.matches("\\d{2}:\\d{2}-\\d{2}:\\d{2}")) {
            throw new BizException(400, "时间段格式不合法");
        }
        if (dto.getAppointDate().isBefore(LocalDate.now())) {
            throw new BizException(400, "预约日期不能早于今天");
        }
        TutorEntity tutor = tutorMapper.selectById(dto.getTutorId());
        if (tutor == null || tutor.getStatus() == null || tutor.getStatus() != 1) {
            throw new BizException(400, "家教信息不存在或未上架");
        }
        if (tutor.getUserId().equals(studentId)) {
            throw new BizException(400, "不能预约自己的家教信息");
        }
        // 只有时段已被占用（status 0/1/2）才允许候补；空闲时直接下单即可
        if (appointmentMapper.countConflict(tutor.getUserId(), dto.getAppointDate(), slot) <= 0) {
            throw new BizException(400, "该时段当前可预约，请直接下单，无需候补");
        }
        // 学生本人同时段已有预约 → 与下单同口径拒绝
        if (appointmentMapper.countStudentConflict(studentId, dto.getAppointDate(), slot, null) > 0) {
            throw new BizException(400, "你在这个时段已有其他课程，请选择其他时间");
        }
        if (waitlistMapper.countActive(studentId, tutor.getUserId(), dto.getAppointDate(), slot) > 0) {
            throw new BizException(409, "你已在该时段候补，请勿重复加入");
        }
        WaitlistEntity w = new WaitlistEntity();
        w.setStudentId(studentId);
        w.setTutorId(tutor.getUserId());
        w.setAppointDate(dto.getAppointDate());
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
        List<WaitlistEntity> list = waitlistMapper.selectByStudent(studentId);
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
                .orderByAsc(TutorEntity::getId));
        Map<Long, TutorEntity> tutorByUser = tutors.stream()
                .collect(Collectors.toMap(TutorEntity::getUserId, t -> t, (a, b) -> a));
        List<Long> subjectIds = tutors.stream().map(TutorEntity::getSubjectId)
                .filter(Objects::nonNull).distinct().collect(Collectors.toList());
        Map<Long, SubjectEntity> subjectMap = subjectIds.isEmpty() ? Collections.emptyMap()
                : subjectMapper.selectBatchIds(subjectIds).stream()
                .collect(Collectors.toMap(SubjectEntity::getId, s -> s));
        List<WaitlistVO> result = new ArrayList<>();
        for (WaitlistEntity w : list) {
            UserEntity u = userMap.get(w.getTutorId());
            TutorEntity t = tutorByUser.get(w.getTutorId());
            SubjectEntity s = t == null ? null : subjectMap.get(t.getSubjectId());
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
        // 时段仍被其他有效订单占用时不通知（等待者继续排队，等真正释放时再通知）
        if (appointmentMapper.countConflict(tutorUserId, appointDate, timeSlot) > 0) {
            return;
        }
        List<WaitlistEntity> waiting = waitlistMapper.selectWaiting(tutorUserId, appointDate, timeSlot);
        if (waiting == null || waiting.isEmpty()) {
            return;
        }
        LocalDateTime now = LocalDateTime.now();
        LocalDateTime expire = now.plusMinutes(props.getExpireMinutes());
        UserEntity tutorUser = userMapper.selectById(tutorUserId);
        String tutorName = tutorUser == null || !StringUtils.hasText(tutorUser.getRealName())
                ? "老师" : tutorUser.getRealName();
        for (WaitlistEntity w : waiting) {
            // 条件更新：只有一个线程能把 waiting(0) 推进到已通知(1)，只有它发通知
            if (waitlistMapper.markNotifiedIfWaiting(w.getId(), now, expire) == 1) {
                String content = "你候补的 " + tutorName + " " + appointDate + " " + timeSlot
                        + " 时段已释放，请在 " + props.getExpireMinutes() + " 分钟内（" + expire.format(TIME_FMT)
                        + " 前）尽快下单预约，逾期将顺延通知下一位候补同学";
                safeSend(w.getStudentId(), content);
                log.info("[候补队列] 已通知队首 waitlistId={} studentId={} tutorUserId={} {} {}",
                        w.getId(), w.getStudentId(), tutorUserId, appointDate, timeSlot);
                return;
            }
        }
    }

    @Override
    public void onOrderCreated(Long studentId, Long tutorUserId, LocalDate appointDate, String timeSlot) {
        if (studentId == null || tutorUserId == null || appointDate == null || timeSlot == null) {
            return;
        }
        int rows = waitlistMapper.markConverted(studentId, tutorUserId, appointDate, timeSlot);
        if (rows > 0) {
            log.info("[候补队列] 下单转化 studentId={} tutorUserId={} {} {} rows={}",
                    studentId, tutorUserId, appointDate, timeSlot, rows);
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