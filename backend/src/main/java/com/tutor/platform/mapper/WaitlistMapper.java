package com.tutor.platform.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.tutor.platform.entity.WaitlistEntity;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

@Mapper
public interface WaitlistMapper extends BaseMapper<WaitlistEntity> {

    /** 同一学生同一时段是否已有活动候补（status 0/1） */
    @Select("SELECT COUNT(*) FROM slot_waitlist WHERE student_id = #{studentId} AND tutor_id = #{tutorId} " +
            "AND appoint_date = #{date} AND time_slot = #{timeSlot} AND status IN (0, 1)")
    long countActive(@Param("studentId") Long studentId,
                     @Param("tutorId") Long tutorId,
                     @Param("date") LocalDate date,
                     @Param("timeSlot") String timeSlot);

    /** 等待中的候补（按先来后到） */
    @Select("SELECT * FROM slot_waitlist WHERE tutor_id = #{tutorId} AND appoint_date = #{date} " +
            "AND time_slot = #{timeSlot} AND status = 0 ORDER BY create_time ASC, id ASC")
    List<WaitlistEntity> selectWaiting(@Param("tutorId") Long tutorId,
                                       @Param("date") LocalDate date,
                                       @Param("timeSlot") String timeSlot);

    /** 某老师某时段仍活动的候补（等待中 0 / 已通知 1），用于老师停课后的候补清理 */
    @Select("SELECT * FROM slot_waitlist WHERE tutor_id = #{tutorId} AND appoint_date = #{date} " +
            "AND time_slot = #{timeSlot} AND status IN (0, 1) ORDER BY create_time ASC, id ASC")
    List<WaitlistEntity> selectActiveBySlot(@Param("tutorId") Long tutorId,
                                            @Param("date") LocalDate date,
                                            @Param("timeSlot") String timeSlot);

    /** 条件更新：仅当仍为活动候补(0/1)才标记为已取消(3)，并发/重复处理只成功一次 */
    @Update("UPDATE slot_waitlist SET status = 3 WHERE id = #{id} AND status IN (0, 1)")
    int cancelIfActive(@Param("id") Long id);

    /** 我的候补列表（全部状态，新加入在前） */
    @Select("SELECT * FROM slot_waitlist WHERE student_id = #{studentId} " +
            "ORDER BY create_time DESC, id DESC")
    List<WaitlistEntity> selectByStudent(@Param("studentId") Long studentId);

    /**
     * 条件更新：仅当仍为等待中(0)才标记为已通知(1)。
     * 并发下只有一个线程/实例返回 1，只有它发通知，保证不重复通知。
     */
    @Update("UPDATE slot_waitlist SET status = 1, notified_at = #{now}, expire_time = #{expireTime} " +
            "WHERE id = #{id} AND status = 0")
    int markNotifiedIfWaiting(@Param("id") Long id,
                              @Param("now") LocalDateTime now,
                              @Param("expireTime") LocalDateTime expireTime);

    /** 过期候选：已通知且已过有效期 */
    @Select("SELECT * FROM slot_waitlist WHERE status = 1 AND expire_time IS NOT NULL " +
            "AND expire_time <= #{now} ORDER BY id ASC LIMIT 200")
    List<WaitlistEntity> selectExpired(@Param("now") LocalDateTime now);

    /** 条件更新：仅当仍为已通知(1)才置为已过期(4) */
    @Update("UPDATE slot_waitlist SET status = 4 WHERE id = #{id} AND status = 1")
    int markExpiredIfNotified(@Param("id") Long id);

    /** 学生取消自己的活动候补（等待中/已通知） */
    @Update("UPDATE slot_waitlist SET status = 3 WHERE id = #{id} AND student_id = #{studentId} " +
            "AND status IN (0, 1)")
    int cancelOwn(@Param("id") Long id, @Param("studentId") Long studentId);

    /** 学生下单后：同老师同时段其他已被通知的候补失效(4)，避免“去下单”必然失败 */
    @Update("UPDATE slot_waitlist SET status = 4 WHERE tutor_id = #{tutorId} " +
            "AND appoint_date = #{date} AND time_slot = #{timeSlot} AND status = 1 " +
            "AND student_id <> #{studentId}")
    int supersedeOtherNotified(@Param("studentId") Long studentId,
                               @Param("tutorId") Long tutorId,
                               @Param("date") LocalDate date,
                               @Param("timeSlot") String timeSlot);

    /** 学生成功下单后，把该学生该时段的等待/已通知候补标记为已转化(2) */
    @Update("UPDATE slot_waitlist SET status = 2 WHERE student_id = #{studentId} AND tutor_id = #{tutorId} " +
            "AND appoint_date = #{date} AND time_slot = #{timeSlot} AND status IN (0, 1)")
    int markConverted(@Param("studentId") Long studentId,
                      @Param("tutorId") Long tutorId,
                      @Param("date") LocalDate date,
                      @Param("timeSlot") String timeSlot);

    /** 某老师某时段当前活动候补人数（status 0/1） */
    @Select("SELECT COUNT(*) FROM slot_waitlist WHERE tutor_id = #{tutorId} AND appoint_date = #{date} " +
            "AND time_slot = #{timeSlot} AND status IN (0, 1)")
    long countActiveBySlot(@Param("tutorId") Long tutorId,
                           @Param("date") LocalDate date,
                           @Param("timeSlot") String timeSlot);

    /** 当前候补在队列中的序号（含自己，按 create_time, id 升序） */
    @Select("SELECT COUNT(*) FROM slot_waitlist WHERE tutor_id = #{tutorId} AND appoint_date = #{date} " +
            "AND time_slot = #{timeSlot} AND status IN (0, 1) AND " +
            "(create_time < #{createTime} OR (create_time = #{createTime} AND id <= #{id}))")
    long countAhead(@Param("tutorId") Long tutorId,
                    @Param("date") LocalDate date,
                    @Param("timeSlot") String timeSlot,
                    @Param("createTime") LocalDateTime createTime,
                    @Param("id") Long id);

    /** 老师端/管理员候补队列：tutorId 为空查全部，按日期时段与排队先后排序 */
    @Select("<script>" +
            "SELECT * FROM slot_waitlist " +
            "<where><if test='tutorId != null'>tutor_id = #{tutorId}</if></where>" +
            " ORDER BY appoint_date ASC, time_slot ASC, create_time ASC, id ASC" +
            "</script>")
    List<WaitlistEntity> selectQueue(@Param("tutorId") Long tutorId);
}