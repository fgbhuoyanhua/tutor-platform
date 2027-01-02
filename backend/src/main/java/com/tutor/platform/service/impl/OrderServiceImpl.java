package com.tutor.platform.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.tutor.platform.common.BatchLoader;
import com.tutor.platform.common.BizException;
import com.tutor.platform.common.BookingRules;
import com.tutor.platform.common.CacheEvictor;
import com.tutor.platform.common.CreditRules;
import com.tutor.platform.common.IcsUtil;
import com.tutor.platform.common.PageParam;
import com.tutor.platform.common.UserContext;
import com.tutor.platform.domain.OrderDomain;
import com.tutor.platform.dto.AppointmentCreateDTO;
import com.tutor.platform.entity.AppointmentEntity;
import com.tutor.platform.entity.RescheduleEntity;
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
import com.tutor.platform.service.OrderService;
import com.tutor.platform.service.TutorAvailabilityService;
import com.tutor.platform.vo.IncomeVO;
import com.tutor.platform.vo.MyStudentVO;
import com.tutor.platform.vo.OrderVO;
import com.tutor.platform.vo.StudentArchiveVO;
import com.tutor.platform.vo.TutorDashboardVO;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

/**
 * 预约订单服务实现：核心流转均经 OrderDomain 状态机校验 + 条件更新防并发
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class OrderServiceImpl implements OrderService {

    /** 下单与调课共用同一文案，保证学生/老师两条入口看到的口径一致 */
    private static final String STUDENT_SLOT_CONFLICT_MSG = "你在这个时段已有其他课程，请选择其他时间";

    private final AppointmentMapper appointmentMapper;
    private final TutorMapper tutorMapper;
    private final UserMapper userMapper;
    private final SubjectMapper subjectMapper;
    private final MessageService messageService;
    private final RescheduleMapper rescheduleMapper;
    private final StringRedisTemplate redisTemplate;
    private final ObjectMapper objectMapper;
    private final CacheEvictor cacheEvictor;
    private final GovernanceService governanceService;
    private final WaitlistService waitlistService;
    private final TutorAvailabilityService tutorAvailabilityService;

    @Override
    @Transactional
    public Long create(Long studentId, AppointmentCreateDTO dto) {
        if (dto == null) {
            throw new BizException(400, "预约内容不能为空");
        }
        LocalDate appointDate = BookingRules.requireValidDate(dto.getAppointDate());
        String timeSlot = BookingRules.requireValidSlot(dto.getTimeSlot());
        // 先锁学生行：同一学生并发提交不同老师/同时段订单时在事务内依次校验，堵住学生课表双订缺口
        userMapper.lockById(studentId);
        // 行锁按老师串行化：同一老师同一时段并发下单在事务内依次完成冲突校验
        if (dto.getTutorId() != null) {
            tutorMapper.lockById(dto.getTutorId());
        }
        TutorEntity tutor = tutorMapper.selectById(dto.getTutorId());
        if (tutor == null || tutor.getStatus() == null || tutor.getStatus() != 1) {
            throw new BizException("家教信息不存在或未上架");
        }
        if (tutor.getUserId().equals(studentId)) {
            throw new BizException("不能预约自己的家教信息");
        }
        // 信用分低于 60（D 级受限）的老师不再接新单：与前台「受限」标签、CreditRules.isBookable 同一口径
        int credit = tutor.getCreditScore() == null ? CreditRules.MAX_SCORE : tutor.getCreditScore();
        if (!CreditRules.isBookable(credit)) {
            throw new BizException(403, "该老师信用分受限（当前 " + credit + " 分，低于 "
                    + CreditRules.MIN_BOOKABLE_SCORE + " 分），暂不可预约");
        }
        // 违规处罚：限制接单期内不可被预约（时间到点自动失效，无需定时任务清理）
        if (tutor.getRestrictUntil() != null && tutor.getRestrictUntil().isAfter(LocalDateTime.now())) {
            String until = tutor.getRestrictUntil()
                    .format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"));
            throw new BizException(400, "老师因违规被限制接单至 " + until + "，暂不可预约");
        }
        // 老师账号本身被禁用 / 冻结 / 封禁时不可下单：
        // 正常流程冻结会同步下架，这里是入口兜底，防止缓存或历史脏数据漏网
        UserEntity tutorUser = userMapper.selectById(tutor.getUserId());
        if (tutorUser == null || tutorUser.getStatus() == null || tutorUser.getStatus() != 1) {
            throw new BizException(400, "该老师账号当前不可用，暂不可预约");
        }
        // 教师可授课时间（二期生效）：未配置排班默认全部可授课；不可授课时直接拒绝，不插入订单/不发通知
        if (!tutorAvailabilityService.isAvailable(tutor.getUserId(), appointDate, timeSlot)) {
            throw new BizException(400, "老师在该时段不可授课，请选择其他时间");
        }
        // 时段冲突校验：同一老师同一日期同一时间段仅允许一个有效预约
        if (appointmentMapper.countConflict(tutor.getUserId(), appointDate, timeSlot) > 0) {
            throw new BizException("该时段已被预约，请选择其他时段");
        }
        // 学生自身课表校验：同一学生同一日期同一时段只能有一门课（仅取消/拒绝不占用）
        if (appointmentMapper.countStudentConflict(studentId, appointDate, timeSlot, null) > 0) {
            throw new BizException(STUDENT_SLOT_CONFLICT_MSG);
        }
        AppointmentEntity order = new AppointmentEntity();
        order.setOrderNo(genOrderNo());
        order.setStudentId(studentId);
        order.setTutorId(tutor.getUserId());
        order.setSubjectId(dto.getSubjectId());
        order.setAppointDate(appointDate);
        order.setTimeSlot(timeSlot);
        order.setTotalPrice(tutor.getPrice());
        order.setStatus(OrderDomain.PENDING);
        order.setPayStatus(0);
        order.setCreateTime(LocalDateTime.now());
        try {
            appointmentMapper.insert(order);
        } catch (DuplicateKeyException ex) {
            // 时段唯一索引(uk_slot_active)冲突 → 并发下同一时段被抢先预约，给出精确提示
            // 注：旧索引名为 uk_slot，新索引名为 uk_slot_active，两者都包含 "uk_slot" 子串
            String msg = ex.getMessage() == null ? "" : ex.getMessage().toLowerCase();
            if (msg.contains("uk_slot")) {
                throw new BizException(400, "该时段已被预约，请选择其他时间");
            }
            // 订单号极小概率碰撞：换号重试一次，仍冲突则兜底提示
            order.setOrderNo(genOrderNo());
            try {
                appointmentMapper.insert(order);
            } catch (DuplicateKeyException ex2) {
                String msg2 = ex2.getMessage() == null ? "" : ex2.getMessage().toLowerCase();
                if (msg2.contains("uk_slot")) {
                    throw new BizException(400, "该时段已被预约，请选择其他时间");
                }
                throw new BizException(400, "下单过于频繁，请稍后重试");
            }
        }
        // 候补转化：若学生此前对该时段处于候补队列（等待中/已通知），下单成功即标为已转化
        try {
            waitlistService.onOrderCreated(studentId, tutor.getUserId(), appointDate, timeSlot);
        } catch (Exception e) {
            log.warn("[候补队列] 下单转化标记失败（不影响下单）: {}", e.getMessage());
        }
        // 下单后站内消息通知老师
        messageService.send(studentId, tutor.getUserId(), 1,
                "您有新的预约订单，订单号：" + order.getOrderNo()
                        + "，预约时间：" + appointDate + " " + timeSlot);
        // 新订单会改变老师看板的待确认数量，主动失效而不等过期
        cacheEvictor.evictDashboard(tutor.getUserId());
        return order.getId();
    }

    @Override
    @Transactional
    public void confirm(Long orderId, Long tutorId) {
        transition(orderId, tutorId, OrderDomain.OP_TUTOR, "confirm", OrderDomain.CONFIRMED);
    }

    @Override
    @Transactional
    public void reject(Long orderId, Long tutorId) {
        reject(orderId, tutorId, null);
    }

    @Override
    @Transactional
    public void reject(Long orderId, Long tutorId, String reason) {
        transition(orderId, tutorId, OrderDomain.OP_TUTOR, "reject", OrderDomain.REJECTED, reason);
    }

    @Override
    @Transactional
    public void cancel(Long orderId, Long studentId) {
        transition(orderId, studentId, OrderDomain.OP_STUDENT, "cancel", OrderDomain.CANCELED);
    }

    @Override
    @Transactional
    public void start(Long orderId, Long tutorId) {
        transition(orderId, tutorId, OrderDomain.OP_TUTOR, "start", OrderDomain.TEACHING);
    }

    @Override
    @Transactional
    public void finish(Long orderId, Long studentId) {
        transition(orderId, studentId, OrderDomain.OP_STUDENT, "finish", OrderDomain.FINISHED);
    }

    @Override
    public IPage<OrderVO> pageList(Long uid, Integer role, long page, long size) {
        return pageList(uid, role, page, size, null, null, null, null, null);
    }

    @Override
    public IPage<OrderVO> pageList(Long uid, Integer role, long page, long size,
                                   Integer status, LocalDate startDate, LocalDate endDate, Long studentId) {
        return pageList(uid, role, page, size, status, startDate, endDate, studentId, null);
    }

    @Override
    public IPage<OrderVO> pageList(Long uid, Integer role, long page, long size,
                                   Integer status, LocalDate startDate, LocalDate endDate, Long studentId,
                                   String keyword) {
        if (startDate != null && endDate != null && startDate.isAfter(endDate)) {
            throw new BizException(400, "开始日期不能晚于结束日期");
        }
        LambdaQueryWrapper<AppointmentEntity> qw = new LambdaQueryWrapper<>();
        if (role != null && role == UserContext.ROLE_TUTOR) {
            qw.eq(AppointmentEntity::getTutorId, uid);
            qw.eq(studentId != null, AppointmentEntity::getStudentId, studentId);
        } else {
            qw.eq(AppointmentEntity::getStudentId, uid);
        }
        qw.eq(status != null, AppointmentEntity::getStatus, status)
                .ge(startDate != null, AppointmentEntity::getAppointDate, startDate)
                .le(endDate != null, AppointmentEntity::getAppointDate, endDate);
        applyKeywordFilter(qw, keyword, false);
        qw.orderByDesc(AppointmentEntity::getCreateTime)
                .orderByDesc(AppointmentEntity::getId);
        IPage<AppointmentEntity> p = appointmentMapper.selectPage(
                new Page<>(PageParam.normalizePage(page), PageParam.normalizeSize(size)), qw);
        return convertPage(p);
    }

    /** 订单关键词筛选：订单号 / 双方姓名或账号 / 科目名；管理端额外支持手机号 */
    private void applyKeywordFilter(LambdaQueryWrapper<AppointmentEntity> qw, String keyword, boolean includePhone) {
        if (keyword == null || keyword.trim().isEmpty()) {
            return;
        }
        String kw = keyword.trim();
        LambdaQueryWrapper<UserEntity> uq = new LambdaQueryWrapper<UserEntity>()
                .like(UserEntity::getRealName, kw).or().like(UserEntity::getUsername, kw);
        if (includePhone) {
            uq.or().like(UserEntity::getPhone, kw);
        }
        List<Long> uids = userMapper.selectList(uq).stream().map(UserEntity::getId).toList();
        List<Long> sids = subjectMapper.selectList(new LambdaQueryWrapper<SubjectEntity>()
                .like(SubjectEntity::getName, kw)).stream().map(SubjectEntity::getId).toList();
        qw.and(w -> {
            w.like(AppointmentEntity::getOrderNo, kw);
            if (!uids.isEmpty()) {
                w.or().in(AppointmentEntity::getStudentId, uids)
                        .or().in(AppointmentEntity::getTutorId, uids);
            }
            if (!sids.isEmpty()) {
                w.or().in(AppointmentEntity::getSubjectId, sids);
            }
        });
    }

    /**
     * 订单归属校验：按调用方声明的 operatorType 去比对订单真实字段，而不是相信 operatorId 的“说法”。
     * 学生只能匹配 studentId，老师只能匹配 tutorId；订单不存在返回 404，不匹配返回 403。
     */
    private AppointmentEntity requireOwnedOrder(Long orderId, Long operatorId, int operatorType) {
        AppointmentEntity order = appointmentMapper.selectById(orderId);
        if (order == null) {
            throw new BizException(404, "订单不存在");
        }
        boolean student = operatorType == OrderDomain.OP_STUDENT
                && Objects.equals(operatorId, order.getStudentId());
        boolean tutor = operatorType == OrderDomain.OP_TUTOR
                && Objects.equals(operatorId, order.getTutorId());
        if (!student && !tutor) {
            throw new BizException(403, "无权操作该订单");
        }
        return order;
    }

    /**
     * 统一流转：先做归属校验 → Domain 状态机校验合法流转 → 条件更新防并发。
     *
     * <p><strong>operatorType 必须由受信任的调用方按真实身份传入，且必须与实际调用方身份一致；
     * 本方法不负责从 token/角色推导身份。Controller 层不得把用户可控的身份值传给本方法。</strong>
     *
     * <p>顺序固定为：selectById → null 404 → 按 operatorType 比对 tutorId/studentId → 403 →
     * OrderDomain.next 状态机 → updateStatusIf 条件更新。先归属后状态，避免错误文案泄露订单状态。
     */
    void transition(Long orderId, Long operatorId, int operatorType, String action, int expectStatus) {
        transition(orderId, operatorId, operatorType, action, expectStatus, null);
    }

    void transition(Long orderId, Long operatorId, int operatorType, String action, int expectStatus,
                    String reason) {
        AppointmentEntity order = requireOwnedOrder(orderId, operatorId, operatorType);
        // 状态机校验：非法流转直接抛异常
        OrderDomain.next(order.getStatus(), operatorType, action);
        // 有待处理调课申请时先让老师处理调课，再开始授课，避免授课中订单仍挂待处理调课
        if ("start".equals(action)) {
            Long pendingRs = rescheduleMapper.selectCount(new LambdaQueryWrapper<RescheduleEntity>()
                    .eq(RescheduleEntity::getOrderId, orderId)
                    .eq(RescheduleEntity::getStatus, 0));
            if (pendingRs != null && pendingRs > 0) {
                throw new BizException(409, "该订单有待处理的调课申请，请先同意或拒绝后再开始授课");
            }
        }
        int rows = appointmentMapper.updateStatusIf(orderId, order.getStatus(), expectStatus, operatorId);
        if (rows == 0) {
            throw new BizException("订单状态已变化或无权操作");
        }
        // 学生取消：补写取消来源，前端据此显示「学生取消」而不是只显示「已取消」
        if ("cancel".equals(action)) {
            appointmentMapper.updateCancelReasonIfNull(orderId, OrderDomain.CANCEL_STUDENT);
        }
        String rejectReason = reason == null ? null : reason.trim();
        if ("reject".equals(action) && rejectReason != null && !rejectReason.isEmpty()) {
            // cancel_note 列为 varchar(255)，超长必须按列宽截断，否则 256~300 字的原因会触发数据库截断异常
            if (rejectReason.length() > 255) {
                rejectReason = rejectReason.substring(0, 255);
            }
            appointmentMapper.updateRejectNote(orderId, rejectReason);
        }
        // 状态流转后站内消息通知对端（fromId=操作者，toId=接收者）
        String orderNo = order.getOrderNo();
        switch (action) {
            case "confirm" ->
                    messageService.send(operatorId, order.getStudentId(), 2,
                            "您的预约已接单，订单号：" + orderNo + "，请按时赴约");
            case "start" ->
                    messageService.send(operatorId, order.getStudentId(), 2,
                            "老师已开始授课，订单号：" + orderNo + "，请按时参加");
            case "reject" ->
                    messageService.send(operatorId, order.getStudentId(), 2,
                            "很抱歉，您的预约被老师拒绝，订单号：" + orderNo
                                    + (rejectReason != null && !rejectReason.isEmpty()
                                    ? "，拒绝原因：" + rejectReason : ""));
            case "cancel" ->
                    messageService.send(operatorId, order.getTutorId(), 2,
                            "学生取消了预约，订单号：" + orderNo);
            case "finish" ->
                    messageService.send(operatorId, order.getTutorId(), 2,
                            "学生已确认完成授课，订单号：" + orderNo + "，可查看评价");
            default -> { }
        }
        // 完成一单 +1 信用分：状态机保证 2→3 每个订单只能发生一次，且 rows==1 说明本次请求真正完成了流转，
        // 因此同一订单不会被重复加分（重复提交时库里已是 3，OrderDomain.next 先抛「订单状态已变化」）
        if ("finish".equals(action)) {
            governanceService.onOrderFinished(order.getTutorId());
        }
        // 状态变更会改变老师看板的收入、完成数与状态分布，主动失效而不等过期
        cacheEvictor.evictDashboard(order.getTutorId());
        // 取消 / 拒绝会释放时段：若候补队列有人在等且时段已空闲，通知队首。
        // 完成（finish）不释放：课上完了，时段已是过去时，通知候补者没有意义
        if ("cancel".equals(action) || "reject".equals(action)) {
            try {
                waitlistService.onSlotReleased(order.getTutorId(), order.getAppointDate(), order.getTimeSlot());
            } catch (Exception e) {
                log.warn("[候补队列] 订单流转后释放时段通知失败: {}", e.getMessage());
            }
        }
    }

    @Override
    public IPage<OrderVO> adminPage(Integer status, long page, long size) {
        return adminPage(status, null, null, null, page, size);
    }

    @Override
    public IPage<OrderVO> adminPage(Integer status, String keyword, LocalDate startDate, LocalDate endDate,
                                    long page, long size) {
        if (startDate != null && endDate != null && startDate.isAfter(endDate)) {
            throw new BizException(400, "开始日期不能晚于结束日期");
        }
        LambdaQueryWrapper<AppointmentEntity> qw = new LambdaQueryWrapper<>();
        qw.eq(status != null, AppointmentEntity::getStatus, status)
                .ge(startDate != null, AppointmentEntity::getAppointDate, startDate)
                .le(endDate != null, AppointmentEntity::getAppointDate, endDate);
        applyKeywordFilter(qw, keyword, true);
        qw.orderByDesc(AppointmentEntity::getCreateTime).orderByDesc(AppointmentEntity::getId);
        IPage<AppointmentEntity> p = appointmentMapper.selectPage(
                new Page<>(PageParam.normalizePage(page), PageParam.normalizeSize(size)), qw);
        return convertPage(p);
    }

    @Override
    public OrderVO adminOrderDetail(Long orderId) {
        AppointmentEntity o = orderId == null ? null : appointmentMapper.selectById(orderId);
        if (o == null) {
            throw new BizException(404, "订单不存在");
        }
        List<AppointmentEntity> one = List.of(o);
        Map<Long, UserEntity> userMap = loadUserMap(one);
        Map<Long, SubjectEntity> subjectMap = loadSubjectMap(one);
        Map<Long, RescheduleEntity> rm = loadRescheduleMap(one);
        Map<Long, Long> tutorInfoMap = loadTutorInfoIdMap(one);
        return toVO(o, userMap, subjectMap, rm.get(o.getId()), tutorInfoMap.get(o.getTutorId()));
    }

    @Override
    public IncomeVO incomeByMonth(Long tutorId, String month) {
        if (month == null || !month.matches("\\d{4}-\\d{2}")) {
            throw new BizException(400, "月份格式应为 yyyy-MM");
        }
        Map<String, Object> row = appointmentMapper.sumIncomeByMonth(tutorId, month);
        long cnt = row == null || row.get("cnt") == null ? 0 : ((Number) row.get("cnt")).longValue();
        BigDecimal amount = row == null || row.get("amount") == null
                ? BigDecimal.ZERO : new BigDecimal(row.get("amount").toString());
        return IncomeVO.builder()
                .month(month)
                .orderCount(cnt)
                .totalIncome(amount)
                .build();
    }

    @Override
    public List<IncomeVO> incomeLast6Months(Long tutorId) {
        List<Map<String, Object>> rows = appointmentMapper.sumIncomeLast6Months(tutorId);
        List<IncomeVO> result = new ArrayList<>();
        for (Map<String, Object> row : rows) {
            String month = row.get("month") == null ? "" : row.get("month").toString();
            long cnt = row.get("cnt") == null ? 0 : ((Number) row.get("cnt")).longValue();
            BigDecimal amount = row.get("amount") == null
                    ? BigDecimal.ZERO : new BigDecimal(row.get("amount").toString());
            result.add(IncomeVO.builder().month(month).orderCount(cnt).totalIncome(amount).build());
        }
        return result;
    }

    /**
     * 老师端数据看板汇总（收入/订单/趋势/学科分布/状态分布）
     * 
     * 性能优化：加Redis缓存，缓存Key为 dashboard:{tutorId}，过期时间5分钟
     * 理由：老师每次打开首页都会调用此接口，涉及多次数据库聚合查询，加缓存可大幅减少数据库压力
     * 
     * @param tutorId 老师用户ID
     * @return 看板数据（总收入、总订单数、已完成订单数、待确认订单数、收入趋势、学科分布、状态分布）
     */
    @Override
    public List<IncomeVO> incomeTrend(Long tutorId, LocalDate startDate, LocalDate endDate, String range) {
        TutorDashboardVO d = dashboard(tutorId, startDate, endDate, range);
        return d.getIncomeTrend() == null ? new ArrayList<>() : d.getIncomeTrend();
    }

    private LocalDate[] resolveRange(LocalDate startDate, LocalDate endDate, String range) {
        LocalDate today = BookingRules.today();
        LocalDate start;
        LocalDate end;
        if (startDate != null || endDate != null) {
            end = endDate == null ? today : endDate;
            start = startDate == null ? end.minusMonths(5).withDayOfMonth(1) : startDate;
            if (start.isAfter(end)) {
                throw new BizException(400, "开始日期不能晚于结束日期");
            }
            return new LocalDate[]{start, end};
        }
        if ("1m".equalsIgnoreCase(range)) {
            start = today.minusDays(29);
            end = today;
        } else if ("3m".equalsIgnoreCase(range)) {
            start = today.minusMonths(3).plusDays(1);
            end = today;
        } else if ("1y".equalsIgnoreCase(range)) {
            start = today.minusMonths(12).plusDays(1);
            end = today;
        } else {
            // 默认最近 6 个月（含本月，从 5 个月前的 1 号开始）
            start = today.minusMonths(5).withDayOfMonth(1);
            end = today;
        }
        return new LocalDate[]{start, end};
    }

    @Override
    public TutorDashboardVO dashboard(Long tutorId) {
        return dashboard(tutorId, null, null, null);
    }

    @Override
    public TutorDashboardVO dashboard(Long tutorId, LocalDate startDate, LocalDate endDate, String range) {
        LocalDate[] rng = resolveRange(startDate, endDate, range);
        LocalDate start = rng[0];
        LocalDate end = rng[1];
        String cacheKey = "dashboard:" + tutorId + ":" + start + ":" + end;

        try {
            String cached = redisTemplate.opsForValue().get(cacheKey);
            if (cached != null && !cached.isEmpty()) {
                TutorDashboardVO hit = objectMapper.readValue(cached, TutorDashboardVO.class);
                if (hit != null) {
                    return hit;
                }
            }
        } catch (Exception e) {
            log.debug("看板缓存读取失败，降级查库: {}", e.getMessage());
        }

        List<AppointmentEntity> orders = appointmentMapper.selectList(new LambdaQueryWrapper<AppointmentEntity>()
                .eq(AppointmentEntity::getTutorId, tutorId)
                .between(AppointmentEntity::getAppointDate, start, end));
        if (orders == null) {
            orders = new ArrayList<>();
        }
        int[] statusCounts = new int[6];
        long totalOrders = 0;
        long completed = 0;
        long pending = 0;
        BigDecimal totalIncome = BigDecimal.ZERO;
        Map<Long, BigDecimal> subjectIncome = new HashMap<>();
        Map<Long, Long> subjectCounts = new HashMap<>();

        long days = java.time.temporal.ChronoUnit.DAYS.between(start, end) + 1;
        boolean daily = days <= 62;
        List<String> periods = new ArrayList<>();
        if (daily) {
            for (LocalDate d = start; !d.isAfter(end); d = d.plusDays(1)) {
                periods.add(d.toString());
            }
        } else {
            LocalDate m = start.withDayOfMonth(1);
            LocalDate lastMonth = end.withDayOfMonth(1);
            while (!m.isAfter(lastMonth)) {
                periods.add(m.format(DateTimeFormatter.ofPattern("yyyy-MM")));
                m = m.plusMonths(1);
            }
        }
        Map<String, BigDecimal> periodIncome = new HashMap<>();
        Map<String, Long> periodCount = new HashMap<>();
        for (String k : periods) {
            periodIncome.put(k, BigDecimal.ZERO);
            periodCount.put(k, 0L);
        }

        for (AppointmentEntity o : orders) {
            totalOrders++;
            int st = o.getStatus() == null ? -1 : o.getStatus();
            if (st >= 0 && st < 6) {
                statusCounts[st]++;
            }
            if (st == 0) {
                pending++;
            }
            if (st == 3) {
                completed++;
            }
            // 趋势/收入按已完成订单统计；已完成但日期为空的极少见，忽略
            if (st == 3 && o.getAppointDate() != null) {
                BigDecimal price = o.getTotalPrice() == null ? BigDecimal.ZERO : o.getTotalPrice();
                totalIncome = totalIncome.add(price);
                String key = daily ? o.getAppointDate().toString()
                        : o.getAppointDate().format(DateTimeFormatter.ofPattern("yyyy-MM"));
                periodIncome.merge(key, price, BigDecimal::add);
                periodCount.merge(key, 1L, Long::sum);
                if (o.getSubjectId() != null) {
                    subjectIncome.merge(o.getSubjectId(), price, BigDecimal::add);
                    subjectCounts.merge(o.getSubjectId(), 1L, Long::sum);
                }
            }
        }

        List<IncomeVO> trend = new ArrayList<>();
        for (String k : periods) {
            trend.add(IncomeVO.builder()
                    .month(k)
                    .orderCount(periodCount.getOrDefault(k, 0L))
                    .totalIncome(periodIncome.getOrDefault(k, BigDecimal.ZERO))
                    .build());
        }

        List<TutorDashboardVO.StatusCountVO> statusList = new ArrayList<>();
        for (int st = 0; st <= 5; st++) {
            statusList.add(TutorDashboardVO.StatusCountVO.builder()
                    .status(st)
                    .statusName(OrderDomain.statusText(st))
                    .count((long) statusCounts[st])
                    .build());
        }

        List<TutorDashboardVO.SubjectIncomeVO> subjectList = new ArrayList<>();
        if (!subjectIncome.isEmpty()) {
            Map<Long, SubjectEntity> subjectMap = BatchLoader.load(
                    new ArrayList<>(subjectIncome.keySet()), subjectMapper::selectBatchIds, SubjectEntity::getId);
            for (Map.Entry<Long, BigDecimal> e : subjectIncome.entrySet()) {
                SubjectEntity s = subjectMap.get(e.getKey());
                subjectList.add(TutorDashboardVO.SubjectIncomeVO.builder()
                        .subjectId(e.getKey())
                        .subjectName(s == null ? "未知" : s.getName())
                        .income(e.getValue())
                        .orderCount(subjectCounts.getOrDefault(e.getKey(), 0L))
                        .build());
            }
            subjectList.sort((a, b) -> b.getIncome().compareTo(a.getIncome()));
        }

        TutorDashboardVO result = TutorDashboardVO.builder()
                .totalIncome(totalIncome)
                .totalOrders(totalOrders)
                .completedOrders(completed)
                .pendingOrders(pending)
                .incomeTrend(trend)
                .subjectIncome(subjectList)
                .statusDistribution(statusList)
                .startDate(start.toString())
                .endDate(end.toString())
                .range(range)
                .build();

        try {
            redisTemplate.opsForValue().set(cacheKey,
                    objectMapper.writeValueAsString(result), CacheEvictor.jitter(300), TimeUnit.SECONDS);
        } catch (Exception e) {
            log.debug("看板缓存写入失败，已忽略: {}", e.getMessage());
        }
        return result;
    }

    @Override
    public List<MyStudentVO> myStudents(Long tutorId) {
        List<Map<String, Object>> rows = appointmentMapper.myStudents(tutorId);
        List<Long> studentIds = rows.stream()
                .map(row -> row.get("student_id") == null ? null : ((Number) row.get("student_id")).longValue())
                .filter(Objects::nonNull)
                .distinct()
                .toList();
        Map<Long, UserEntity> userMap = BatchLoader.load(studentIds, userMapper::selectBatchIds, UserEntity::getId);
        List<MyStudentVO> result = new ArrayList<>();
        for (Map<String, Object> row : rows) {
            Long studentId = row.get("student_id") == null ? null : ((Number) row.get("student_id")).longValue();
            if (studentId == null) continue;
            UserEntity stu = userMap.get(studentId);
            long orderCount = row.get("order_count") == null ? 0 : ((Number) row.get("order_count")).longValue();
            long finished = row.get("finished_count") == null ? 0 : ((Number) row.get("finished_count")).longValue();
            long waiting = row.get("waiting_count") == null ? 0 : ((Number) row.get("waiting_count")).longValue();
            Object lastDate = row.get("last_date");
            result.add(MyStudentVO.builder()
                    .studentId(studentId)
                    .studentName(stu == null ? "未知" : stu.getRealName())
                    .orderCount(orderCount)
                    .finishedCount(finished)
                    .waitingCount(waiting)
                    .lastDate(lastDate == null ? null : lastDate.toString())
                    .build());
        }
        return result;
    }

    @Override
    public MyStudentVO myStudentSummary(Long tutorId, Long studentId) {
        if (studentId == null) {
            throw new BizException(400, "学生ID不能为空");
        }
        Map<String, Object> row = appointmentMapper.myStudentSummary(tutorId, studentId);
        UserEntity stu = userMapper.selectById(studentId);
        long orderCount = row == null || row.get("order_count") == null ? 0 : ((Number) row.get("order_count")).longValue();
        long finished = row == null || row.get("finished_count") == null ? 0 : ((Number) row.get("finished_count")).longValue();
        long waiting = row == null || row.get("waiting_count") == null ? 0 : ((Number) row.get("waiting_count")).longValue();
        Object lastDate = row == null ? null : row.get("last_date");
        return MyStudentVO.builder()
                .studentId(studentId)
                .studentName(stu == null ? "未知" : stu.getRealName())
                .orderCount(orderCount)
                .finishedCount(finished)
                .waitingCount(waiting)
                .lastDate(lastDate == null ? null : lastDate.toString())
                .build();
    }

    @Override
    public StudentArchiveVO studentArchive(Long tutorId, Long studentId) {
        if (studentId == null) {
            throw new BizException(400, "学生ID不能为空");
        }
        // 与 myStudents 列表同一关系口径：与该老师存在有效订单（1/2/3）的学生；否则 404 且不查询任何明细
        Map<String, Object> row = appointmentMapper.myStudentSummary(tutorId, studentId);
        if (row == null) {
            throw new BizException(404, "学生不存在或不是您的学生");
        }
        UserEntity stu = userMapper.selectById(studentId);
        long orderCount = row.get("order_count") == null ? 0 : ((Number) row.get("order_count")).longValue();
        long finishedCount = row.get("finished_count") == null ? 0 : ((Number) row.get("finished_count")).longValue();
        long waitingCount = row.get("waiting_count") == null ? 0 : ((Number) row.get("waiting_count")).longValue();
        Object lastDate = row.get("last_date");

        // 学科学时（仅 status=3）：按科目聚合，完成次数/课时从高到低；累计金额为各科目金额之和
        List<StudentArchiveVO.SubjectHoursVO> subjectRows =
                appointmentMapper.studentArchiveSubjectHours(tutorId, studentId);
        List<StudentArchiveVO.SubjectHoursVO> subjectHours = new ArrayList<>();
        BigDecimal totalAmount = BigDecimal.ZERO;
        if (subjectRows != null) {
            for (StudentArchiveVO.SubjectHoursVO r : subjectRows) {
                if (r == null) {
                    continue;
                }
                long cnt = r.getFinishedCount() == null ? 0 : r.getFinishedCount();
                if (cnt <= 0) {
                    continue;
                }
                BigDecimal amount = r.getAmount() == null ? BigDecimal.ZERO : r.getAmount();
                totalAmount = totalAmount.add(amount);
                subjectHours.add(StudentArchiveVO.SubjectHoursVO.builder()
                        .subjectId(r.getSubjectId())
                        .subjectName(r.getSubjectName() == null || r.getSubjectName().isBlank()
                                ? "未知科目" : r.getSubjectName())
                        .finishedCount(cnt)
                        .hours(cnt * 2)
                        .amount(amount.setScale(2, RoundingMode.HALF_UP))
                        .build());
            }
        }
        subjectHours.sort(Comparator.comparingLong(StudentArchiveVO.SubjectHoursVO::getFinishedCount).reversed()
                .thenComparing(StudentArchiveVO.SubjectHoursVO::getSubjectId,
                        Comparator.nullsLast(Long::compareTo)));
        totalAmount = totalAmount.setScale(2, RoundingMode.HALF_UP);
        long finishedHours = finishedCount * 2;

        // 近 6 个月趋势：以当前月（Asia/Shanghai）为最后一个月，往前连续 6 个自然月，无课月份补 0
        LocalDate today = BookingRules.today();
        YearMonth currentMonth = YearMonth.from(today);
        YearMonth startMonth = currentMonth.minusMonths(5);
        List<Map<String, Object>> monthlyRows = appointmentMapper.studentArchiveMonthlyCounts(
                tutorId, studentId, startMonth.atDay(1), currentMonth.atEndOfMonth());
        Map<String, Long> countByMonth = new HashMap<>();
        if (monthlyRows != null) {
            for (Map<String, Object> mr : monthlyRows) {
                if (mr == null || mr.get("month") == null) {
                    continue;
                }
                long cnt = mr.get("finishedCount") == null ? 0 : ((Number) mr.get("finishedCount")).longValue();
                countByMonth.put(mr.get("month").toString(), cnt);
            }
        }
        DateTimeFormatter monthFmt = DateTimeFormatter.ofPattern("yyyy-MM");
        List<StudentArchiveVO.MonthlyTrendVO> monthlyTrend = new ArrayList<>();
        for (int i = 5; i >= 0; i--) {
            YearMonth ym = currentMonth.minusMonths(i);
            String key = ym.format(monthFmt);
            long cnt = countByMonth.getOrDefault(key, 0L);
            monthlyTrend.add(StudentArchiveVO.MonthlyTrendVO.builder()
                    .month(key).finishedCount(cnt).hours(cnt * 2).build());
        }

        // 学习报告（该老师为该学生已完成订单填写，原样返回，不重新生成）
        List<StudentArchiveVO.ReportItemVO> reports = new ArrayList<>();
        List<StudentArchiveVO.ReportItemVO> reportRows = appointmentMapper.studentArchiveReports(tutorId, studentId);
        if (reportRows != null) {
            for (StudentArchiveVO.ReportItemVO r : reportRows) {
                if (r == null) {
                    continue;
                }
                if (r.getSubjectName() == null || r.getSubjectName().isBlank()) {
                    r.setSubjectName("未知科目");
                }
                reports.add(r);
            }
        }

        // 评价记录（该学生给本老师已完成订单的评价；均分仅按这些评价计算，不混用全站评价）
        List<StudentArchiveVO.EvaluationItemVO> evaluations = new ArrayList<>();
        List<StudentArchiveVO.EvaluationItemVO> evalRows =
                appointmentMapper.studentArchiveEvaluations(tutorId, studentId);
        int scoreSum = 0;
        int scoreCount = 0;
        if (evalRows != null) {
            for (StudentArchiveVO.EvaluationItemVO e : evalRows) {
                if (e == null) {
                    continue;
                }
                if (e.getSubjectName() == null || e.getSubjectName().isBlank()) {
                    e.setSubjectName("未知科目");
                }
                evaluations.add(e);
                if (e.getScore() != null) {
                    scoreSum += e.getScore();
                    scoreCount++;
                }
            }
        }
        BigDecimal averageScore = scoreCount == 0 ? null
                : BigDecimal.valueOf(scoreSum).divide(BigDecimal.valueOf(scoreCount), 2, RoundingMode.HALF_UP);

        return StudentArchiveVO.builder()
                .studentId(studentId)
                .studentName(stu == null ? "未知" : stu.getRealName())
                .orderCount(orderCount)
                .finishedCount(finishedCount)
                .waitingCount(waitingCount)
                .lastDate(lastDate == null ? null : lastDate.toString())
                .finishedHours(finishedHours)
                .totalAmount(totalAmount)
                .subjectHours(subjectHours)
                .monthlyTrend(monthlyTrend)
                .reportCount((long) reports.size())
                .reports(reports)
                .evaluationCount((long) evaluations.size())
                .averageScore(averageScore)
                .evaluations(evaluations)
                .build();
    }

    private IPage<OrderVO> convertPage(IPage<AppointmentEntity> p) {
        List<AppointmentEntity> records = p.getRecords();
        Map<Long, UserEntity> userMap = loadUserMap(records);
        Map<Long, SubjectEntity> subjectMap = loadSubjectMap(records);
        Map<Long, RescheduleEntity> rescheduleMap = loadRescheduleMap(records);
        Map<Long, Long> tutorInfoMap = loadTutorInfoIdMap(records);
        return p.convert(o -> toVO(o, userMap, subjectMap, rescheduleMap.get(o.getId()),
                tutorInfoMap.get(o.getTutorId())));
    }

    /** 批量查订单老师当前已上架的家教信息主键（tutor.id），用于「再次预约」；无已上架记录不回填 */
    private Map<Long, Long> loadTutorInfoIdMap(List<AppointmentEntity> records) {
        List<Long> tutorUserIds = records.stream().map(AppointmentEntity::getTutorId)
                .filter(Objects::nonNull).distinct().toList();
        Map<Long, Long> map = new HashMap<>();
        if (tutorUserIds.isEmpty()) {
            return map;
        }
        List<TutorEntity> tutors = tutorMapper.selectList(new LambdaQueryWrapper<TutorEntity>()
                .in(TutorEntity::getUserId, tutorUserIds).orderByAsc(TutorEntity::getId));
        if (tutors != null) {
            for (TutorEntity t : tutors) {
                // 只有当前已上架(status=1)的家教信息才允许再次预约；待审核/已下架/驳回记录不能作为回退值
                if (t.getStatus() != null && t.getStatus() == 1) {
                    map.put(t.getUserId(), t.getId());
                }
            }
        }
        return map;
    }

    /** 批量查订单最新调课申请（每条订单只保留最新一条，避免 N+1） */
    private Map<Long, RescheduleEntity> loadRescheduleMap(List<AppointmentEntity> records) {
        List<Long> orderIds = records.stream().map(AppointmentEntity::getId)
                .filter(Objects::nonNull).distinct().toList();
        if (orderIds.isEmpty()) {
            return java.util.Collections.emptyMap();
        }
        List<RescheduleEntity> list = rescheduleMapper.selectByOrderIds(orderIds);
        Map<Long, RescheduleEntity> map = new HashMap<>();
        if (list != null) {
            for (RescheduleEntity r : list) {
                map.putIfAbsent(r.getOrderId(), r);
            }
        }
        return map;
    }

    /** 一次批量查回订单双方用户，学生/老师 id 合并去重 */
    private Map<Long, UserEntity> loadUserMap(List<AppointmentEntity> records) {
        List<Long> ids = records.stream()
                .flatMap(o -> Stream.of(o.getStudentId(), o.getTutorId()))
                .filter(Objects::nonNull)
                .distinct()
                .toList();
        return BatchLoader.load(ids, userMapper::selectBatchIds, UserEntity::getId);
    }

    /** 一次批量查回订单科目 */
    private Map<Long, SubjectEntity> loadSubjectMap(List<AppointmentEntity> records) {
        List<Long> ids = records.stream()
                .map(AppointmentEntity::getSubjectId)
                .filter(Objects::nonNull)
                .distinct()
                .toList();
        return BatchLoader.load(ids, subjectMapper::selectBatchIds, SubjectEntity::getId);
    }

    private OrderVO toVO(AppointmentEntity o, Map<Long, UserEntity> userMap,
                         Map<Long, SubjectEntity> subjectMap, RescheduleEntity r, Long tutorInfoId) {
        UserEntity stu = userMap.get(o.getStudentId());
        UserEntity tut = userMap.get(o.getTutorId());
        SubjectEntity s = subjectMap.get(o.getSubjectId());
        return OrderVO.builder()
                .id(o.getId())
                .orderNo(o.getOrderNo())
                .studentId(o.getStudentId())
                .studentName(stu == null ? null : stu.getRealName())
                .tutorId(o.getTutorId())
                .tutorName(tut == null ? null : tut.getRealName())
                .tutorInfoId(tutorInfoId)
                .subjectId(o.getSubjectId())
                .subjectName(s == null ? null : s.getName())
                .appointDate(o.getAppointDate())
                .timeSlot(o.getTimeSlot())
                .totalPrice(o.getTotalPrice())
                .status(o.getStatus())
                .statusName(o.getStatus() == null ? null : OrderDomain.statusText(o.getStatus()))
                .createTime(o.getCreateTime())
                .remindCount(o.getRemindCount())
                .lastRemindTime(o.getLastRemindTime())
                .startTime(o.getStartTime())
                .finishTime(o.getFinishTime())
                .finishSource(o.getFinishSource())
                .finishSourceLabel(OrderDomain.finishSourceText(o.getFinishSource()))
                .finishRemindCount(o.getFinishRemindCount())
                .finishLastRemindTime(o.getFinishLastRemindTime())
                .cancelReason(o.getCancelReason())
                .cancelReasonLabel(OrderDomain.cancelReasonText(o.getCancelReason()))
                .cancelNote(o.getCancelNote())
                .rejectReason(o.getStatus() != null && o.getStatus() == 5 ? o.getCancelNote() : null)
                .rescheduleId(r == null ? null : r.getId())
                .rescheduleStatus(r == null ? null : r.getStatus())
                .rescheduleStatusLabel(r == null ? null : rescheduleStatusLabel(r.getStatus()))
                .rescheduleOldDate(r == null ? null : r.getOldDate())
                .rescheduleOldSlot(r == null ? null : r.getOldSlot())
                .rescheduleNewDate(r == null ? null : r.getNewDate())
                .rescheduleNewSlot(r == null ? null : r.getNewSlot())
                .rescheduleApplyTime(r == null ? null : r.getCreateTime())
                .rescheduleHandleTime(r == null ? null : r.getHandleTime())
                .rescheduleRejectReason(r == null ? null : r.getRejectReason())
                .build();
    }

    private String rescheduleStatusLabel(Integer status) {
        if (status == null) return null;
        switch (status) {
            case 0: return "待处理";
            case 1: return "已同意";
            case 2: return "已拒绝";
            default: return "未知";
        }
    }

    @Override
    @Transactional
    public void rescheduleRequest(Long orderId, Long studentId, String newDate, String newSlot) {
        // 先锁订单行，并发重复提交调课申请时串行化「已有待处理」校验
        appointmentMapper.lockById(orderId);
        AppointmentEntity order = appointmentMapper.selectById(orderId);
        if (order == null || !order.getStudentId().equals(studentId)) {
            throw new BizException("订单不存在或无权操作");
        }
        if (order.getStatus() != OrderDomain.CONFIRMED) {
            throw new BizException("仅已预约的订单可申请调课");
        }
        // 校验新时间：统一四时段白名单 + 30 天上限
        LocalDate parsedNewDate;
        try {
            parsedNewDate = LocalDate.parse(newDate == null ? "" : newDate.trim());
        } catch (Exception e) {
            throw new BizException(400, "调课日期不合法，不能早于今天");
        }
        if (parsedNewDate.isBefore(BookingRules.today())) {
            throw new BizException(400, "调课日期不合法，不能早于今天");
        }
        if (newSlot == null || !newSlot.matches("\\d{2}:\\d{2}-\\d{2}:\\d{2}")) {
            throw new BizException(400, "时间段格式不合法");
        }
        parsedNewDate = BookingRules.requireValidDate(parsedNewDate);
        String parsedNewSlot = BookingRules.requireValidSlot(newSlot);
        // 新时间与原时间相同：无意义调课直接拒绝
        if (parsedNewDate.equals(order.getAppointDate()) && parsedNewSlot.equals(order.getTimeSlot())) {
            throw new BizException("新时间与原上课时间相同，无需申请调课");
        }
        // 教师可授课时间（二期生效）：目标日期时段不可授课时拒绝，不写调课申请、不发消息
        if (!tutorAvailabilityService.isAvailable(order.getTutorId(), parsedNewDate, parsedNewSlot)) {
            throw new BizException(400, "老师在该时段不可授课，请选择其他时间");
        }
        // 申请时就校验目标时段冲突：老师已有其他课程 / 学生自己已有其他课程。
        // 同意时仍会在锁订单、锁学生、锁老师后再次校验，防止申请后到同意前时段被抢占。
        if (appointmentMapper.countConflict(order.getTutorId(), parsedNewDate, parsedNewSlot) > 0) {
            throw new BizException("新时段已被其他预约占用，请选择其他时间");
        }
        if (appointmentMapper.countStudentConflict(order.getStudentId(), parsedNewDate, parsedNewSlot, orderId) > 0) {
            throw new BizException(STUDENT_SLOT_CONFLICT_MSG);
        }
        // 已有待处理申请不重复提交
        Long pending = rescheduleMapper.selectCount(new LambdaQueryWrapper<RescheduleEntity>()
                .eq(RescheduleEntity::getOrderId, orderId)
                .eq(RescheduleEntity::getStatus, 0));
        if (pending != null && pending > 0) {
            throw new BizException(409, "已有待处理的调课申请，请等待老师回复");
        }
        RescheduleEntity r = new RescheduleEntity();
        r.setOrderId(orderId);
        r.setStudentId(studentId);
        r.setOldDate(order.getAppointDate());
        r.setOldSlot(order.getTimeSlot());
        r.setNewDate(parsedNewDate);
        r.setNewSlot(parsedNewSlot);
        r.setStatus(0);
        r.setCreateTime(LocalDateTime.now());
        rescheduleMapper.insert(r);
        messageService.send(studentId, order.getTutorId(), 2,
                "学生申请调课，订单号：" + order.getOrderNo() + "，原时间："
                        + order.getAppointDate() + " " + order.getTimeSlot() + "，希望改为："
                        + parsedNewDate + " " + parsedNewSlot + "，请及时处理");
    }

    @Override
    @Transactional
    public void rescheduleAccept(Long orderId, Long tutorId) {
        appointmentMapper.lockById(orderId);
        AppointmentEntity order = appointmentMapper.selectById(orderId);
        if (order == null || !order.getTutorId().equals(tutorId)) {
            throw new BizException("订单不存在或无权操作");
        }
        if (order.getStatus() == null || order.getStatus() != OrderDomain.CONFIRMED) {
            throw new BizException(400, "订单当前不是已预约状态，无法同意调课");
        }
        RescheduleEntity r = rescheduleMapper.selectOne(new LambdaQueryWrapper<RescheduleEntity>()
                .eq(RescheduleEntity::getOrderId, orderId)
                .eq(RescheduleEntity::getStatus, 0)
                .orderByDesc(RescheduleEntity::getCreateTime)
                .last("limit 1"));
        if (r == null) {
            throw new BizException("没有待处理的调课申请");
        }
        LocalDate newDate = BookingRules.requireValidDate(r.getNewDate());
        String newSlot = BookingRules.requireValidSlot(r.getNewSlot());
        // 锁学生行，避免调课同意与另一笔并发下单/调课把同一学生排进同一时段
        userMapper.lockById(order.getStudentId());
        // 锁老师行：两个不同学生同时同意调课到同一老师同一时段时串行化冲突校验，避免并发穿透
        tutorMapper.lockByUserId(tutorId);
        // 同意前重新检查可授课时间（申请时可用，同意前老师可能已停课）；不通过不改订单/不写CAS/不发消息
        if (!tutorAvailabilityService.isAvailable(tutorId, newDate, newSlot)) {
            throw new BizException(409, "老师在该时段已不可授课，请驳回并与学生重新协商");
        }
        // 老师新时段冲突校验（排除当前订单本身）
        if (appointmentMapper.countConflict(tutorId, newDate, newSlot) > 0) {
            throw new BizException("新时段已被其他预约占用，请与学生协商其他时间");
        }
        // 学生自身课表校验：排除当前订单，避免被自己的原订单拦下
        if (appointmentMapper.countStudentConflict(
                order.getStudentId(), newDate, newSlot, orderId) > 0) {
            throw new BizException(STUDENT_SLOT_CONFLICT_MSG);
        }
        LocalDateTime now = LocalDateTime.now();
        if (rescheduleMapper.handleIfPending(r.getId(), 1, now, null) != 1) {
            throw new BizException(409, "调课申请已处理，请刷新后重试");
        }
        r.setStatus(1);
        r.setHandleTime(now);
        rescheduleMapper.updateById(r);
        // 更新订单时间
        order.setAppointDate(newDate);
        order.setTimeSlot(newSlot);
        appointmentMapper.updateById(order);
        messageService.send(tutorId, order.getStudentId(), 2,
                "您的调课申请已同意，新课程时间：" + newDate + " " + newSlot);
        // 调课生效改变了订单日期与时段，看板的趋势统计需要重算
        cacheEvictor.evictDashboard(tutorId);
    }

    @Override
    @Transactional
    public void rescheduleReject(Long orderId, Long tutorId) {
        rescheduleReject(orderId, tutorId, null);
    }

    @Override
    @Transactional
    public void rescheduleReject(Long orderId, Long tutorId, String reason) {
        appointmentMapper.lockById(orderId);
        AppointmentEntity order = appointmentMapper.selectById(orderId);
        if (order == null || !order.getTutorId().equals(tutorId)) {
            throw new BizException("订单不存在或无权操作");
        }
        RescheduleEntity r = rescheduleMapper.selectOne(new LambdaQueryWrapper<RescheduleEntity>()
                .eq(RescheduleEntity::getOrderId, orderId)
                .eq(RescheduleEntity::getStatus, 0)
                .orderByDesc(RescheduleEntity::getCreateTime)
                .last("limit 1"));
        if (r == null) {
            throw new BizException("没有待处理的调课申请");
        }
        String rejectReason = reason == null ? null : reason.trim();
        if (rejectReason != null && rejectReason.isEmpty()) {
            rejectReason = null;
        }
        // reschedule.reject_reason 列为 varchar(255)，按列宽截断，避免 256~300 字的原因写库失败
        if (rejectReason != null && rejectReason.length() > 255) {
            rejectReason = rejectReason.substring(0, 255);
        }
        LocalDateTime rejectAt = LocalDateTime.now();
        if (rescheduleMapper.handleIfPending(r.getId(), 2, rejectAt, rejectReason) != 1) {
            throw new BizException(409, "调课申请已处理，请刷新后重试");
        }
        r.setStatus(2);
        r.setHandleTime(rejectAt);
        r.setRejectReason(rejectReason);
        rescheduleMapper.updateById(r);
        messageService.send(tutorId, order.getStudentId(), 2,
                "很抱歉，您的调课申请被老师拒绝，仍按原时间上课："
                        + order.getAppointDate() + " " + order.getTimeSlot()
                        + (rejectReason != null ? "，拒绝原因：" + rejectReason : ""));
    }

    private String genOrderNo() {
        // 时间戳 + 6位随机：同秒并发碰撞概率约百万分之一，配合插入冲突重试兜底
        return LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMddHHmmss"))
                + String.format("%06d", ThreadLocalRandom.current().nextInt(1000000));
    }

    @Override
    public String exportCalendarIcs(Long studentId, String month) {
        YearMonth ym = parseCalendarMonth(month);
        List<AppointmentEntity> orders = appointmentMapper.selectList(new LambdaQueryWrapper<AppointmentEntity>()
                .eq(AppointmentEntity::getStudentId, studentId)
                .between(AppointmentEntity::getAppointDate, ym.atDay(1), ym.atEndOfMonth())
                .in(AppointmentEntity::getStatus, 1, 2, 3));
        List<CalendarEntry> entries = collectCalendarEntries(orders, "课程表");
        Map<Long, UserEntity> userMap = BatchLoader.load(
                entries.stream().map(e -> e.order.getTutorId()).filter(Objects::nonNull).distinct().toList(),
                userMapper::selectBatchIds, UserEntity::getId);
        Map<Long, SubjectEntity> subjectMap = BatchLoader.load(
                entries.stream().map(e -> e.order.getSubjectId()).filter(Objects::nonNull).distinct().toList(),
                subjectMapper::selectBatchIds, SubjectEntity::getId);
        List<IcsUtil.Event> events = new ArrayList<>();
        for (CalendarEntry e : entries) {
            AppointmentEntity o = e.order;
            String subjectName = resolveCalendarSubjectName(subjectMap.get(o.getSubjectId()));
            String tutorName = resolveCalendarName(userMap.get(o.getTutorId()), "老师");
            StringBuilder desc = new StringBuilder();
            desc.append("订单号：").append(o.getOrderNo() == null ? "-" : o.getOrderNo())
                    .append("\n状态：").append(OrderDomain.statusText(o.getStatus()))
                    .append("\n时间：").append(o.getAppointDate()).append(" ").append(o.getTimeSlot());
            if (o.getTotalPrice() != null) {
                desc.append("\n金额：¥").append(o.getTotalPrice().setScale(2, RoundingMode.HALF_UP).toPlainString());
            }
            events.add(new IcsUtil.Event("tutor-order-" + o.getId() + "@tutor-platform",
                    e.start, e.end,
                    "家教课程：" + subjectName + " · " + tutorName,
                    desc.toString()));
        }
        return IcsUtil.buildCalendar(events, Instant.now());
    }

    @Override
    public String exportTeachingCalendarIcs(Long tutorId, String month) {
        YearMonth ym = parseCalendarMonth(month);
        List<AppointmentEntity> orders = appointmentMapper.selectList(new LambdaQueryWrapper<AppointmentEntity>()
                .eq(AppointmentEntity::getTutorId, tutorId)
                .between(AppointmentEntity::getAppointDate, ym.atDay(1), ym.atEndOfMonth())
                .in(AppointmentEntity::getStatus, 1, 2, 3));
        List<CalendarEntry> entries = collectCalendarEntries(orders, "授课日历");
        Map<Long, UserEntity> studentMap = BatchLoader.load(
                entries.stream().map(e -> e.order.getStudentId()).filter(Objects::nonNull).distinct().toList(),
                userMapper::selectBatchIds, UserEntity::getId);
        Map<Long, SubjectEntity> subjectMap = BatchLoader.load(
                entries.stream().map(e -> e.order.getSubjectId()).filter(Objects::nonNull).distinct().toList(),
                subjectMapper::selectBatchIds, SubjectEntity::getId);
        List<IcsUtil.Event> events = new ArrayList<>();
        for (CalendarEntry e : entries) {
            AppointmentEntity o = e.order;
            String subjectName = resolveCalendarSubjectName(subjectMap.get(o.getSubjectId()));
            String studentName = resolveCalendarName(studentMap.get(o.getStudentId()), "（未知）");
            StringBuilder desc = new StringBuilder();
            desc.append("订单号：").append(o.getOrderNo() == null ? "-" : o.getOrderNo())
                    .append("\n状态：").append(OrderDomain.statusText(o.getStatus()))
                    .append("\n时间：").append(o.getAppointDate()).append(" ").append(o.getTimeSlot());
            if (o.getTotalPrice() != null) {
                desc.append("\n金额：¥").append(o.getTotalPrice().setScale(2, RoundingMode.HALF_UP).toPlainString());
            }
            desc.append("\n学生：").append(studentName);
            events.add(new IcsUtil.Event("tutor-teaching-" + o.getId() + "@tutor-platform",
                    e.start, e.end,
                    "家教授课：" + subjectName + " · 学生" + studentName,
                    desc.toString()));
        }
        return IcsUtil.buildCalendar(events, Instant.now());
    }

    /** 过滤有效状态、跳过无效时段/空 ID，并按开始时间→订单 ID 稳定排序 */
    private List<CalendarEntry> collectCalendarEntries(List<AppointmentEntity> orders, String scene) {
        List<CalendarEntry> entries = new ArrayList<>();
        if (orders == null) {
            return entries;
        }
        for (AppointmentEntity o : orders) {
            Integer st = o.getStatus();
            if (st == null || (st != 1 && st != 2 && st != 3)) {
                continue;
            }
            Instant[] range = IcsUtil.parseSlot(o.getAppointDate(), o.getTimeSlot());
            if (o.getId() == null || range == null) {
                log.warn("导出{}跳过无效订单: orderId={}, appointDate={}, timeSlot={}",
                        scene, o.getId(), o.getAppointDate(), o.getTimeSlot());
                continue;
            }
            entries.add(new CalendarEntry(o, range[0], range[1]));
        }
        entries.sort(Comparator.comparing((CalendarEntry e) -> e.start)
                .thenComparingLong(e -> e.order.getId()));
        return entries;
    }

    /** 严格校验导出月份 YYYY-MM：缺失/格式非法/月份不存在均返回 400 */
    private YearMonth parseCalendarMonth(String month) {
        if (month == null || month.isBlank()) {
            throw new BizException(400, "月份参数不能为空，格式 YYYY-MM");
        }
        if (!month.matches("\\d{4}-\\d{2}")) {
            throw new BizException(400, "月份格式不正确，应为 YYYY-MM（如 2026-12）");
        }
        try {
            return YearMonth.parse(month);
        } catch (DateTimeParseException e) {
            throw new BizException(400, "月份不存在或格式不正确，应为 YYYY-MM（如 2026-12）");
        }
    }

    private String resolveCalendarSubjectName(SubjectEntity subject) {
        return subject == null || subject.getName() == null || subject.getName().isBlank()
                ? "未知科目" : subject.getName();
    }

    private String resolveCalendarName(UserEntity user, String fallback) {
        if (user != null) {
            if (user.getRealName() != null && !user.getRealName().isBlank()) {
                return user.getRealName();
            }
            if (user.getUsername() != null && !user.getUsername().isBlank()) {
                return user.getUsername();
            }
        }
        return fallback;
    }

    /** 导出时保留订单与已换算的起止时间，便于按开始时间排序 */
    private static final class CalendarEntry {
        final AppointmentEntity order;
        final Instant start;
        final Instant end;

        CalendarEntry(AppointmentEntity order, Instant start, Instant end) {
            this.order = order;
            this.start = start;
            this.end = end;
        }
    }
}
