package com.tutor.platform.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.tutor.platform.common.CacheEvictor;
import com.tutor.platform.config.PenaltyProperties;
import com.tutor.platform.entity.TutorEntity;
import com.tutor.platform.entity.UserEntity;
import com.tutor.platform.mapper.TutorMapper;
import com.tutor.platform.mapper.TutorViolationMapper;
import com.tutor.platform.mapper.UserMapper;
import com.tutor.platform.service.MessageService;
import com.tutor.platform.service.PenaltyService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;

/**
 * 违规阶梯处罚实现（只针对老师侧，按自然月累计 tutor_violation 有效条数）：
 * 1–2 次警告；恰好 3 次限制接单 7 天；恰好 5 次冻结账号 7 天；恰好 8 次永久封禁。
 *
 * <p>同一阈值只在当月次数「恰好等于」阈值时触发一次，避免重复下处罚。
 * 信用分体系保持不变，本服务与信用分并行。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class PenaltyServiceImpl implements PenaltyService {

    private static final DateTimeFormatter FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

    private final TutorMapper tutorMapper;
    private final UserMapper userMapper;
    private final TutorViolationMapper violationMapper;
    private final MessageService messageService;
    private final CacheEvictor cacheEvictor;
    private final PenaltyProperties props;

    @Override
    public void evaluate(Long tutorUserId, LocalDateTime now) {
        if (tutorUserId == null) {
            return;
        }
        LocalDateTime at = now == null ? LocalDateTime.now() : now;
        LocalDateTime start = at.withDayOfMonth(1).toLocalDate().atStartOfDay();
        LocalDateTime end = start.plusMonths(1);
        long cnt = violationMapper.countMonthly(tutorUserId, start, end);
        if (cnt <= 0) {
            return;
        }
        List<TutorEntity> tutors = tutorMapper.selectList(new LambdaQueryWrapper<TutorEntity>()
                .eq(TutorEntity::getUserId, tutorUserId).last("LIMIT 1"));
        if (tutors == null || tutors.isEmpty()) {
            return;
        }
        TutorEntity tutor = tutors.get(0);

        if (cnt == props.getRestrictCount()) {
            LocalDateTime until = at.plusDays(props.getRestrictDays());
            TutorEntity upd = new TutorEntity();
            upd.setId(tutor.getId());
            upd.setRestrictUntil(until);
            tutorMapper.updateById(upd);
            cacheEvictor.evictTutorList();
            safeSend(tutorUserId, "因您本月违规累计达到 " + cnt + " 次，已被限制接单 "
                    + props.getRestrictDays() + " 天（至 " + until.format(FMT) + "），期间学生无法预约您的课程，请遵守平台规则。");
            log.info("[违规处罚] tutorUserId={} 当月第{}次违规 → 限制接单至 {}", tutorUserId, cnt, until);
            return;
        }
        if (cnt == props.getFreezeCount()) {
            LocalDateTime until = at.plusDays(props.getFreezeDays());
            userMapper.updateStatusAndFreeze(tutorUserId, 0, until);
            safeSend(tutorUserId, "因您本月违规累计达到 " + cnt + " 次，账号已被冻结 "
                    + props.getFreezeDays() + " 天（至 " + until.format(FMT) + "），冻结期间无法登录，到期自动解冻。");
            log.info("[违规处罚] tutorUserId={} 当月第{}次违规 → 冻结账号至 {}", tutorUserId, cnt, until);
            return;
        }
        if (cnt == props.getBanCount()) {
            userMapper.updateStatusAndFreeze(tutorUserId, 0, null);
            safeSend(tutorUserId, "因您本月违规累计达到 " + cnt + " 次，您的账号已被永久封禁，无法登录，需联系管理员处理。");
            log.info("[违规处罚] tutorUserId={} 当月第{}次违规 → 永久封禁", tutorUserId, cnt);
            return;
        }
        // 非阈值次数：阶梯进度提醒（1–2 次警告，以及阈值之间的提示）
        if (cnt < props.getBanCount()) {
            String tip;
            if (cnt < props.getRestrictCount()) {
                tip = "达到 " + props.getRestrictCount() + " 次将被限制接单 " + props.getRestrictDays()
                        + " 天，" + props.getFreezeCount() + " 次将被冻结账号，" + props.getBanCount() + " 次将被永久封禁。";
            } else if (cnt < props.getFreezeCount()) {
                tip = "达到 " + props.getFreezeCount() + " 次将被冻结账号 " + props.getFreezeDays()
                        + " 天，" + props.getBanCount() + " 次将被永久封禁。";
            } else {
                tip = "达到 " + props.getBanCount() + " 次将被永久封禁。";
            }
            safeSend(tutorUserId, "您本月违规已累计 " + cnt + " 次，" + tip + "请遵守平台规则。");
        }
    }

    @Override
    public int restoreExpired(LocalDateTime now) {
        LocalDateTime at = now == null ? LocalDateTime.now() : now;
        List<UserEntity> list = userMapper.selectExpiredFrozen(at);
        if (list == null || list.isEmpty()) {
            return 0;
        }
        int restored = 0;
        for (UserEntity u : list) {
            // 条件恢复：freeze_until 非空且已到期才恢复，管理员手动禁用不会被解冻
            if (userMapper.restoreIfExpired(u.getId(), at) == 1) {
                restored++;
                safeSend(u.getId(), "您的账号冻结期已满，已自动解冻，请遵守平台规则。");
                log.info("[违规处罚] 账号自动解冻 userId={}", u.getId());
            }
        }
        return restored;
    }

    @Scheduled(fixedDelayString = "${app.penalty.scan-interval-ms:60000}")
    public void scheduledRestore() {
        if (!props.isEnabled()) {
            return;
        }
        try {
            int n = restoreExpired(LocalDateTime.now());
            if (n > 0) {
                log.info("[违规处罚] 到期解冻扫描完成 restored={}", n);
            }
        } catch (Exception e) {
            log.error("[违规处罚] 到期解冻扫描失败: {}", e.getMessage(), e);
        }
    }

    private void safeSend(Long toId, String content) {
        try {
            messageService.send(0L, toId, 3, content);
        } catch (Exception e) {
            log.warn("[违规处罚] 站内消息发送失败（不影响处罚结果）: {}", e.getMessage());
        }
    }
}