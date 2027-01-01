package com.tutor.platform.controller;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.tutor.platform.common.ApiResponse;
import com.tutor.platform.common.BizException;
import com.tutor.platform.common.CacheEvictor;
import com.tutor.platform.config.PenaltyProperties;
import com.tutor.platform.config.OrderTimeoutProperties;
import com.tutor.platform.common.MaskUtil;
import com.tutor.platform.common.PageParam;
import com.tutor.platform.common.PageResult;
import com.tutor.platform.common.UserContext;
import com.tutor.platform.dto.TutorAvailabilityBatchExceptionDTO;
import com.tutor.platform.dto.TutorAvailabilityExceptionDTO;
import com.tutor.platform.dto.TutorAvailabilitySaveDTO;
import com.tutor.platform.entity.AppointmentEntity;
import com.tutor.platform.entity.AdminLogEntity;
import com.tutor.platform.entity.SubjectEntity;
import com.tutor.platform.entity.TutorEntity;
import com.tutor.platform.entity.TutorCertEntity;
import com.tutor.platform.entity.UserEntity;
import com.tutor.platform.entity.ComplaintEntity;
import com.tutor.platform.entity.TutorViolationEntity;
import com.tutor.platform.mapper.AdminLogMapper;
import com.tutor.platform.mapper.AppointmentMapper;
import com.tutor.platform.mapper.ComplaintMapper;
import com.tutor.platform.mapper.SubjectMapper;
import com.tutor.platform.mapper.TutorCertMapper;
import com.tutor.platform.mapper.TutorMapper;
import com.tutor.platform.mapper.TutorViolationMapper;
import com.tutor.platform.mapper.UserMapper;
import com.tutor.platform.security.AdminLog;
import com.tutor.platform.security.RequireRole;
import com.tutor.platform.security.UserStatusCache;
import com.tutor.platform.service.OrderService;
import com.tutor.platform.service.TutorAvailabilityService;
import com.tutor.platform.service.TutorService;
import com.tutor.platform.service.UserService;
import com.tutor.platform.vo.AdminTutorAuditVO;
import com.tutor.platform.vo.AdminUserVO;
import com.tutor.platform.vo.OrderVO;
import com.tutor.platform.vo.TutorAvailabilityVO;
import com.tutor.platform.vo.TutorOptionVO;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * 管理员接口：审核家教信息、用户管理、订单监管、数据统计（全角色双端登录，管理功能 Web/移动端均可触达）
 */
@Tag(name = "管理员")
@RestController
@RequestMapping("/api/admin")
@RequiredArgsConstructor
public class AdminController {

    private static final int TOP_TUTOR_LIMIT = 5;

    private final TutorService tutorService;
    private final OrderService orderService;
    private final UserService userService;
    private final UserMapper userMapper;
    private final TutorMapper tutorMapper;
    private final TutorCertMapper tutorCertMapper;
    private final AppointmentMapper appointmentMapper;
    private final AdminLogMapper adminLogMapper;
    private final SubjectMapper subjectMapper;
    private final TutorViolationMapper tutorViolationMapper;
    private final ComplaintMapper complaintMapper;
    private final PenaltyProperties penaltyProperties;
    private final OrderTimeoutProperties orderTimeoutProperties;
    private final UserStatusCache userStatusCache;
    private final CacheEvictor cacheEvictor;
    private final TutorAvailabilityService tutorAvailabilityService;

    @Operation(summary = "全量订单监管（按状态/关键词/授课日期筛选）")
    @GetMapping("/orders")
    @RequireRole({UserContext.ROLE_ADMIN})
    public ApiResponse<PageResult<OrderVO>> orders(
            @RequestParam(required = false) Integer status,
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate startDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate endDate,
            @RequestParam(defaultValue = "1") long page,
            @RequestParam(defaultValue = "10") long size) {
        IPage<OrderVO> p = orderService.adminPage(status, keyword, startDate, endDate, page, size);
        return ApiResponse.ok(PageResult.of(p));
    }

    @Operation(summary = "管理端订单详情")
    @GetMapping("/orders/{id}")
    @RequireRole({UserContext.ROLE_ADMIN})
    public ApiResponse<OrderVO> orderDetail(@PathVariable Long id) {
        return ApiResponse.ok(orderService.adminOrderDetail(id));
    }

    @Operation(summary = "新增科目分类")
    @PostMapping("/subjects")
    @RequireRole({UserContext.ROLE_ADMIN})
    @AdminLog(action = "新增科目", targetType = "subject", detail = "#name")
    public ApiResponse<Long> addSubject(@RequestParam String name,
                                        @RequestParam(defaultValue = "0") long parentId,
                                        @RequestParam(defaultValue = "0") int sort) {
        if (name == null || name.isBlank()) {
            throw new com.tutor.platform.common.BizException(400, "科目名称不能为空");
        }
        if (name.length() > 50) {
            throw new com.tutor.platform.common.BizException(400, "科目名称不能超过50字");
        }
        Long exists = subjectMapper.selectCount(new LambdaQueryWrapper<com.tutor.platform.entity.SubjectEntity>()
                .eq(com.tutor.platform.entity.SubjectEntity::getName, name.trim()));
        if (exists != null && exists > 0) {
            throw new com.tutor.platform.common.BizException(400, "科目名称已存在");
        }
        com.tutor.platform.entity.SubjectEntity s = new com.tutor.platform.entity.SubjectEntity();
        s.setName(name.trim());
        s.setParentId(parentId);
        s.setSort(sort);
        subjectMapper.insert(s);
        return ApiResponse.ok(s.getId());
    }

    @Operation(summary = "修改科目分类")
    @PutMapping("/subjects/{id}")
    @RequireRole({UserContext.ROLE_ADMIN})
    @AdminLog(action = "修改科目", targetType = "subject", target = "#id",
            detail = "#name == null ? '修改' : '重命名为：' + #name")
    public ApiResponse<Void> updateSubject(@PathVariable Long id,
                                           @RequestParam(required = false) String name,
                                           @RequestParam(required = false) Integer sort) {
        com.tutor.platform.entity.SubjectEntity old = subjectMapper.selectById(id);
        if (old == null) {
            throw new com.tutor.platform.common.BizException(404, "科目不存在");
        }
        if (name != null) {
            String n = name.trim();
            if (n.isEmpty() || n.length() > 50) {
                throw new com.tutor.platform.common.BizException(400, "科目名称需为1-50字");
            }
            Long exists = subjectMapper.selectCount(new LambdaQueryWrapper<com.tutor.platform.entity.SubjectEntity>()
                    .eq(com.tutor.platform.entity.SubjectEntity::getName, n)
                    .ne(com.tutor.platform.entity.SubjectEntity::getId, id));
            if (exists != null && exists > 0) {
                throw new com.tutor.platform.common.BizException(400, "科目名称已存在");
            }
            old.setName(n);
        }
        if (sort != null) {
            old.setSort(sort);
        }
        subjectMapper.updateById(old);
        return ApiResponse.ok();
    }

    @Operation(summary = "删除科目分类（被家教引用时禁止删除）")
    @DeleteMapping("/subjects/{id}")
    @RequireRole({UserContext.ROLE_ADMIN})
    @AdminLog(action = "删除科目", targetType = "subject", target = "#id", detail = "删除科目")
    public ApiResponse<Void> deleteSubject(@PathVariable Long id) {
        com.tutor.platform.entity.SubjectEntity old = subjectMapper.selectById(id);
        if (old == null) {
            throw new com.tutor.platform.common.BizException(404, "科目不存在");
        }
        Long child = subjectMapper.selectCount(new LambdaQueryWrapper<com.tutor.platform.entity.SubjectEntity>()
                .eq(com.tutor.platform.entity.SubjectEntity::getParentId, id));
        if (child != null && child > 0) {
            throw new com.tutor.platform.common.BizException(400, "该科目存在子分类，无法删除");
        }
        Long ref = tutorMapper.selectCount(new LambdaQueryWrapper<TutorEntity>()
                .eq(TutorEntity::getSubjectId, id));
        if (ref != null && ref > 0) {
            throw new com.tutor.platform.common.BizException(400, "该科目已被" + ref + "条家教信息引用，无法删除");
        }
        subjectMapper.deleteById(id);
        return ApiResponse.ok();
    }

    @Operation(summary = "审核家教信息（通过/驳回）")
    @PutMapping("/tutors/{id}/audit")
    @RequireRole({UserContext.ROLE_ADMIN})
    @AdminLog(action = "审核家教", targetType = "tutor", target = "#id",
            detail = "#pass ? '审核通过' : '审核驳回'" +
                    " + (#reason != null && #reason.length() > 0 ? '，原因：' + #reason : '')")
    public ApiResponse<Void> audit(@PathVariable Long id,
                                   @RequestParam boolean pass,
                                   @RequestParam(required = false) String reason) {
        tutorService.audit(id, pass, reason);
        return ApiResponse.ok();
    }

    @Operation(summary = "待审核家教信息列表（含老师账号/科目完整信息，供审核详情弹窗）")
    @GetMapping("/tutors/pending")
    @RequireRole({UserContext.ROLE_ADMIN})
    public ApiResponse<List<AdminTutorAuditVO>> pendingTutors() {
        List<TutorEntity> tutors = tutorMapper.selectList(new LambdaQueryWrapper<TutorEntity>()
                .eq(TutorEntity::getStatus, 0).orderByDesc(TutorEntity::getCreateTime));
        List<Long> uids = tutors.stream().map(TutorEntity::getUserId).distinct().toList();
        Map<Long, UserEntity> umap = new HashMap<>();
        if (!uids.isEmpty()) {
            userMapper.selectBatchIds(uids).forEach(u -> umap.put(u.getId(), u));
        }
        List<Long> sids = tutors.stream().map(TutorEntity::getSubjectId).filter(java.util.Objects::nonNull)
                .distinct().toList();
        Map<Long, String> smap = new HashMap<>();
        if (!sids.isEmpty()) {
            subjectMapper.selectBatchIds(sids).forEach(s -> smap.put(s.getId(), s.getName()));
        }
        Map<Long, TutorCertEntity> certMap = new HashMap<>();
        if (!uids.isEmpty()) {
            // tutor_cert.tutor_id 存的是老师 user.id；按提交时间/ID倒序，同一老师取最新一条认证申请
            List<TutorCertEntity> certs = tutorCertMapper.selectList(new LambdaQueryWrapper<TutorCertEntity>()
                    .in(TutorCertEntity::getTutorId, uids)
                    .orderByDesc(TutorCertEntity::getCreateTime)
                    .orderByDesc(TutorCertEntity::getId));
            for (TutorCertEntity c : certs) {
                certMap.putIfAbsent(c.getTutorId(), c);
            }
        }
        List<AdminTutorAuditVO> result = new ArrayList<>();
        for (TutorEntity t : tutors) {
            UserEntity u = umap.get(t.getUserId());
            TutorCertEntity cert = certMap.get(t.getUserId());
            result.add(AdminTutorAuditVO.builder()
                    .id(t.getId()).userId(t.getUserId())
                    .tutorName(u == null ? "未知" : u.getRealName())
                    .username(u == null ? null : u.getUsername())
                    .avatar(u == null ? null : u.getAvatar())
                    .phone(MaskUtil.maskPhone(u == null ? null : u.getPhone()))
                    .subjectId(t.getSubjectId()).subjectName(smap.get(t.getSubjectId()))
                    .grade(t.getGrade()).gradeLevel(t.getGradeLevel())
                    .price(t.getPrice()).introduce(t.getIntroduce()).city(t.getCity())
                    .school(t.getSchool()).major(t.getMajor())
                    .status(t.getStatus()).certStatus(t.getCertStatus())
                    .certType(cert == null ? null : cert.getCertType())
                    .certNo(cert == null ? null : cert.getCertNo())
                    .certUrl(cert == null ? null : cert.getCertUrl())
                    .certNote(cert == null ? null : cert.getNote())
                    .certCreateTime(cert == null ? null : cert.getCreateTime())
                    .certTime(t.getCertTime())
                    .creditScore(t.getCreditScore()).createTime(t.getCreateTime())
                    .build());
        }
        return ApiResponse.ok(result);
    }

    @Operation(summary = "管理员查看指定老师可授课排班（周模板+日期例外+未来30天未完成订单计数）")
    @GetMapping("/tutors/{tutorUserId}/availability")
    @RequireRole({UserContext.ROLE_ADMIN})
    public ApiResponse<TutorAvailabilityVO> tutorAvailability(@PathVariable Long tutorUserId) {
        requireTutorRole(tutorUserId);
        return ApiResponse.ok(tutorAvailabilityService.getMyAvailability(tutorUserId));
    }

    @Operation(summary = "管理员保存指定老师周可授课模板（干预）")
    @PutMapping("/tutors/{tutorUserId}/availability")
    @RequireRole({UserContext.ROLE_ADMIN})
    @AdminLog(action = "干预老师排班模板", targetType = "tutor", target = "#tutorUserId",
            detail = "'管理员保存老师周模板（28条）'")
    public ApiResponse<TutorAvailabilityVO> saveTutorAvailability(@PathVariable Long tutorUserId,
                                                                  @RequestBody TutorAvailabilitySaveDTO dto) {
        requireTutorRole(tutorUserId);
        return ApiResponse.ok(tutorAvailabilityService.saveMyAvailability(tutorUserId, dto));
    }

    @Operation(summary = "管理员设置指定老师日期例外（停课/加开）")
    @PutMapping("/tutors/{tutorUserId}/availability/exceptions")
    @RequireRole({UserContext.ROLE_ADMIN})
    @AdminLog(action = "干预老师日期例外", targetType = "tutor", target = "#tutorUserId",
            detail = "#dto.date + ' ' + #dto.timeSlot + (#dto.available != null && #dto.available ? ' 临时加开' : ' 停课')")
    public ApiResponse<TutorAvailabilityVO> saveTutorAvailabilityException(@PathVariable Long tutorUserId,
                                                                           @RequestBody TutorAvailabilityExceptionDTO dto) {
        requireTutorRole(tutorUserId);
        return ApiResponse.ok(tutorAvailabilityService.saveException(tutorUserId, dto));
    }

    @Operation(summary = "管理员批量设置指定老师日期例外（批量节假日/连续停课）")
    @PutMapping("/tutors/{tutorUserId}/availability/exceptions/batch")
    @RequireRole({UserContext.ROLE_ADMIN})
    @AdminLog(action = "批量干预老师排班", targetType = "tutor", target = "#tutorUserId",
            detail = "#dto.startDate + '~' + #dto.endDate + (#dto.available != null && #dto.available ? ' 批量加开' : ' 批量停课')")
    public ApiResponse<TutorAvailabilityVO> saveTutorAvailabilityExceptionBatch(@PathVariable Long tutorUserId,
                                                                                @RequestBody TutorAvailabilityBatchExceptionDTO dto) {
        requireTutorRole(tutorUserId);
        return ApiResponse.ok(tutorAvailabilityService.saveExceptionBatch(tutorUserId, dto));
    }

    @Operation(summary = "管理员删除指定老师日期例外")
    @DeleteMapping("/tutors/{tutorUserId}/availability/exceptions")
    @RequireRole({UserContext.ROLE_ADMIN})
    @AdminLog(action = "删除老师日期例外", targetType = "tutor", target = "#tutorUserId",
            detail = "#date + ' ' + #timeSlot")
    public ApiResponse<TutorAvailabilityVO> deleteTutorAvailabilityException(@PathVariable Long tutorUserId,
                                                                             @RequestParam("date") String date,
                                                                             @RequestParam("timeSlot") String timeSlot) {
        requireTutorRole(tutorUserId);
        return ApiResponse.ok(tutorAvailabilityService.deleteException(tutorUserId, date, timeSlot));
    }

    @Operation(summary = "管理员清理全部老师过期日期例外（仅删除今天之前的例外）")
    @DeleteMapping("/availability/exceptions/expired")
    @RequireRole({UserContext.ROLE_ADMIN})
    @AdminLog(action = "清理过期日期例外", detail = "'清理全部老师过期日期例外'")
    public ApiResponse<Integer> cleanupExpiredAvailabilityExceptions() {
        return ApiResponse.ok(tutorAvailabilityService.cleanupExpiredExceptions(null));
    }

    private void requireTutorRole(Long tutorUserId) {
        UserEntity u = tutorUserId == null ? null : userMapper.selectById(tutorUserId);
        if (u == null || u.getRole() == null || u.getRole() != UserContext.ROLE_TUTOR) {
            throw new BizException(404, "老师不存在或不是老师账号");
        }
    }

    @Operation(summary = "违规筛选下拉：全部老师账号（按 user_id 去重，含待审/下架）")
    @GetMapping("/tutor-options")
    @RequireRole({UserContext.ROLE_ADMIN})
    public ApiResponse<List<TutorOptionVO>> tutorOptions() {
        List<UserEntity> teachers = userMapper.selectList(new LambdaQueryWrapper<UserEntity>()
                .eq(UserEntity::getRole, 2).orderByAsc(UserEntity::getId));
        List<Long> uids = teachers.stream().map(UserEntity::getId).toList();
        Map<Long, TutorEntity> tutorByUser = new HashMap<>();
        if (!uids.isEmpty()) {
            tutorMapper.selectList(new LambdaQueryWrapper<TutorEntity>()
                    .in(TutorEntity::getUserId, uids).orderByDesc(TutorEntity::getId))
                    .forEach(t -> tutorByUser.putIfAbsent(t.getUserId(), t));
        }
        List<Long> sids = tutorByUser.values().stream().map(TutorEntity::getSubjectId)
                .filter(java.util.Objects::nonNull).distinct().toList();
        Map<Long, String> smap = new HashMap<>();
        if (!sids.isEmpty()) {
            subjectMapper.selectBatchIds(sids).forEach(s -> smap.put(s.getId(), s.getName()));
        }
        List<TutorOptionVO> result = new ArrayList<>();
        for (UserEntity u : teachers) {
            TutorEntity t = tutorByUser.get(u.getId());
            result.add(TutorOptionVO.builder()
                    .tutorId(u.getId())
                    .tutorName(u.getRealName() == null ? u.getUsername() : u.getRealName())
                    .subjectName(t == null ? null : smap.get(t.getSubjectId()))
                    .tutorStatus(t == null ? null : t.getStatus())
                    .build());
        }
        return ApiResponse.ok(result);
    }

    @Operation(summary = "用户列表")
    @GetMapping("/users")
    @RequireRole({UserContext.ROLE_ADMIN})
    public ApiResponse<PageResult<AdminUserVO>> users(@RequestParam(defaultValue = "1") long page,
                                                      @RequestParam(defaultValue = "10") long size) {
        IPage<UserEntity> p = userMapper.selectPage(
                new Page<>(PageParam.normalizePage(page), PageParam.normalizeSize(size)),
                new LambdaQueryWrapper<UserEntity>().orderByDesc(UserEntity::getCreateTime));
        // 本页老师用户：批量查 tutor 行与本月违规次数（各一次查询，避免 N+1）
        List<UserEntity> records = p.getRecords();
        List<Long> tutorUserIds = records.stream()
                .filter(u -> u.getRole() != null && u.getRole() == 2)
                .map(UserEntity::getId)
                .collect(java.util.stream.Collectors.toList());
        Map<Long, TutorEntity> tutorByUser = new HashMap<>();
        Map<Long, Integer> monthlyCount = new HashMap<>();
        if (!tutorUserIds.isEmpty()) {
            List<TutorEntity> tutors = tutorMapper.selectList(new LambdaQueryWrapper<TutorEntity>()
                    .in(TutorEntity::getUserId, tutorUserIds).orderByAsc(TutorEntity::getId));
            if (tutors != null) {
                for (TutorEntity t : tutors) {
                    tutorByUser.putIfAbsent(t.getUserId(), t);
                }
            }
            java.time.LocalDateTime monthStart = java.time.LocalDateTime.now()
                    .withDayOfMonth(1).toLocalDate().atStartOfDay();
            List<Map<String, Object>> rows = tutorViolationMapper.countMonthlyGroupByTutorIds(
                    tutorUserIds, monthStart, monthStart.plusMonths(1));
            if (rows != null) {
                for (Map<String, Object> row : rows) {
                    Long tid = null;
                    Long cnt = 0L;
                    for (Map.Entry<String, Object> e : row.entrySet()) {
                        if (e.getKey() != null && e.getKey().equalsIgnoreCase("tutorId")
                                && e.getValue() instanceof Number) {
                            tid = ((Number) e.getValue()).longValue();
                        } else if (e.getKey() != null && e.getKey().equalsIgnoreCase("cnt")
                                && e.getValue() instanceof Number) {
                            cnt = ((Number) e.getValue()).longValue();
                        }
                    }
                    if (tid != null) {
                        monthlyCount.put(tid, cnt.intValue());
                    }
                }
            }
        }
        // 实体转 VO：手机号脱敏；VO 中不含密码字段，从结构上杜绝泄漏
        IPage<AdminUserVO> vo = p.convert(u -> {
            TutorEntity t = u.getRole() != null && u.getRole() == 2 ? tutorByUser.get(u.getId()) : null;
            boolean banned = t != null && u.getStatus() != null && u.getStatus() == 0
                    && u.getFreezeUntil() == null && t.getViolationCount() != null
                    && t.getViolationCount() >= penaltyProperties.getBanCount();
            return AdminUserVO.builder()
                    .id(u.getId())
                    .username(u.getUsername())
                    .role(u.getRole())
                    .realName(u.getRealName())
                    .phone(MaskUtil.maskPhone(u.getPhone()))
                    .avatar(u.getAvatar())
                    .status(u.getStatus())
                    .createTime(u.getCreateTime())
                    .monthlyViolationCount(monthlyCount.getOrDefault(u.getId(), 0))
                    .restrictUntil(t == null ? null : t.getRestrictUntil())
                    .freezeUntil(u.getFreezeUntil())
                    .banned(banned)
                    .creditScore(t == null ? null : t.getCreditScore())
                    .violationCount(t == null ? null : t.getViolationCount())
                    .penaltyOffline(t == null ? null : t.getPenaltyOffline())
                    .tutorStatus(t == null ? null : t.getStatus())
                    .build();
        });
        return ApiResponse.ok(PageResult.of(vo));
    }

    @Operation(summary = "用户管理：禁用/启用")
    @PutMapping("/users/{id}/status")
    @RequireRole({UserContext.ROLE_ADMIN})
    @AdminLog(action = "用户状态变更", targetType = "user", target = "#id",
            detail = "(#status == 1 ? '启用用户' : '禁用用户') + (#reason != null && #reason.length() > 0 ? '，原因：' + #reason : '')")
    public ApiResponse<Void> changeUserStatus(@PathVariable Long id, @RequestParam Integer status,
                                              @RequestParam(required = false) String reason) {
        if (status == null || (status != 0 && status != 1)) {
            throw new com.tutor.platform.common.BizException(400, "用户状态只能为 0 或 1");
        }
        if (status == 1) {
            // 启用：状态置 1 并清空冻结截止时间
            userMapper.updateStatusAndFreeze(id, 1, null);
            // 只恢复「因处罚被强制下架」的家教信息，老师主动下架的不动
            int relisted = tutorMapper.restoreAfterPenalty(id);
            if (relisted > 0) {
                cacheEvictor.evictTutorList();
            }
            cacheEvictor.evictDashboard(id);
        } else {
            // 禁用：只改 status，不写 freeze_until，避免被自动解冻任务误恢复；
            // 同时强制下架该老师的家教信息，防止禁用后仍出现在列表、还能被下单
            userMapper.updateStatusOnly(id, 0);
            tutorMapper.offlineForPenalty(id);
            cacheEvictor.evictTutorList();
            cacheEvictor.evictDashboard(id);
        }
        // 立即清状态缓存，旧 token 下一次请求就会被拒绝
        userStatusCache.evict(id);
        return ApiResponse.ok();
    }

    @Operation(summary = "用户管理：解冻/解封（恢复账号并恢复因处罚强制的下架）")
    @PutMapping("/users/{id}/unfreeze")
    @RequireRole({UserContext.ROLE_ADMIN})
    @AdminLog(action = "解冻/解封用户", targetType = "user", target = "#id",
            detail = "'解除冻结/封禁并恢复可接单' + (#reason != null && #reason.length() > 0 ? '，原因：' + #reason : '')")
    public ApiResponse<Void> unfreezeUser(@PathVariable Long id,
                                          @RequestParam(required = false) String reason) {
        userMapper.updateStatusAndFreeze(id, 1, null);
        int relisted = tutorMapper.restoreAfterPenalty(id);
        if (relisted > 0) {
            cacheEvictor.evictTutorList();
        }
        cacheEvictor.evictDashboard(id);
        userStatusCache.evict(id);
        return ApiResponse.ok();
    }

    @Operation(summary = "用户管理：解除老师限制接单")
    @PutMapping("/users/{id}/restriction/clear")
    @RequireRole({UserContext.ROLE_ADMIN})
    @AdminLog(action = "解除接单限制", targetType = "user", target = "#id",
            detail = "'解除接单限制（正常账号恢复处罚下架；禁用/冻结账号保留处罚下架标记，解封后恢复）' + (#reason != null && #reason.length() > 0 ? '，原因：' + #reason : '')")
    public ApiResponse<Void> clearRestriction(@PathVariable Long id,
                                              @RequestParam(required = false) String reason) {
        UserEntity user = userMapper.selectById(id);
        boolean active = user != null && user.getStatus() != null && user.getStatus() == 1
                && user.getFreezeUntil() == null;
        // 仅当账号正常（未禁用/冻结/封禁）才恢复因处罚强制下架的家教信息；主动下架的保持下架
        if (active) {
            tutorMapper.restoreAfterPenalty(id);
            tutorMapper.clearRestriction(id);
        } else {
            // 账号仍被禁用/冻结：只清限制字段，保留处罚下架标记，待解冻/解封时恢复上架
            tutorMapper.clearRestrictionKeepOffline(id);
        }
        cacheEvictor.evictTutorList();
        cacheEvictor.evictDashboard(id);
        userStatusCache.evict(id);
        return ApiResponse.ok();
    }

    @Operation(summary = "用户管理：重置密码（返回一次性临时密码）")
    @PutMapping("/users/{userId}/reset-password")
    @RequireRole({UserContext.ROLE_ADMIN})
    @AdminLog(action = "重置密码", targetType = "user", target = "#userId",
            detail = "'管理员重置为临时密码' + (#reason != null && #reason.length() > 0 ? '，原因：' + #reason : '')")
    public ApiResponse<String> resetUserPassword(@PathVariable Long userId,
                                                 @RequestParam(required = false) String reason) {
        return ApiResponse.ok(userService.resetPasswordByAdmin(userId, UserContext.getUid()));
    }

    @Operation(summary = "管理员操作日志（操作人/动作/时间/关键词筛选）")
    @GetMapping("/logs")
    @RequireRole({UserContext.ROLE_ADMIN})
    public ApiResponse<PageResult<AdminLogEntity>> logs(
            @RequestParam(defaultValue = "1") long page,
            @RequestParam(defaultValue = "10") long size,
            @RequestParam(required = false) String operator,
            @RequestParam(required = false) String action,
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate startDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate endDate) {
        LambdaQueryWrapper<AdminLogEntity> qw = new LambdaQueryWrapper<>();
        qw.like(operator != null && !operator.isBlank(), AdminLogEntity::getAdminName, operator)
                .like(action != null && !action.isBlank(), AdminLogEntity::getAction, action);
        if (startDate != null) {
            qw.ge(AdminLogEntity::getCreateTime, startDate.atStartOfDay());
        }
        if (endDate != null) {
            qw.le(AdminLogEntity::getCreateTime, endDate.atTime(LocalTime.MAX));
        }
        if (keyword != null && !keyword.isBlank()) {
            String kw = keyword.trim();
            qw.and(w -> w.like(AdminLogEntity::getDetail, kw)
                    .or().like(AdminLogEntity::getAction, kw)
                    .or().like(AdminLogEntity::getAdminName, kw)
                    .or().like(AdminLogEntity::getTargetType, kw));
        }
        qw.orderByDesc(AdminLogEntity::getCreateTime).orderByDesc(AdminLogEntity::getId);
        IPage<AdminLogEntity> p = adminLogMapper.selectPage(
                new Page<>(PageParam.normalizePage(page), PageParam.normalizeSize(size)), qw);
        return ApiResponse.ok(PageResult.of(p));
    }

    @Operation(summary = "平台数据统计（平台级指标：用户/老师/订单/成交额/状态分布/学科分布/老师完课排行/待处理治理/30天趋势）")
    @GetMapping("/stats")
    @RequireRole({UserContext.ROLE_ADMIN})
    public ApiResponse<Map<String, Object>> stats() {
        Map<String, Object> m = new LinkedHashMap<>();
        long userCount = userMapper.selectCount(null);
        long studentCount = userMapper.selectCount(new LambdaQueryWrapper<UserEntity>().eq(UserEntity::getRole, 1));
        long teacherCount = userMapper.selectCount(new LambdaQueryWrapper<UserEntity>().eq(UserEntity::getRole, 2));
        long adminCount = userMapper.selectCount(new LambdaQueryWrapper<UserEntity>().eq(UserEntity::getRole, 3));
        LocalDateTime todayStart = LocalDate.now().atStartOfDay();
        long todayNewUsers = userMapper.selectCount(new LambdaQueryWrapper<UserEntity>()
                .ge(UserEntity::getCreateTime, todayStart));
        long onlineTutorCount = tutorMapper.selectCount(new LambdaQueryWrapper<TutorEntity>()
                .eq(TutorEntity::getStatus, 1));
        long pendingTutorCount = tutorMapper.selectCount(new LambdaQueryWrapper<TutorEntity>()
                .eq(TutorEntity::getStatus, 0));
        long totalTutorRows = tutorMapper.selectCount(null);
        List<AppointmentEntity> allOrders = appointmentMapper.selectList(null);
        long orderCount = allOrders.size();
        long finishedOrderCount = 0;
        long pendingOrderCount = 0;
        long pendingInterventionCount = 0;
        LocalDateTime t3Deadline = LocalDateTime.now().minus(orderTimeoutProperties.getT3());
        long cancelledOrderCount = 0;
        BigDecimal totalIncome = BigDecimal.ZERO;
        long[] statusCounts = new long[6];
        for (AppointmentEntity o : allOrders) {
            int st = o.getStatus() == null ? -1 : o.getStatus();
            if (st >= 0 && st < 6) statusCounts[st]++;
            if (st == 3) {
                finishedOrderCount++;
                if (o.getTotalPrice() != null) totalIncome = totalIncome.add(o.getTotalPrice());
            }
            if (st == 0) {
                pendingOrderCount++;
                if (o.getCreateTime() != null && !o.getCreateTime().isAfter(t3Deadline)) {
                    pendingInterventionCount++;
                }
            }
            if (st == 4 || st == 5) cancelledOrderCount++;
        }
        List<Map<String, Object>> statusDist = new ArrayList<>();
        String[] statusNames = {"待确认", "已预约", "授课中", "已完成", "已取消", "已拒绝"};
        for (int i = 0; i < 6; i++) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("status", i);
            row.put("name", statusNames[i]);
            row.put("count", statusCounts[i]);
            statusDist.add(row);
        }
        long pendingComplaints = complaintMapper.selectCount(new LambdaQueryWrapper<ComplaintEntity>()
                .eq(ComplaintEntity::getStatus, 0));
        // 近 30 天趋势（按天聚合订单数与新增用户数）
        LocalDate today = LocalDate.now();
        LocalDate from = today.minusDays(29);
        Map<String, Long> orderByDay = new HashMap<>();
        Map<String, Long> userByDay = new HashMap<>();
        for (AppointmentEntity o : allOrders) {
            if (o.getCreateTime() != null && !o.getCreateTime().toLocalDate().isBefore(from)) {
                orderByDay.merge(o.getCreateTime().toLocalDate().toString(), 1L, Long::sum);
            }
        }
        List<UserEntity> recentUsers = userMapper.selectList(new LambdaQueryWrapper<UserEntity>()
                .ge(UserEntity::getCreateTime, from.atStartOfDay()));
        for (UserEntity u : recentUsers) {
            if (u.getCreateTime() != null) {
                userByDay.merge(u.getCreateTime().toLocalDate().toString(), 1L, Long::sum);
            }
        }
        List<Map<String, Object>> trend = new ArrayList<>();
        for (LocalDate d = from; !d.isAfter(today); d = d.plusDays(1)) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("date", d.toString());
            row.put("orders", orderByDay.getOrDefault(d.toString(), 0L));
            row.put("users", userByDay.getOrDefault(d.toString(), 0L));
            trend.add(row);
        }
        m.put("userCount", userCount);
        m.put("studentCount", studentCount);
        m.put("teacherCount", teacherCount);
        m.put("adminCount", adminCount);
        m.put("todayNewUsers", todayNewUsers);
        m.put("tutorCount", totalTutorRows);
        m.put("onlineTutorCount", onlineTutorCount);
        m.put("pendingTutorCount", pendingTutorCount);
        m.put("orderCount", orderCount);
        m.put("finishedOrderCount", finishedOrderCount);
        m.put("pendingOrderCount", pendingOrderCount);
        m.put("pendingInterventionCount", pendingInterventionCount);
        m.put("cancelledOrderCount", cancelledOrderCount);
        m.put("totalIncome", totalIncome);
        m.put("statusDistribution", statusDist);
        m.put("pendingComplaints", pendingComplaints);
        m.put("violationCount", tutorViolationMapper.selectCount(new LambdaQueryWrapper<TutorViolationEntity>()
                .eq(TutorViolationEntity::getStatus, 1)));
        m.put("trend", trend);
        m.put("subjectDistribution", buildSubjectDistribution(allOrders));
        m.put("topTutorsByFinished", buildTopTutorsByFinished(allOrders));
        return ApiResponse.ok(m);
    }

    /**
     * 学科分布：按订单 subjectId 分组统计全部订单数与已完成数；
     * 科目缺失/不存在归为「未知科目」（subjectId 保留原值，null 表示订单未填科目），
     * 排序：订单数降序 → 完课数降序 → subjectId 升序（null 最后）。无订单返回空数组。
     */
    private List<Map<String, Object>> buildSubjectDistribution(List<AppointmentEntity> allOrders) {
        Map<Long, long[]> grouped = new LinkedHashMap<>();
        for (AppointmentEntity o : allOrders) {
            long[] cnt = grouped.computeIfAbsent(o.getSubjectId(), k -> new long[2]);
            cnt[0]++;
            if (Integer.valueOf(3).equals(o.getStatus())) {
                cnt[1]++;
            }
        }
        List<Long> ids = grouped.keySet().stream().filter(Objects::nonNull).toList();
        Map<Long, String> names = new HashMap<>();
        if (!ids.isEmpty()) {
            List<SubjectEntity> subjects = subjectMapper.selectBatchIds(ids);
            if (subjects != null) {
                for (SubjectEntity s : subjects) {
                    if (s != null && s.getId() != null && s.getName() != null && !s.getName().isBlank()) {
                        names.put(s.getId(), s.getName());
                    }
                }
            }
        }
        List<Map<String, Object>> rows = new ArrayList<>();
        for (Map.Entry<Long, long[]> e : grouped.entrySet()) {
            Long sid = e.getKey();
            String name = sid == null ? null : names.get(sid);
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("subjectId", sid);
            row.put("subjectName", name == null ? "未知科目" : name);
            row.put("orderCount", e.getValue()[0]);
            row.put("finishedCount", e.getValue()[1]);
            rows.add(row);
        }
        Comparator<Map<String, Object>> byOrderCount = Comparator
                .comparingLong((Map<String, Object> r) -> ((Number) r.get("orderCount")).longValue()).reversed();
        Comparator<Map<String, Object>> byFinishedCount = Comparator
                .comparingLong((Map<String, Object> r) -> ((Number) r.get("finishedCount")).longValue()).reversed();
        Comparator<Map<String, Object>> bySubjectId = Comparator
                .<Map<String, Object>, Long>comparing(r -> (Long) r.get("subjectId"),
                        Comparator.nullsLast(Comparator.naturalOrder()));
        rows.sort(byOrderCount.thenComparing(byFinishedCount).thenComparing(bySubjectId));
        return rows;
    }

    /**
     * 老师完课排行 Top5：仅统计已完成（status=3）订单，按老师用户ID 分组；
     * 排序：完课数降序 → 完课金额降序 → tutorId 升序（null 最后），最多 5 条。无已完成订单返回空数组。
     */
    private List<Map<String, Object>> buildTopTutorsByFinished(List<AppointmentEntity> allOrders) {
        Map<Long, long[]> finishedCounts = new LinkedHashMap<>();
        Map<Long, BigDecimal> incomeByTutor = new HashMap<>();
        for (AppointmentEntity o : allOrders) {
            if (!Integer.valueOf(3).equals(o.getStatus())) {
                continue;
            }
            Long tid = o.getTutorId();
            finishedCounts.computeIfAbsent(tid, k -> new long[1])[0]++;
            if (o.getTotalPrice() != null) {
                incomeByTutor.merge(tid, o.getTotalPrice(), BigDecimal::add);
            }
        }
        List<Long> ids = finishedCounts.keySet().stream().filter(Objects::nonNull).toList();
        Map<Long, UserEntity> users = new HashMap<>();
        if (!ids.isEmpty()) {
            List<UserEntity> list = userMapper.selectBatchIds(ids);
            if (list != null) {
                for (UserEntity u : list) {
                    if (u != null && u.getId() != null) {
                        users.put(u.getId(), u);
                    }
                }
            }
        }
        List<Map<String, Object>> rows = new ArrayList<>();
        for (Map.Entry<Long, long[]> e : finishedCounts.entrySet()) {
            Long tid = e.getKey();
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("tutorId", tid);
            row.put("tutorName", resolveTutorName(tid, tid == null ? null : users.get(tid)));
            row.put("finishedCount", e.getValue()[0]);
            row.put("totalIncome", incomeByTutor.getOrDefault(tid, BigDecimal.ZERO));
            rows.add(row);
        }
        Comparator<Map<String, Object>> byFinished = Comparator
                .comparingLong((Map<String, Object> r) -> ((Number) r.get("finishedCount")).longValue()).reversed();
        Comparator<Map<String, Object>> byIncome = Comparator
                .comparing((Map<String, Object> r) -> (BigDecimal) r.get("totalIncome")).reversed();
        Comparator<Map<String, Object>> byTutorId = Comparator
                .<Map<String, Object>, Long>comparing(r -> (Long) r.get("tutorId"),
                        Comparator.nullsLast(Comparator.naturalOrder()));
        rows.sort(byFinished.thenComparing(byIncome).thenComparing(byTutorId));
        return rows.size() > TOP_TUTOR_LIMIT ? new ArrayList<>(rows.subList(0, TOP_TUTOR_LIMIT)) : rows;
    }

    /** 老师展示名：真实姓名 → 用户名 → 老师#id（tutorId 为空时回退「老师」） */
    private String resolveTutorName(Long tutorId, UserEntity u) {
        if (u != null) {
            if (u.getRealName() != null && !u.getRealName().isBlank()) {
                return u.getRealName();
            }
            if (u.getUsername() != null && !u.getUsername().isBlank()) {
                return u.getUsername();
            }
        }
        return tutorId == null ? "老师" : "老师#" + tutorId;
    }
}
