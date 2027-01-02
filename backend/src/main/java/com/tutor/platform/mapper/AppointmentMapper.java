package com.tutor.platform.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.tutor.platform.entity.AppointmentEntity;
import com.tutor.platform.vo.StudentArchiveVO;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

@Mapper
public interface AppointmentMapper extends BaseMapper<AppointmentEntity> {

    /**
     * 状态条件更新：仅当订单处于 fromStatus 时才更新为 toStatus，防止并发重复接单。
     * <p>在<strong>同一条 SQL 内原子写入</strong>开始/完成时间，不会出现 status 已变但时间缺失：
     * 1→2 首次写入 start_time；2→3（学生确认完成）写入 finish_time 与 finish_source='student'，
     * 不动 finish_remind_count。
     * @return 影响行数，0 表示状态已变化或无权操作
     */
    @Update("UPDATE appointment SET status = #{toStatus}, " +
            "start_time = CASE WHEN #{toStatus} = 2 AND start_time IS NULL THEN NOW() ELSE start_time END, " +
            "finish_time = CASE WHEN #{toStatus} = 3 AND finish_time IS NULL THEN NOW() ELSE finish_time END, " +
            "finish_source = CASE WHEN #{toStatus} = 3 THEN 'student' ELSE finish_source END " +
            "WHERE id = #{id} AND status = #{fromStatus} " +
            "AND (tutor_id = #{operatorId} OR student_id = #{operatorId})")
    int updateStatusIf(@Param("id") Long id,
                       @Param("fromStatus") Integer fromStatus,
                       @Param("toStatus") Integer toStatus,
                       @Param("operatorId") Long operatorId);

    // ==================== 授课中(status=2)超时兜底 ====================

    /**
     * 查询授课中超时候选订单：按 COALESCE(start_time, create_time) 起点 ≤ deadline 过滤，
     * 按起点升序、id 升序稳定排序并限制批量大小。
     */
    @Select("SELECT * FROM appointment WHERE status = 2 " +
            "AND COALESCE(start_time, create_time) <= #{deadline} " +
            "ORDER BY COALESCE(start_time, create_time) ASC, id ASC LIMIT #{limit}")
    List<AppointmentEntity> selectTeachingTimeoutBefore(@Param("deadline") LocalDateTime deadline,
                                                         @Param("limit") int limit);

    /**
     * 授课中超时提醒计数条件推进（独立于待确认 remind_count），同时写 finish_last_remind_time。
     * 只有 finish_remind_count 小于目标阶段（含 NULL 兼容）且仍是 status=2 时才更新成功。
     */
    @Update("UPDATE appointment SET finish_remind_count = #{stage}, finish_last_remind_time = #{now} " +
            "WHERE id = #{id} AND status = 2 AND (finish_remind_count IS NULL OR finish_remind_count < #{stage})")
    int markFinishRemindIfLower(@Param("id") Long id, @Param("stage") int stage, @Param("now") LocalDateTime now);

    /** T3 系统自动确认完成 CAS：仅 status=2 生效，写 finish_time、finish_source='timeout'、finish_remind_count=3 */
    @Update("UPDATE appointment SET status = 3, finish_time = #{now}, finish_source = 'timeout', finish_remind_count = 3 " +
            "WHERE id = #{id} AND status = 2")
    int finishTeachingIfTimeout(@Param("id") Long id, @Param("now") LocalDateTime now);

    /** 管理员代确认完成 CAS：仅 status=2 生效，写 finish_time、finish_source='admin'（保留原提醒计数） */
    @Update("UPDATE appointment SET status = 3, finish_time = #{now}, finish_source = 'admin' " +
            "WHERE id = #{id} AND status = 2")
    int finishTeachingIfAdmin(@Param("id") Long id, @Param("now") LocalDateTime now);

    /**
     * 查询老师当前进行中的订单数：0待确认 / 1已预约 / 2授课中。
     * 用于老师主动下架前的拦截，注意 tutor_id 存的是老师 user.id。
     */
    @Select("SELECT COUNT(*) FROM appointment " +
            "WHERE tutor_id = #{tutorId} AND status IN (0, 1, 2)")
    long countOngoingByTutor(@Param("tutorId") Long tutorId);

    /**
     * 查询同一老师同一日期同一时间段的未结束订单数（用于时段冲突校验）
     */
    @Select("SELECT COUNT(*) FROM appointment " +
            "WHERE tutor_id = #{tutorId} AND appoint_date = #{date} AND time_slot = #{timeSlot} " +
            "AND status IN (0, 1, 2, 3)")
    long countConflict(@Param("tutorId") Long tutorId,
                       @Param("date") java.time.LocalDate date,
                       @Param("timeSlot") String timeSlot);

    /** 行锁：锁定订单行，用于调课同意/拒绝并发控制 */
    @Select("SELECT id FROM appointment WHERE id = #{id} FOR UPDATE")
    Long lockById(@Param("id") Long id);

    /**
     * 查询同一学生同一日期同一时间段的有效订单数（学生自身课表冲突校验）。
     * 同一时段不允许同时上两节课：0待确认/1已预约/2授课中/3已完成均占用；
     * 仅已取消(4)、已拒绝(5) 不占用。
     *
     * @param excludeId 调课时传当前订单 id，避免学生被自己的原订单拦下；下单时传 null
     */
    @Select("<script>" +
            "SELECT COUNT(*) FROM appointment " +
            "WHERE student_id = #{studentId} AND appoint_date = #{date} AND time_slot = #{timeSlot} " +
            "AND status IN (0, 1, 2, 3) " +
            "<if test='excludeId != null'>AND id != #{excludeId}</if>" +
            "</script>")
    long countStudentConflict(@Param("studentId") Long studentId,
                              @Param("date") java.time.LocalDate date,
                              @Param("timeSlot") String timeSlot,
                              @Param("excludeId") Long excludeId);

    /**
     * 批量统计各老师(user.id)的已完成订单数（授课经验，供列表展示）
     */
    @Select("<script>" +
            "SELECT tutor_id AS tutorId, COUNT(*) AS cnt FROM appointment " +
            "WHERE status = 3 AND tutor_id IN " +
            "<foreach collection='ids' item='id' open='(' separator=',' close=')'>#{id}</foreach> " +
            "GROUP BY tutor_id" +
            "</script>")
    List<Map<String, Object>> countFinishedGroupByTutorIds(@Param("ids") List<Long> ids);

    /**
     * 按月统计老师已完成订单数与收入合计
     */
    @Select("SELECT COUNT(*) AS cnt, COALESCE(SUM(total_price), 0) AS amount " +
            "FROM appointment " +
            "WHERE tutor_id = #{tutorId} AND status = 3 " +
            "AND DATE_FORMAT(appoint_date, '%Y-%m') = #{month}")
    Map<String, Object> sumIncomeByMonth(@Param("tutorId") Long tutorId,
                                         @Param("month") String month);

    /**
     * 近6个月每月收入（老师端收入页柱状图）
     */
    @Select("SELECT DATE_FORMAT(appoint_date, '%Y-%m') AS month, COUNT(*) AS cnt, " +
            "COALESCE(SUM(total_price), 0) AS amount " +
            "FROM appointment " +
            "WHERE tutor_id = #{tutorId} AND status = 3 " +
            "AND appoint_date >= DATE_SUB(CURDATE(), INTERVAL 5 MONTH) " +
            "GROUP BY DATE_FORMAT(appoint_date, '%Y-%m') " +
            "ORDER BY month")
    List<Map<String, Object>> sumIncomeLast6Months(@Param("tutorId") Long tutorId);

    /**
     * 老师视角：按学生聚合订单（我的学生列表）
     */
    @Select("SELECT student_id AS student_id, COUNT(*) AS order_count, " +
            "MAX(CASE WHEN status = 3 THEN appoint_date END) AS last_date, " +
            "SUM(CASE WHEN status = 3 THEN 1 ELSE 0 END) AS finished_count, " +
            "SUM(CASE WHEN status IN (1,2) THEN 1 ELSE 0 END) AS waiting_count " +
            "FROM appointment " +
            "WHERE tutor_id = #{tutorId} AND status IN (1,2,3) " +
            "GROUP BY student_id " +
            "ORDER BY last_date DESC, student_id ASC")
    List<Map<String, Object>> myStudents(@Param("tutorId") Long tutorId);

    /**
     * 老师学科收入分布：已完成订单按学科分组
     */
    @Select("SELECT a.subject_id AS subjectId, s.name AS subjectName, " +
            "COUNT(*) AS cnt, COALESCE(SUM(a.total_price), 0) AS amount " +
            "FROM appointment a LEFT JOIN subject s ON a.subject_id = s.id " +
            "WHERE a.tutor_id = #{tutorId} AND a.status = 3 " +
            "GROUP BY a.subject_id, s.name " +
            "ORDER BY amount DESC")
    List<Map<String, Object>> subjectIncome(@Param("tutorId") Long tutorId);

    /**
     * 老师订单状态分布：按状态分组计数
     */
    @Select("SELECT status AS status, COUNT(*) AS cnt FROM appointment " +
            "WHERE tutor_id = #{tutorId} GROUP BY status ORDER BY status")
    List<Map<String, Object>> statusDistribution(@Param("tutorId") Long tutorId);

    /** 某老师日期范围内已被有效/已完成订单占用的日期时段 */
    @Select("SELECT appoint_date AS appointDate, time_slot AS timeSlot, COUNT(*) AS cnt " +
            "FROM appointment WHERE tutor_id = #{tutorId} AND appoint_date BETWEEN #{from} AND #{to} " +
            "AND status IN (0, 1, 2, 3) GROUP BY appoint_date, time_slot " +
            "ORDER BY appoint_date ASC, time_slot ASC")
    List<Map<String, Object>> selectOccupiedSlots(@Param("tutorId") Long tutorId,
                                                   @Param("from") LocalDate from,
                                                   @Param("to") LocalDate to);

    // ==================== 超时未确认（二期） ====================

    /**
     * 扫描待确认且已超过 T1 的订单（按创建时间升序），limit 防止单次扫描过大。
     */
    @Select("SELECT * FROM appointment WHERE status = 0 AND create_time <= #{deadline} " +
            "ORDER BY create_time ASC LIMIT #{limit}")
    List<AppointmentEntity> selectPendingBefore(@Param("deadline") LocalDateTime deadline,
                                                @Param("limit") int limit);

    /**
     * 幂等推进提醒阶段：仅当当前 remind_count 小于目标阶段才更新。
     * 并发/重复扫描时只有第一次能成功（返回 1），后续返回 0，保证同一阶段只提醒一次。
     */
    @Update("UPDATE appointment SET remind_count = #{stage}, last_remind_time = #{now} " +
            "WHERE id = #{id} AND status = 0 " +
            "AND (remind_count IS NULL OR remind_count < #{stage})")
    int markRemindIfLower(@Param("id") Long id,
                          @Param("stage") int stage,
                          @Param("now") LocalDateTime now);

    /**
     * 管理员再催一次：不限阶段，提醒次数 +1，并刷新最近提醒时间。
     */
    @Update("UPDATE appointment SET remind_count = COALESCE(remind_count, 0) + 1, " +
            "last_remind_time = #{now} WHERE id = #{id} AND status = 0")
    int markAdminRemind(@Param("id") Long id, @Param("now") LocalDateTime now);

    /**
     * 超时自动关闭 / 管理员代取消：仅允许从待确认(0) → 已取消(4)，并写取消来源。
     * status 离开 0/1/2 后 active_flag 自动变 NULL，时段释放。
     */
    @Update("UPDATE appointment SET status = 4, cancel_reason = #{reason}, cancel_note = #{note} " +
            "WHERE id = #{id} AND status = 0")
    int cancelIfPending(@Param("id") Long id,
                        @Param("reason") String reason,
                        @Param("note") String note);

    /** 学生取消成功后补写取消来源（仅当为空时，避免覆盖系统/管理员原因） */
    @Update("UPDATE appointment SET cancel_reason = #{reason} " +
            "WHERE id = #{id} AND status = 4 AND cancel_reason IS NULL")
    int updateCancelReasonIfNull(@Param("id") Long id, @Param("reason") String reason);

    /** 老师拒绝预约时写入拒绝原因（复用 cancel_note 列，仅 status=5 时展示） */
    @Update("UPDATE appointment SET cancel_note = #{note} WHERE id = #{id} AND status = 5")
    int updateRejectNote(@Param("id") Long id, @Param("note") String note);

    /** 老师视角：单个学生的聚合统计（与 myStudents 同口径） */
    @Select("SELECT student_id AS student_id, COUNT(*) AS order_count, " +
            "SUM(CASE WHEN status = 3 THEN 1 ELSE 0 END) AS finished_count, " +
            "SUM(CASE WHEN status IN (1,2) THEN 1 ELSE 0 END) AS waiting_count, " +
            "MAX(CASE WHEN status = 3 THEN appoint_date END) AS last_date " +
            "FROM appointment " +
            "WHERE tutor_id = #{tutorId} AND student_id = #{studentId} AND status IN (1,2,3) " +
            "GROUP BY student_id")
    Map<String, Object> myStudentSummary(@Param("tutorId") Long tutorId, @Param("studentId") Long studentId);

    // ==================== 学生学习档案 / 成长汇总（仅老师本人 + 本人学生；完成类仅 status=3） ====================

    /** 学习档案：该老师与该学生已完成订单按科目聚合（完成次数、金额） */
    @Select("SELECT a.subject_id AS subjectId, s.name AS subjectName, " +
            "COUNT(*) AS finishedCount, COALESCE(SUM(a.total_price), 0) AS amount " +
            "FROM appointment a LEFT JOIN subject s ON a.subject_id = s.id " +
            "WHERE a.tutor_id = #{tutorId} AND a.student_id = #{studentId} AND a.status = 3 " +
            "GROUP BY a.subject_id, s.name " +
            "ORDER BY finishedCount DESC, amount DESC, a.subject_id ASC")
    List<StudentArchiveVO.SubjectHoursVO> studentArchiveSubjectHours(@Param("tutorId") Long tutorId,
                                                                      @Param("studentId") Long studentId);

    /** 学习档案：该老师与该学生已完成订单在指定日期区间内按自然月聚合完成数 */
    @Select("SELECT DATE_FORMAT(appoint_date, '%Y-%m') AS month, COUNT(*) AS finishedCount " +
            "FROM appointment " +
            "WHERE tutor_id = #{tutorId} AND student_id = #{studentId} AND status = 3 " +
            "AND appoint_date BETWEEN #{from} AND #{to} " +
            "GROUP BY DATE_FORMAT(appoint_date, '%Y-%m') " +
            "ORDER BY month")
    List<Map<String, Object>> studentArchiveMonthlyCounts(@Param("tutorId") Long tutorId,
                                                           @Param("studentId") Long studentId,
                                                           @Param("from") LocalDate from,
                                                           @Param("to") LocalDate to);

    /** 学习档案：该老师为该学生已完成订单填写的学习报告（不泄露其他老师/学生报告） */
    @Select("SELECT r.id AS id, r.order_id AS orderId, a.order_no AS orderNo, s.name AS subjectName, " +
            "a.appoint_date AS appointDate, a.time_slot AS timeSlot, r.content AS content, " +
            "r.create_time AS createTime, r.update_time AS updateTime " +
            "FROM study_report r " +
            "JOIN appointment a ON r.order_id = a.id " +
            "LEFT JOIN subject s ON a.subject_id = s.id " +
            "WHERE a.tutor_id = #{tutorId} AND a.student_id = #{studentId} AND a.status = 3 " +
            "AND r.teacher_id = #{tutorId} AND r.student_id = #{studentId} " +
            "ORDER BY a.appoint_date DESC, a.time_slot DESC, r.id DESC")
    List<StudentArchiveVO.ReportItemVO> studentArchiveReports(@Param("tutorId") Long tutorId,
                                                              @Param("studentId") Long studentId);

    /** 学习档案：该学生对该老师已完成订单提交的评价（不混用老师全站评价） */
    @Select("SELECT e.id AS id, e.order_id AS orderId, a.order_no AS orderNo, s.name AS subjectName, " +
            "e.score AS score, e.content AS content, e.reply AS reply, e.create_time AS createTime " +
            "FROM evaluation e " +
            "JOIN appointment a ON e.order_id = a.id " +
            "LEFT JOIN subject s ON a.subject_id = s.id " +
            "WHERE e.tutor_id = #{tutorId} AND e.student_id = #{studentId} " +
            "AND a.tutor_id = #{tutorId} AND a.student_id = #{studentId} AND a.status = 3 " +
            "ORDER BY e.create_time DESC, e.id DESC")
    List<StudentArchiveVO.EvaluationItemVO> studentArchiveEvaluations(@Param("tutorId") Long tutorId,
                                                                      @Param("studentId") Long studentId);
}
