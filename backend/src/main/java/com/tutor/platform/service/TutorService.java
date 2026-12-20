package com.tutor.platform.service;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.tutor.platform.entity.TutorEntity;
import com.tutor.platform.vo.TutorVO;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

/**
 * 家教信息服务：发布、编辑、分页查询、审核、推荐排序
 */
public interface TutorService {

    /** 老师发布家教信息（初始为待审核） */
    Long publish(Long userId, TutorEntity tutor);

    void update(Long userId, TutorEntity tutor);

    /** 前台分页查询已上架信息（多条件筛选，city 为模糊匹配，空则不过滤） */
    IPage<TutorVO> pageList(long page, long size, Long subjectId,
                            BigDecimal priceMin, BigDecimal priceMax, String keyword, String city);

    /** 已上架家教的去重城市列表（按关键词模糊匹配，最多 10 个），用于城市输入联想 */
    List<String> citySuggestions(String keyword);

    /** 热门家教榜：sort 仅支持 score / orders / favorites；只统计已上架老师，limit 默认 10 上限 50 */
    List<com.tutor.platform.vo.TutorRankingVO> ranking(Integer limit, String sort);

    TutorVO detail(Long id);

    /** 当前登录老师自己的家教信息：不筛状态（待审核/驳回也要能编辑），没有则返回 null */
    TutorVO mine(Long userId);

    /** 按 tutor.id 列表批量组装 VO（收藏等场景用） */
    List<TutorVO> listByIds(List<Long> ids);

    /** 管理员审核：0待审核 → 1通过 / 3驳回 */
    void audit(Long id, boolean pass, String reason);

    /** 老师主动下架：仅已上架可下架，有进行中订单时拒绝 */
    void offline(Long userId, Long tutorId);

    /** 老师重新上架：仅已下架可上架；下架后改过资料(status=0)需重新审核 */
    void online(Long userId, Long tutorId);

    /** 智能推荐（旧口径）：按科目+价格+评分推荐老师 */
    List<TutorVO> recommend(Long subjectId, BigDecimal priceMax, int limit);

    /** 推荐排序显式化：认证/评分/完课/信用 四维加权打分后排序，返回带 recommendScore 与推荐理由的列表 */
    List<TutorVO> recommendRanked(Long subjectId, int limit);

    /** 当前生效的推荐权重（供管理端展示与论文写作） */
    Map<String, Object> recommendWeights();
}
