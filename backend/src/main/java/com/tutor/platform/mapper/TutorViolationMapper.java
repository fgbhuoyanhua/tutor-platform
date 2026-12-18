package com.tutor.platform.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.tutor.platform.entity.TutorViolationEntity;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

@Mapper
public interface TutorViolationMapper extends BaseMapper<TutorViolationEntity> {

    /** 自然月内有效违规次数（status=1） */
    @Select("SELECT COUNT(*) FROM tutor_violation WHERE tutor_id = #{tutorId} AND status = 1 " +
            "AND create_time >= #{start} AND create_time < #{end}")
    long countMonthly(@Param("tutorId") Long tutorId,
                      @Param("start") LocalDateTime start,
                      @Param("end") LocalDateTime end);

    /** 批量统计多名老师本自然月有效违规次数（管理员用户列表用，避免 N+1） */
    @Select("<script>" +
            "SELECT tutor_id AS tutorId, COUNT(*) AS cnt FROM tutor_violation " +
            "WHERE status = 1 AND create_time &gt;= #{start} AND create_time &lt; #{end} " +
            "AND tutor_id IN " +
            "<foreach collection='ids' item='id' open='(' separator=',' close=')'>#{id}</foreach> " +
            "GROUP BY tutor_id" +
            "</script>")
    List<Map<String, Object>> countMonthlyGroupByTutorIds(@Param("ids") List<Long> ids,
                                                          @Param("start") LocalDateTime start,
                                                          @Param("end") LocalDateTime end);
}