package com.tutor.platform.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.tutor.platform.entity.TutorEntity;
import com.tutor.platform.vo.TutorRankingVO;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.util.List;

@Mapper
public interface TutorMapper extends BaseMapper<TutorEntity> {

    /**
     * 按老师 user.id 实时重算综合评分（取该老师全部评价的平均分）
     */
    /** 行锁：锁定老师家教记录以串行化并发下单冲突校验 */
    @Select("SELECT id FROM tutor WHERE id = #{id} FOR UPDATE")
    Long lockById(@Param("id") Long id);

    /** 按老师 user.id 行锁：调课同意时串行化同一老师不同学生同时改到同一时段的并发校验 */
    @Select("SELECT id FROM tutor WHERE user_id = #{userId} FOR UPDATE")
    Long lockByUserId(@Param("userId") Long userId);

    @Update("UPDATE tutor SET rating = " +
            "COALESCE((SELECT ROUND(AVG(e.score), 2) FROM evaluation e WHERE e.tutor_id = #{userId}), 5.00) " +
            "WHERE user_id = #{userId}")
    int updateRatingByUserId(@Param("userId") Long userId);

    /**
     * 处罚强制下架：只把「已上架」的家教信息改为已下架，并打上处罚下架标记。
     * 老师本来就主动下架（status=2，标记为 0）的不会被误标，解冻时也不会被误恢复上架。
     *
     * @return 受影响行数（0 表示当前没有上架中的信息）
     */
    @Update("UPDATE tutor SET status = 2, penalty_offline = 1 " +
            "WHERE user_id = #{userId} AND status = 1")
    int offlineForPenalty(@Param("userId") Long userId);

    /**
     * 解冻 / 解封 / 管理员启用后恢复上架：
     * 只恢复「因处罚被强制下架」的信息（penalty_offline=1），老师主动下架的保持下架。
     *
     * @return 恢复行数
     */
    @Update("UPDATE tutor SET status = 1, penalty_offline = 0 " +
            "WHERE user_id = #{userId} AND status = 2 AND penalty_offline = 1")
    int restoreAfterPenalty(@Param("userId") Long userId);

    /** 管理员解除老师接单限制（清空限制截止时间、当月处罚档位记忆与处罚下架标记） */
    @Update("UPDATE tutor SET restrict_until = NULL, penalty_period = NULL, penalty_level = 0, " +
            "penalty_offline = 0 WHERE user_id = #{userId}")
    int clearRestriction(@Param("userId") Long userId);

    /**
     * 仅清限制字段、保留处罚下架标记：账号仍被禁用/冻结时调用。
     * 保留 penalty_offline=1，待管理员解冻/解封时 restoreAfterPenalty 才能把处罚下架的恢复上架。
     */
    @Update("UPDATE tutor SET restrict_until = NULL, penalty_period = NULL, penalty_level = 0 " +
            "WHERE user_id = #{userId}")
    int clearRestrictionKeepOffline(@Param("userId") Long userId);

    /**
     * 处罚等级 CAS 持久化：仅当「换月」或「当前等级低于目标等级」时才更新。
     * 并发/重复调用 evaluate 时只有一次能更新成功，保证同一等级每月只处罚一次。
     *
     * @return 1=本次抢到执行权；0=已被其它线程执行过或等级不需要升级
     */
    @Update("UPDATE tutor SET penalty_period = #{period}, penalty_level = #{level} " +
            "WHERE id = #{id} AND (penalty_period IS NULL OR penalty_period <> #{period} " +
            "OR penalty_level IS NULL OR penalty_level < #{level})")
    int casPenaltyLevel(@Param("id") Long id,
                        @Param("period") String period,
                        @Param("level") int level);

    /** 已上架家教的去重城市联想列表（用于找家教城市输入自动补全） */
    @Select("SELECT DISTINCT city FROM tutor WHERE status = 1 AND city IS NOT NULL AND TRIM(city) <> '' " +
            "AND city LIKE CONCAT('%', #{kw}, '%') ORDER BY city LIMIT 10")
    List<String> selectCitySuggestions(@Param("kw") String kw);

    /**
     * 热门家教榜：只统计已上架老师（tutor.status=1），一次聚合查询完成，避免 N+1。
     *
     * <p>口径：appointment.tutor_id 存老师 user.id；favorite.tutor_id 存家教信息 tutor.id；
     * 完成订单数按 appointment.status=3 统计，收藏数按 favorite 全表统计。
     * sort 只允许 score / orders / favorites（由 Service 层白名单校验后传入）。
     */
    @Select("<script>" +
            "SELECT t.id AS tutor_id, u.real_name AS name, s.name AS subject_name, " +
            "t.price AS price, t.rating AS rating, t.credit_score AS credit_score, " +
            "t.school AS school, t.cert_status AS cert_status, t.grade_level AS grade_level, " +
            "COALESCE(o.completed_orders, 0) AS completed_orders, " +
            "COALESCE(f.favorite_count, 0) AS favorite_count " +
            "FROM tutor t " +
            "JOIN `user` u ON u.id = t.user_id " +
            "LEFT JOIN subject s ON s.id = t.subject_id " +
            "LEFT JOIN (SELECT tutor_id, COUNT(*) AS completed_orders FROM appointment " +
            "  WHERE status = 3 GROUP BY tutor_id) o ON o.tutor_id = t.user_id " +
            "LEFT JOIN (SELECT tutor_id, COUNT(*) AS favorite_count FROM favorite " +
            "  GROUP BY tutor_id) f ON f.tutor_id = t.id " +
            "WHERE t.status = 1 " +
            "<choose>" +
            "  <when test=\"sort == 'orders'\">" +
            "    ORDER BY completed_orders DESC, t.rating DESC, t.id ASC" +
            "  </when>" +
            "  <when test=\"sort == 'favorites'\">" +
            "    ORDER BY favorite_count DESC, t.rating DESC, t.id ASC" +
            "  </when>" +
            "  <otherwise>" +
            "    ORDER BY t.rating DESC, completed_orders DESC, t.credit_score DESC, t.id ASC" +
            "  </otherwise>" +
            "</choose>" +
            " LIMIT #{limit}" +
            "</script>")
    List<TutorRankingVO> selectRanking(@Param("limit") int limit, @Param("sort") String sort);
}