package com.tutor.platform.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.tutor.platform.entity.TutorScheduleExceptionEntity;
import com.tutor.platform.vo.TutorUpcomingActiveOrderVO;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.time.LocalDate;
import java.util.List;

@Mapper
public interface TutorScheduleExceptionMapper extends BaseMapper<TutorScheduleExceptionEntity> {

    /**
     * 统计老师今天起 30 天内未完成有效订单（status IN (0,1,2)）按日期+时段的笔数
     * 仅用于老师端保存排班前提示，不返回任何学生/订单明细
     */
    @Select("SELECT appoint_date AS `date`, time_slot AS timeSlot, COUNT(*) AS `count` " +
            "FROM appointment " +
            "WHERE tutor_id = #{tutorId} AND status IN (0, 1, 2) " +
            "AND appoint_date BETWEEN #{startDate} AND #{endDate} " +
            "GROUP BY appoint_date, time_slot")
    List<TutorUpcomingActiveOrderVO> countUpcomingActiveOrders(@Param("tutorId") Long tutorId,
                                                               @Param("startDate") LocalDate startDate,
                                                               @Param("endDate") LocalDate endDate);
}
