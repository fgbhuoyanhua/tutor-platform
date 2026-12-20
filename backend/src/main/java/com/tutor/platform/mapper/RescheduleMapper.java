package com.tutor.platform.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.tutor.platform.entity.RescheduleEntity;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.time.LocalDateTime;
import java.util.List;

@Mapper
public interface RescheduleMapper extends BaseMapper<RescheduleEntity> {

    /** 条件更新：仅待处理(0)可变为已同意/已拒绝，并发下只成功一次 */
    @Update("UPDATE reschedule SET status = #{status}, handle_time = #{handleTime}, " +
            "reject_reason = #{rejectReason} WHERE id = #{id} AND status = 0")
    int handleIfPending(@Param("id") Long id,
                        @Param("status") int status,
                        @Param("handleTime") LocalDateTime handleTime,
                        @Param("rejectReason") String rejectReason);

    /** 批量查询订单的调课记录（新到旧），Service 对每个订单取第一条 */
    @Select("<script>" +
            "SELECT * FROM reschedule WHERE order_id IN " +
            "<foreach collection='orderIds' item='id' open='(' separator=',' close=')'>#{id}</foreach>" +
            " ORDER BY create_time DESC, id DESC" +
            "</script>")
    List<RescheduleEntity> selectByOrderIds(@Param("orderIds") List<Long> orderIds);
}
