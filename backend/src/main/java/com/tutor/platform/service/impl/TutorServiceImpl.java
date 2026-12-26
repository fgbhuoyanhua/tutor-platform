package com.tutor.platform.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.tutor.platform.common.BatchLoader;
import com.tutor.platform.common.PageParam;
import com.tutor.platform.common.BizException;
import com.tutor.platform.common.CacheEvictor;
import com.tutor.platform.common.CreditRules;
import com.tutor.platform.entity.SubjectEntity;
import com.tutor.platform.entity.TutorEntity;
import com.tutor.platform.entity.UserEntity;
import com.tutor.platform.mapper.AppointmentMapper;
import com.tutor.platform.mapper.EvaluationMapper;
import com.tutor.platform.mapper.SubjectMapper;
import com.tutor.platform.mapper.TutorMapper;
import com.tutor.platform.mapper.UserMapper;
import com.tutor.platform.service.MessageService;
import com.tutor.platform.service.TutorService;
import com.tutor.platform.vo.TutorRankingVO;
import com.tutor.platform.vo.TutorVO;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 家教信息服务实现
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class TutorServiceImpl implements TutorService {

    private final TutorMapper tutorMapper;
    private final UserMapper userMapper;
    private final SubjectMapper subjectMapper;
    private final EvaluationMapper evaluationMapper;
    private final AppointmentMapper appointmentMapper;
    private final MessageService messageService;
    private final StringRedisTemplate redisTemplate;
    private final ObjectMapper objectMapper;
    private final CacheEvictor cacheEvictor;
    private final com.tutor.platform.common.CreditRules creditRules;

    @Override
    public Long publish(Long userId, TutorEntity tutor) {
        validateTutor(tutor);
        String city = tutor.getCity() != null ? tutor.getCity().trim() : "";
        // 同一老师账号只保留一条家教信息：已存在则更新原记录，不存在才插入
        List<TutorEntity> existing = tutorMapper.selectList(new LambdaQueryWrapper<TutorEntity>()
                .eq(TutorEntity::getUserId, userId).orderByAsc(TutorEntity::getId).last("LIMIT 1"));
        if (!existing.isEmpty()) {
            TutorEntity old = existing.get(0);
            old.setSubjectId(tutor.getSubjectId());
            old.setGrade(tutor.getGrade());
            old.setPrice(tutor.getPrice());
            old.setIntroduce(tutor.getIntroduce());
            old.setCity(city);
            old.setStatus(0); // 重新进入待审核
            tutorMapper.updateById(old);
            cacheEvictor.evictTutorList();
            return old.getId();
        }
        // 白名单构造新实体：忽略请求体中的 userId/status/creditScore/certStatus/violationCount/
// restrictUntil/penalty* 等敏感字段，防止越权写入
        TutorEntity clean = new TutorEntity();
        clean.setUserId(userId);
        clean.setSubjectId(tutor.getSubjectId());
        clean.setGrade(tutor.getGrade());
        clean.setPrice(tutor.getPrice());
        clean.setIntroduce(tutor.getIntroduce());
        clean.setCity(city);
        clean.setRating(new BigDecimal("5.00"));
        clean.setCreditScore(100);
        clean.setViolationCount(0);
        clean.setPenaltyOffline(0);
        clean.setPenaltyLevel(0);
        clean.setCertStatus(0);
        clean.setStatus(0); // 待审核
        clean.setCreateTime(LocalDateTime.now());
        tutorMapper.insert(clean);
        cacheEvictor.evictTutorList();
        return clean.getId();
    }

    @Override
    public void update(Long userId, TutorEntity tutor) {
        TutorEntity old = tutorMapper.selectById(tutor.getId());
        if (old == null || !old.getUserId().equals(userId)) {
            throw new BizException(403, "无权操作该家教信息");
        }
        validateTutor(tutor);
        // 只更新可编辑字段白名单，绝不覆盖信用分/认证/违规处罚/归属等敏感列
        TutorEntity patch = new TutorEntity();
        patch.setId(old.getId());
        patch.setUserId(old.getUserId());
        patch.setSubjectId(tutor.getSubjectId());
        patch.setGrade(tutor.getGrade());
        patch.setPrice(tutor.getPrice());
        patch.setIntroduce(tutor.getIntroduce());
        patch.setCity(tutor.getCity() != null ? tutor.getCity().trim() : old.getCity());
        patch.setStatus(0); // 编辑后重新进入待审核
        tutorMapper.updateById(patch);
        // 资料变更（资费、科目、简介）会影响列表展示与筛选结果
        cacheEvictor.evictTutorList();
    }

    /** 家教信息参数校验：资费、简介、学段 */
    private void validateTutor(TutorEntity tutor) {
        if (tutor.getPrice() == null || tutor.getPrice().compareTo(BigDecimal.ZERO) <= 0) {
            throw new BizException(400, "资费必须大于0");
        }
        if (tutor.getPrice().compareTo(new BigDecimal("9999")) > 0) {
            throw new BizException(400, "资费不能超过9999元/时");
        }
        if (tutor.getSubjectId() == null) {
            throw new BizException(400, "授课科目不能为空");
        }
        if (tutor.getGrade() != null && tutor.getGrade().length() > 50) {
            throw new BizException(400, "辅导学段不能超过50字");
        }
        if (tutor.getIntroduce() != null && tutor.getIntroduce().length() > 2000) {
            throw new BizException(400, "个人简介不能超过2000字");
        }
        if (tutor.getCity() != null && tutor.getCity().trim().length() > 50) {
            throw new BizException(400, "所在城市不能超过50字");
        }
    }

    @Override
    public List<String> citySuggestions(String keyword) {
        String kw = keyword == null ? "" : keyword.trim();
        if (kw.length() > 50) kw = kw.substring(0, 50);
        List<String> cities = tutorMapper.selectCitySuggestions(kw);
        return cities == null ? Collections.emptyList() : cities;
    }

    /**
     * 老师列表分页查询（仅已上架的老师）
     * 
     * 性能优化：加Redis缓存，缓存Key为 tutor:list:{page}:{size}:{subjectId}:{priceMin}:{priceMax}:{keyword}，过期时间3分钟
     * 理由：学生每次打开首页都会调用此接口，涉及多次数据库查询，加缓存可大幅减少数据库压力
     * 
     * @param page 页码
     * @param size 每页数量
     * @param subjectId 科目ID（可选）
     * @param priceMin 最低价格（可选）
     * @param priceMax 最高价格（可选）
     * @param keyword 关键词（可选）
     * @return 分页结果
     */
    @Override
    public IPage<TutorVO> pageList(long page, long size, Long subjectId,
                                   BigDecimal priceMin, BigDecimal priceMax, String keyword, String city) {
        // 缓存 Key 必须包含 city：否则按城市筛选会命中"全部城市"的缓存结果导致数据串库
        String cityKey = city == null ? "" : city.trim();
        String cacheKey = String.format("tutor:list:%d:%d:%s:%s:%s:%s:%s",
            page, size, subjectId, priceMin, priceMax, keyword, cityKey);

        // 先查缓存：把分页结果转成纯数据对象再序列化，避免直接缓存 IPage 实现类
        try {
            String cached = redisTemplate.opsForValue().get(cacheKey);
            if (cached != null && !cached.isEmpty()) {
                CachedTutorPage hit = objectMapper.readValue(cached, CachedTutorPage.class);
                Page<TutorVO> p = new Page<>(hit.getPage(), hit.getSize(), hit.getTotal());
                p.setRecords(hit.getRecords());
                return p;
            }
        } catch (Exception e) {
            log.debug("家教列表缓存读取失败，降级查库: {}", e.getMessage());
        }

        // 缓存未命中，查数据库
        LambdaQueryWrapper<TutorEntity> qw = new LambdaQueryWrapper<>();
        qw.eq(TutorEntity::getStatus, 1) // 仅已上架
           .eq(subjectId != null, TutorEntity::getSubjectId, subjectId)
           .ge(priceMin != null, TutorEntity::getPrice, priceMin)
           .le(priceMax != null, TutorEntity::getPrice, priceMax)
           .like(StringUtils.hasText(cityKey), TutorEntity::getCity, cityKey);
        if (StringUtils.hasText(keyword)) {
            String kw = keyword.trim();
            List<Long> matchedUserIds = userMapper.selectList(new LambdaQueryWrapper<UserEntity>()
                    .like(UserEntity::getRealName, kw).or().like(UserEntity::getUsername, kw))
                    .stream().map(UserEntity::getId).filter(Objects::nonNull).collect(Collectors.toList());
            List<Long> matchedSubjectIds = subjectMapper.selectList(new LambdaQueryWrapper<SubjectEntity>()
                    .like(SubjectEntity::getName, kw))
                    .stream().map(SubjectEntity::getId).filter(Objects::nonNull).collect(Collectors.toList());
            qw.and(w -> {
                w.like(TutorEntity::getIntroduce, kw).or().like(TutorEntity::getCity, kw);
                if (!matchedUserIds.isEmpty()) {
                    w.or().in(TutorEntity::getUserId, matchedUserIds);
                }
                if (!matchedSubjectIds.isEmpty()) {
                    w.or().in(TutorEntity::getSubjectId, matchedSubjectIds);
                }
            });
        }
        qw.orderByDesc(TutorEntity::getRating).orderByAsc(TutorEntity::getId);

        IPage<TutorEntity> p = tutorMapper.selectPage(
                new Page<>(PageParam.normalizePage(page), PageParam.normalizeSize(size)), qw);
        List<TutorEntity> records = p.getRecords();
        Map<Long, Long> evalCount = countByTutorIds(records, evaluationMapper::countGroupByTutorIds);
        Map<Long, Long> finishedCount = countByTutorIds(records, appointmentMapper::countFinishedGroupByTutorIds);
        Map<Long, UserEntity> userMap = loadUserMap(records);
        Map<Long, SubjectEntity> subjectMap = loadSubjectMap(records);
        IPage<TutorVO> result = p.convert(t -> toVO(t, evalCount, finishedCount, userMap, subjectMap));
        // 写入缓存，过期时间3分钟；写失败不影响返回结果
        try {
            CachedTutorPage payload = new CachedTutorPage();
            payload.setPage(result.getCurrent());
            payload.setSize(result.getSize());
            payload.setTotal(result.getTotal());
            payload.setRecords(result.getRecords());
            redisTemplate.opsForValue().set(cacheKey,
                    objectMapper.writeValueAsString(payload), CacheEvictor.jitter(180), TimeUnit.SECONDS);
        } catch (Exception e) {
            log.debug("家教列表缓存写入失败，已忽略: {}", e.getMessage());
        }
        return result;
    }

    /** 家教列表缓存载体：只保留分页元数据与记录，规避 IPage 实现类无法序列化的问题 */
    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class CachedTutorPage {
        private long page;
        private long size;
        private long total;
        private List<TutorVO> records;
    }

    @Override
    public TutorVO detail(Long id) {
        TutorEntity t = tutorMapper.selectById(id);
        if (t == null || t.getStatus() == null || t.getStatus() != 1) {
            throw new BizException("家教信息不存在或未上架");
        }
        List<TutorEntity> one = List.of(t);
        Map<Long, Long> evalCount = countMap(evaluationMapper.countGroupByTutorIds(List.of(t.getUserId())), one);
        Map<Long, Long> finishedCount = countMap(appointmentMapper.countFinishedGroupByTutorIds(List.of(t.getUserId())), one);
        return toVO(t, evalCount, finishedCount, loadUserMap(one), loadSubjectMap(one));
    }

    @Override
    public TutorVO mine(Long userId) {
        LambdaQueryWrapper<TutorEntity> qw = new LambdaQueryWrapper<>();
        qw.eq(TutorEntity::getUserId, userId)
          .orderByDesc(TutorEntity::getId)
          .last("LIMIT 1");
        TutorEntity t = tutorMapper.selectOne(qw);
        if (t == null) {
            return null;
        }
        List<TutorEntity> one = List.of(t);
        Map<Long, Long> evalCount = countMap(evaluationMapper.countGroupByTutorIds(List.of(t.getUserId())), one);
        Map<Long, Long> finishedCount = countMap(appointmentMapper.countFinishedGroupByTutorIds(List.of(t.getUserId())), one);
        TutorVO vo = toVO(t, evalCount, finishedCount, loadUserMap(one), loadSubjectMap(one));
        vo.setOngoingCount(appointmentMapper.countOngoingByTutor(t.getUserId()));
        return vo;
    }

    @Override
    public List<TutorVO> listByIds(List<Long> ids) {
        if (ids == null || ids.isEmpty()) {
            return Collections.emptyList();
        }
        List<TutorEntity> list = tutorMapper.selectBatchIds(ids);
        Map<Long, Long> evalCount = countByTutorIds(list, evaluationMapper::countGroupByTutorIds);
        Map<Long, Long> finishedCount = countByTutorIds(list, appointmentMapper::countFinishedGroupByTutorIds);
        Map<Long, UserEntity> userMap = loadUserMap(list);
        Map<Long, SubjectEntity> subjectMap = loadSubjectMap(list);
        return list.stream().map(t -> toVO(t, evalCount, finishedCount, userMap, subjectMap)).collect(Collectors.toList());
    }

    @Override
    public void audit(Long id, boolean pass, String reason) {
        TutorEntity t = tutorMapper.selectById(id);
        if (t == null) {
            throw new BizException("家教信息不存在");
        }
        if (t.getStatus() != 0) {
            throw new BizException("仅待审核状态可审核");
        }
        t.setStatus(pass ? 1 : 3);
        tutorMapper.updateById(t);
        // 审核结果直接决定是否出现在列表（仅已上架可查），必须立即失效
        cacheEvictor.evictTutorList();
        // 审核驳回时站内消息通知老师（系统消息，fromId=0）；理由限长，避免超出 message.content 列宽
        if (!pass) {
            String brief = StringUtils.hasText(reason) ? reason.trim() : null;
            if (brief != null && brief.length() > 200) {
                brief = brief.substring(0, 200);
            }
            messageService.send(0L, t.getUserId(), 3,
                    "您的家教信息审核未通过" + (brief != null ? "，原因：" + brief : "，请修改后重新提交"));
        }
    }

    @Override
    public void offline(Long userId, Long tutorId) {
        TutorEntity t = requireOwnedTutor(userId, tutorId);
        if (t.getStatus() == null || t.getStatus() != 1) {
            throw new BizException(400, "当前状态不可下架");
        }
        long ongoing = appointmentMapper.countOngoingByTutor(t.getUserId());
        // 允许下架：若还有进行中订单，前端负责二次确认提示；下架不影响已预约订单完成
        if (ongoing > 0) {
            log.info("[家教下架] 老师 userId={} 下架 tutorId={}，仍有 {} 个进行中订单（保留继续履约）",
                    userId, tutorId, ongoing);
        }
        t.setStatus(2);
        tutorMapper.updateById(t);
        cacheEvictor.evictTutorList();
    }

    @Override
    public void online(Long userId, Long tutorId) {
        TutorEntity t = requireOwnedTutor(userId, tutorId);
        Integer status = t.getStatus();
        if (status != null && status == 2) {
            t.setStatus(1);
            tutorMapper.updateById(t);
            cacheEvictor.evictTutorList();
            return;
        }
        if (status != null && status == 0) {
            throw new BizException(400, "资料已变更，请等待管理员重新审核");
        }
        throw new BizException(400, "当前状态不可上架");
    }

    /** 下架/上架共用的归属校验：不存在也按无权处理，避免泄露他人记录状态 */
    private TutorEntity requireOwnedTutor(Long userId, Long tutorId) {
        TutorEntity t = tutorMapper.selectById(tutorId);
        if (t == null || !t.getUserId().equals(userId)) {
            throw new BizException(403, "无权操作该家教信息");
        }
        return t;
    }

    @Override
    public List<TutorVO> recommend(Long subjectId, BigDecimal priceMax, int limit) {
        int lim = normalizeRecommendLimit(limit);
        LambdaQueryWrapper<TutorEntity> qw = new LambdaQueryWrapper<>();
        qw.eq(TutorEntity::getStatus, 1)
           .eq(subjectId != null, TutorEntity::getSubjectId, subjectId)
           .le(priceMax != null, TutorEntity::getPrice, priceMax)
           .orderByDesc(TutorEntity::getRating)
           .last("LIMIT " + lim);
        List<TutorEntity> list = tutorMapper.selectList(qw);
        Map<Long, Long> evalCount = countByTutorIds(list, evaluationMapper::countGroupByTutorIds);
        Map<Long, Long> finishedCount = countByTutorIds(list, appointmentMapper::countFinishedGroupByTutorIds);
        Map<Long, UserEntity> userMap = loadUserMap(list);
        Map<Long, SubjectEntity> subjectMap = loadSubjectMap(list);
        return list.stream().map(t -> toVO(t, evalCount, finishedCount, userMap, subjectMap)).collect(Collectors.toList());
    }

    /**
     * 推荐排序显式化：认证状态/评分/完课/信用 四维加权打分后排序（权重见 app.recommend.*）。
     * 以前是"按 rating 倒序"的黑盒，答辩时被问"凭什么推荐他"说不清；现在每条都带分数与理由。
     */
    @Override
    public List<TutorVO> recommendRanked(Long subjectId, int limit) {
        int lim = normalizeRecommendLimit(limit);
        LambdaQueryWrapper<TutorEntity> qw = new LambdaQueryWrapper<>();
        qw.eq(TutorEntity::getStatus, 1)
           .eq(subjectId != null, TutorEntity::getSubjectId, subjectId);
        List<TutorEntity> list = tutorMapper.selectList(qw);
        Map<Long, Long> evalCount = countByTutorIds(list, evaluationMapper::countGroupByTutorIds);
        Map<Long, Long> finishedCount = countByTutorIds(list, appointmentMapper::countFinishedGroupByTutorIds);
        Map<Long, UserEntity> userMap = loadUserMap(list);
        Map<Long, SubjectEntity> subjectMap = loadSubjectMap(list);
        List<TutorVO> vos = list.stream().map(t -> toVO(t, evalCount, finishedCount, userMap, subjectMap)).collect(Collectors.toList());
        for (TutorVO v : vos) {
            v.setRecommendScore(creditRules.recommendScore(
                    v.getCertStatus(), v.getRating() == null ? null : v.getRating().doubleValue(),
                    v.getFinishedOrderCount(), v.getCreditScore()));
            v.setRecommendReason(creditRules.reasonLabel(
                    v.getCertStatus(), v.getRating() == null ? null : v.getRating().doubleValue(),
                    v.getFinishedOrderCount(), v.getCreditScore()));
        }
        return vos.stream()
                .sorted((a, b) -> Double.compare(
                        b.getRecommendScore() == null ? 0 : b.getRecommendScore(),
                        a.getRecommendScore() == null ? 0 : a.getRecommendScore()))
                .limit(lim)
                .collect(Collectors.toList());
    }

    /** 推荐接口 limit 统一校验：小于 1 返回 400，超过 50 钳到 50；默认值 3 由 Controller 提供 */
    private int normalizeRecommendLimit(int limit) {
        if (limit < 1) {
            throw new BizException(400, "limit 必须大于等于 1");
        }
        return Math.min(limit, 50);
    }

    /** 推荐权重（供管理端展示与论文写作） */
    @Override
    public Map<String, Object> recommendWeights() {
        Map<String, Object> m = new java.util.LinkedHashMap<>();
        m.put("cert", creditRules.weightCert());
        m.put("rating", creditRules.weightRating());
        m.put("finish", creditRules.weightFinish());
        m.put("credit", creditRules.weightCredit());
        return m;
    }

    @Override
    public List<TutorRankingVO> ranking(Integer limit, String sort) {
        String s = sort == null || sort.isBlank() ? "score" : sort.trim().toLowerCase();
        if (!"score".equals(s) && !"orders".equals(s) && !"favorites".equals(s)) {
            throw new BizException(400, "排序方式仅支持 score、orders、favorites");
        }
        int lim = limit == null || limit <= 0 ? 10 : Math.min(limit, 50);
        List<TutorRankingVO> list = tutorMapper.selectRanking(lim, s);
        return list == null ? Collections.emptyList() : list;
    }

    /** 提取家教记录中的老师 user.id 列表（去重） */
    private List<Long> userIds(List<TutorEntity> records) {
        return records.stream()
                .map(TutorEntity::getUserId)
                .filter(Objects::nonNull)
                .distinct()
                .collect(Collectors.toList());
    }

    /** 一次批量查回老师用户，避免 toVO 里逐条 selectById */
    private Map<Long, UserEntity> loadUserMap(List<TutorEntity> records) {
        return BatchLoader.load(userIds(records), userMapper::selectBatchIds, UserEntity::getId);
    }

    /** 一次批量查回科目，避免 toVO 里逐条 selectById */
    private Map<Long, SubjectEntity> loadSubjectMap(List<TutorEntity> records) {
        List<Long> ids = records.stream()
                .map(TutorEntity::getSubjectId)
                .filter(Objects::nonNull)
                .distinct()
                .collect(Collectors.toList());
        return BatchLoader.load(ids, subjectMapper::selectBatchIds, SubjectEntity::getId);
    }

    /** 先判空再查聚合：老师列表筛不到结果时，不能拼出 IN () 这样的非法 SQL */
    private Map<Long, Long> countByTutorIds(List<TutorEntity> records,
                                             Function<List<Long>, List<Map<String, Object>>> query) {
        List<Long> ids = userIds(records);
        if (ids.isEmpty()) {
            return Collections.emptyMap();
        }
        return countMap(query.apply(ids), records);
    }

    /** 把 mapper 返回的聚合行转为 userId -> count，空查询返回空 Map */
    private Map<Long, Long> countMap(List<Map<String, Object>> rows, List<TutorEntity> records) {
        if (rows == null || rows.isEmpty()) {
            return Collections.emptyMap();
        }
        return rows.stream().collect(Collectors.toMap(
                r -> ((Number) r.get("tutorId")).longValue(),
                r -> ((Number) r.get("cnt")).longValue()));
    }

    private TutorVO toVO(TutorEntity t, Map<Long, Long> evalCount, Map<Long, Long> finishedCount,
                         Map<Long, UserEntity> userMap, Map<Long, SubjectEntity> subjectMap) {
        UserEntity u = userMap.get(t.getUserId());
        SubjectEntity s = subjectMap.get(t.getSubjectId());
        Long evalCnt = evalCount == null ? null : evalCount.get(t.getUserId());
        Long finCnt = finishedCount == null ? null : finishedCount.get(t.getUserId());
        int credit = t.getCreditScore() == null ? CreditRules.MAX_SCORE : t.getCreditScore();
        return TutorVO.builder()
                .id(t.getId())
                .userId(t.getUserId())
                .tutorName(u == null ? null : u.getRealName())
                .avatar(u == null ? null : u.getAvatar())
                .subjectId(t.getSubjectId())
                .subjectName(s == null ? null : s.getName())
                .grade(t.getGrade())
                .price(t.getPrice())
                .rating(t.getRating())
                .evaluateCount(evalCnt == null ? 0L : evalCnt)
                .finishedOrderCount(finCnt == null ? 0L : finCnt)
                .introduce(t.getIntroduce())
                .status(t.getStatus())
                .school(t.getSchool())
                .major(t.getMajor())
                .gradeLevel(t.getGradeLevel())
                .certStatus(t.getCertStatus() == null ? 0 : t.getCertStatus())
                .certTime(t.getCertTime())
                .creditScore(credit)
                .creditLevel(CreditRules.levelName(credit))
                .creditLevelLabel(CreditRules.levelLabel(credit))
                .violationCount(t.getViolationCount() == null ? 0 : t.getViolationCount())
                .city(t.getCity() == null ? "" : t.getCity())
                .restricted(t.getRestrictUntil() != null && t.getRestrictUntil().isAfter(LocalDateTime.now()))
                .createTime(t.getCreateTime())
                .build();
    }
}
