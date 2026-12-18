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
    @Update("UPDATE tutor SET rating = " +
            "COALESCE((SELECT ROUND(AVG(e.score), 2) FROM evaluation e WHERE e.tutor_id = #{userId}), 5.00) " +
            "WHERE user_id = #{userId}")
    int updateRatingByUserId(@Param("userId") Long userId);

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