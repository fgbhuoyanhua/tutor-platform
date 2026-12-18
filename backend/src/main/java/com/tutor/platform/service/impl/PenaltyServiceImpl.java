package com.tutor.platform.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.tutor.platform.common.CacheEvictor;
import com.tutor.platform.config.PenaltyProperties;
import com.tutor.platform.entity.TutorEntity;
import com.tutor.platform.entity.UserEntity;
import com.tutor.platform.mapper.TutorMapper;
import com.tutor.platform.mapper.TutorViolationMapper;
import com.tutor.platform.mapper.UserMapper;
import com.tutor.platform.security.UserStatusCache;
import com.tutor.platform.service.MessageService;
import com.tutor.platform.service.PenaltyService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;

/**
 * 违规阶梯处罚实现（只针对老师侧，按自然月累计 tutor_violation 有效条数）：
 * 1–2 次警告；达到 3 次限制接单 7 天；达到 5 次冻结账号 7 天；达到 8 次永久封禁。
 *
 * <p><b>幂等 + 等级</b>：按当月次数算出「目标等级」（0 无 / 1 限制 / 2 冻结 / 3 封禁），
 * 用 {@code tutor.penalty_period + penalty_level} 持久化已发放等级，只有目标等级高于已发放等级时才执行。
 * 这样即使当月次数从 2 直接跳到 4 也能触发限制，重复调用 / 并发调用也不会重复处罚、重复发通知；
 * 换月后 period 变化，等级自动归零。
 *
 * <p>冻结 / 封禁会同步把该老师已上架的家教信息强制下架（{@code penalty_offline=1}），
 * 到期自动解冻或管理员启用时只恢复这类被处罚下架的信息，老师主动下架的不受影响。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class PenaltyServiceImpl implements PenaltyService {

    private static final DateTimeFormatter FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");
    private static final DateTimeFormatter PERIOD_FMT = DateTimeFormatter.ofPattern("yyyy-MM");

    /** 处罚等级：无 / 限制接单 / 冻结 / 封禁 */
    private static final int LEVEL_NONE = 0;
    private static final int LEVEL_RESTRICT = 1;
    private static final int LEVEL_FREEZE = 2;
    private static final int LEVEL_BAN = 3;

    private final TutorMapper tutorMapper;
    private final UserMapper userMapper;
    private final TutorViolationMapper violationMapper;
    private final MessageService messageService;
    private final CacheEvictor cacheEvictor;
    private final PenaltyProperties props;
    private final UserStatusCache userStatusCache;

    @Override
    @Transactional(rollbackFor = Exception.class)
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

        int targetLevel = targetLevel(cnt);
        String period = at.format(PERIOD_FMT);
        int appliedLevel = period.equals(tutor.getPenaltyPeriod()) && tutor.getPenaltyLevel() != null
                ? tutor.getPenaltyLevel() : LEVEL_NONE;

        if (targetLevel == LEVEL_NONE) {
            // 1–2 次违规：不处罚，只发阶梯进度提醒
            if (appliedLevel == LEVEL_NONE) {
                safeSend(tutorUserId, progressTip(cnt));
            }
            return;
        }
        if (targetLevel <= appliedLevel) {
            // 该等级本月已经执行过：不重复处罚、不重复发通知
            return;
        }
        // CAS 抢占执行权：并发/重复调用时只有一个线程能把等级从 appliedLevel 升到 targetLevel
        if (tutorMapper.casPenaltyLevel(tutor.getId(), period, targetLevel) != 1) {
            log.debug("[违规处罚] 等级已被其它线程升级，跳过本次执行 tutorUserId={} target={}", tutorUserId, targetLevel);
            return;
        }
        switch (targetLevel) {
            case LEVEL_RESTRICT -> applyRestrict(tutor, tutorUserId, at, cnt);
            case LEVEL_FREEZE -> applyFreeze(tutorUserId, at, cnt);
            case LEVEL_BAN -> applyBan(tutorUserId, cnt);
            default -> { }
        }
    }

    /** 当月违规次数 → 目标处罚等级（用 >=，避免次数跳跃时漏掉阈值） */
    private int targetLevel(long cnt) {
        if (cnt >= props.getBanCount()) {
            return LEVEL_BAN;
        }
        if (cnt >= props.getFreezeCount()) {
            return LEVEL_FREEZE;
        }
        if (cnt >= props.getRestrictCount()) {
            return LEVEL_RESTRICT;
        }
        return LEVEL_NONE;
    }

    /** 等级 1：限制接单，只写 restrict_until，老师仍可登录（与冻结区分开） */
    private void applyRestrict(TutorEntity tutor, Long tutorUserId, LocalDateTime at, long cnt) {
        LocalDateTime until = at.plusDays(props.getRestrictDays());
        TutorEntity upd = new TutorEntity();
        upd.setId(tutor.getId());
        upd.setRestrictUntil(until);
        tutorMapper.updateById(upd);
        cacheEvictor.evictTutorList();
        safeSend(tutorUserId, "因您本月违规累计达到 " + cnt + " 次，已被限制接单 "
                + props.getRestrictDays() + " 天（至 " + until.format(FMT) + "），期间学生无法预约您的课程，请遵守平台规则。");
        log.info("[违规处罚] tutorUserId={} 当月第{}次违规 → 限制接单至 {}", tutorUserId, cnt, until);
    }

    /** 等级 2：冻结账号 + 强制下架家教信息，解冻后自动恢复上架 */
    private void applyFreeze(Long tutorUserId, LocalDateTime at, long cnt) {
        LocalDateTime until = at.plusDays(props.getFreezeDays());
        userMapper.updateStatusAndFreeze(tutorUserId, 0, until);
        userStatusCache.evict(tutorUserId);
        offlineTutor(tutorUserId);
        safeSend(tutorUserId, "因您本月违规累计达到 " + cnt + " 次，账号已被冻结 "
                + props.getFreezeDays() + " 天（至 " + until.format(FMT) + "），冻结期间无法登录、家教信息已下架，到期自动解冻并恢复上架。");
        log.info("[违规处罚] tutorUserId={} 当月第{}次违规 → 冻结账号至 {}，家教信息已下架", tutorUserId, cnt, until);
    }

    /** 等级 3：永久封禁 + 强制下架，只能由管理员手动启用恢复 */
    private void applyBan(Long tutorUserId, long cnt) {
        userMapper.updateStatusAndFreeze(tutorUserId, 0, null);
        userStatusCache.evict(tutorUserId);
        offlineTutor(tutorUserId);
        safeSend(tutorUserId, "因您本月违规累计达到 " + cnt + " 次，您的账号已被永久封禁，无法登录，家教信息已下架，需联系管理员处理。");
        log.info("[违规处罚] tutorUserId={} 当月第{}次违规 → 永久封禁，家教信息已下架", tutorUserId, cnt);
    }

    /** 处罚强制下架：只处理已上架的信息，老师主动下架的不打处罚标记 */
    private void offlineTutor(Long tutorUserId) {
        int offlined = tutorMapper.offlineForPenalty(tutorUserId);
        cacheEvictor.evictTutorList();
        cacheEvictor.evictDashboard(tutorUserId);
        log.info("[违规处罚] tutorUserId={} 处罚下架家教信息 {} 条", tutorUserId, offlined);
    }

    /** 1–2 次违规的阶梯进度提示（与处罚通知区分，不含「已处罚」措辞） */
    private String progressTip(long cnt) {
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
        return "您本月违规已累计 " + cnt + " 次，" + tip + "请遵守平台规则。";
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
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
                // 只恢复「因处罚被强制下架」的信息，老师主动下架的不动
                int relisted = tutorMapper.restoreAfterPenalty(u.getId());
                userStatusCache.evict(u.getId());
                if (relisted > 0) {
                    cacheEvictor.evictTutorList();
                }
                cacheEvictor.evictDashboard(u.getId());
                safeSend(u.getId(), "您的账号冻结期已满，已自动解冻，家教信息已恢复上架，请遵守平台规则。");
                log.info("[违规处罚] 账号自动解冻 userId={}，恢复上架 {} 条", u.getId(), relisted);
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