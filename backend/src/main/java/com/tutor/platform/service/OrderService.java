package com.tutor.platform.service;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.tutor.platform.dto.AppointmentCreateDTO;
import com.tutor.platform.vo.IncomeVO;
import com.tutor.platform.vo.MyStudentVO;
import com.tutor.platform.vo.OrderVO;
import com.tutor.platform.vo.StudentArchiveVO;
import com.tutor.platform.vo.TutorDashboardVO;

import java.time.LocalDate;
import java.util.List;

/**
 * 预约订单服务：提交预约、接单、拒绝、取消、完成
 */
public interface OrderService {

    Long create(Long studentId, AppointmentCreateDTO dto);

    void confirm(Long orderId, Long tutorId);

    void reject(Long orderId, Long tutorId);

    /** 老师拒绝预约（可附带拒绝原因，写入订单备注并随消息通知学生） */
    void reject(Long orderId, Long tutorId, String reason);

    void cancel(Long orderId, Long studentId);

    void start(Long orderId, Long tutorId);

    void finish(Long orderId, Long studentId);

    /** 按角色查订单列表（学生看自己的，老师看收到的） */
    IPage<OrderVO> pageList(Long uid, Integer role, long page, long size);

    /** 按角色查订单列表，支持状态、授课日期范围、学生筛选（老师端） */
    IPage<OrderVO> pageList(Long uid, Integer role, long page, long size,
                            Integer status, LocalDate startDate, LocalDate endDate, Long studentId);

    /** 按角色查订单列表，支持状态、授课日期范围、学生筛选（老师端）与关键词（订单号/对方姓名/科目） */
    IPage<OrderVO> pageList(Long uid, Integer role, long page, long size,
                            Integer status, LocalDate startDate, LocalDate endDate, Long studentId,
                            String keyword);

    /** 老师收入统计（按授课月份，仅已完成订单） */
    IncomeVO incomeByMonth(Long tutorId, String month);

    /** 老师近6个月收入趋势 */
    List<IncomeVO> incomeLast6Months(Long tutorId);

    /** 老师收入趋势（按时间范围，跨度≤62天按天、否则按月） */
    List<IncomeVO> incomeTrend(Long tutorId, LocalDate startDate, LocalDate endDate, String range);

    /** 老师端数据看板默认近6个月 */
    TutorDashboardVO dashboard(Long tutorId);

    /** 老师端数据看板（按时间范围：startDate/endDate 或 range=1m|3m|1y） */
    TutorDashboardVO dashboard(Long tutorId, LocalDate startDate, LocalDate endDate, String range);

    /** 老师"我的学生"聚合列表 */
    List<MyStudentVO> myStudents(Long tutorId);

    /** 老师"我的学生"单人聚合统计（与列表同口径） */
    MyStudentVO myStudentSummary(Long tutorId, Long studentId);

    /**
     * 老师视角：单个学生的学习档案 / 成长汇总（概览、完成课时/金额、学科学时、近 6 个月趋势、
     * 学习报告、评价记录）；仅统计 tutor_id=当前老师 user.id 且 student_id=该学生的订单，
     * 完成类聚合仅 status=3；非本人学生抛 404 不泄露任何数据。
     */
    StudentArchiveVO studentArchive(Long tutorId, Long studentId);

    /** 管理员：全量订单分页查询（可按状态筛选） */
    IPage<OrderVO> adminPage(Integer status, long page, long size);

    /** 管理员：全量订单分页查询（状态/关键词/授课日期范围） */
    IPage<OrderVO> adminPage(Integer status, String keyword, LocalDate startDate, LocalDate endDate,
                             long page, long size);

    /** 管理员：订单详情 */
    OrderVO adminOrderDetail(Long orderId);

    /** 学生发起调课申请（仅已预约订单） */
    void rescheduleRequest(Long orderId, Long studentId, String newDate, String newSlot);

    /** 老师同意调课 */
    void rescheduleAccept(Long orderId, Long tutorId);

    /** 老师拒绝调课 */
    void rescheduleReject(Long orderId, Long tutorId);

    /** 老师拒绝调课（可附带拒绝理由，落库 reschedule.reject_reason 并通知学生） */
    void rescheduleReject(Long orderId, Long tutorId, String reason);

    /**
     * 学生导出指定自然月（YYYY-MM）课程表为 iCalendar 文本：
     * 仅当前学生本人、预约日期在该月、状态为已预约/授课中/已完成的订单，按日期与开始时间升序。
     */
    String exportCalendarIcs(Long studentId, String month);

    /**
     * 老师导出指定自然月（YYYY-MM）授课日历为 iCalendar 文本：
     * 仅当前老师本人（appointment.tutor_id = 老师 user.id）、预约日期在该月、
     * 状态为已预约/授课中/已完成的订单，按日期与开始时间升序。
     */
    String exportTeachingCalendarIcs(Long tutorId, String month);
}
