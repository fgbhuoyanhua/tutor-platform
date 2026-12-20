package com.tutor.platform.controller;

import com.tutor.platform.common.ApiResponse;
import com.tutor.platform.common.BizException;
import com.tutor.platform.common.UserContext;
import com.tutor.platform.entity.AppointmentEntity;
import com.tutor.platform.entity.StudyReportEntity;
import com.tutor.platform.mapper.AppointmentMapper;
import com.tutor.platform.mapper.StudyReportMapper;
import com.tutor.platform.security.RoleInterceptor;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.web.method.HandlerMethod;

import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * 学习报告读取权限测试：学生只能查看自己订单的报告。
 *
 * <p>核心回归是「学生 A 读取学生 B 的订单报告必须 403」；同时锁住
 * 「未写报告返回 200 + null」这一原有正常流程，避免改成 404 破坏前端。
 */
@ExtendWith(MockitoExtension.class)
class StudyReportSecurityTest {

    private static final Long REPORT_ORDER_ID = 1L;
    private static final Long STUDENT_A_ID = 4L;
    private static final Long STUDENT_B_ID = 15L;

    @Mock
    private StudyReportMapper reportMapper;

    @Mock
    private AppointmentMapper appointmentMapper;

    @InjectMocks
    private StudyReportController controller;

    @BeforeEach
    void setUp() {
        UserContext.set(STUDENT_A_ID, UserContext.ROLE_STUDENT);
    }

    @AfterEach
    void tearDown() {
        UserContext.clear();
    }

    @Test
    @DisplayName("学生查看自己订单的报告：200 且返回报告内容")
    void ownOrderReturnsReport() {
        StudyReportEntity report = report("函数与导数");
        AppointmentEntity order = order(REPORT_ORDER_ID, STUDENT_A_ID);
        when(reportMapper.selectOne(any())).thenReturn(report);
        when(appointmentMapper.selectById(REPORT_ORDER_ID)).thenReturn(order);

        ApiResponse<StudyReportEntity> response = controller.getReport(REPORT_ORDER_ID);

        assertEquals(200, response.getCode());
        assertSame(report, response.getData());
        assertEquals("函数与导数", response.getData().getContent());
    }

    @Test
    @DisplayName("学生查看别人订单的报告：403，不能泄露报告内容，也不查报告")
    void otherStudentOrderIsRejected() {
        AppointmentEntity order = order(REPORT_ORDER_ID, STUDENT_B_ID);
        when(appointmentMapper.selectById(REPORT_ORDER_ID)).thenReturn(order);

        BizException ex = assertThrows(BizException.class,
                () -> controller.getReport(REPORT_ORDER_ID));

        assertEquals(403, ex.getCode());
        assertEquals("无权查看该学习报告", ex.getMessage());
        verify(reportMapper, never()).selectOne(any());
    }

    @Test
    @DisplayName("学生查看别人订单且没有报告：仍 403，不能用 200+null 探测报告是否存在")
    void otherStudentOrderWithoutReportIsRejected() {
        AppointmentEntity order = order(REPORT_ORDER_ID, STUDENT_B_ID);
        when(appointmentMapper.selectById(REPORT_ORDER_ID)).thenReturn(order);

        BizException ex = assertThrows(BizException.class,
                () -> controller.getReport(REPORT_ORDER_ID));

        assertEquals(403, ex.getCode());
        assertEquals("无权查看该学习报告", ex.getMessage());
        verify(reportMapper, never()).selectOne(any());
    }

    @Test
    @DisplayName("自己订单还没写报告：200 + data=null，保持“暂无报告”流程")
    void missingReportReturnsNullData() {
        AppointmentEntity order = order(REPORT_ORDER_ID, STUDENT_A_ID);
        when(appointmentMapper.selectById(REPORT_ORDER_ID)).thenReturn(order);
        when(reportMapper.selectOne(any())).thenReturn(null);

        ApiResponse<StudyReportEntity> response = controller.getReport(REPORT_ORDER_ID);

        assertEquals(200, response.getCode());
        assertNull(response.getData());
        verify(appointmentMapper).selectById(REPORT_ORDER_ID);
    }

    @Test
    @DisplayName("订单不存在：404，且不查报告")
    void missingOrderReturns404() {
        when(appointmentMapper.selectById(REPORT_ORDER_ID)).thenReturn(null);

        BizException ex = assertThrows(BizException.class,
                () -> controller.getReport(REPORT_ORDER_ID));

        assertEquals(404, ex.getCode());
        assertEquals("订单不存在", ex.getMessage());
        verify(appointmentMapper).selectById(REPORT_ORDER_ID);
        verify(reportMapper, never()).selectOne(any());
    }

    @Test
    @DisplayName("订单老师本人可以查看该订单的学习报告")
    void tutorCanViewOrderReport() {
        UserContext.set(2L, UserContext.ROLE_TUTOR);
        StudyReportEntity report = report("函数与导数");
        AppointmentEntity order = order(REPORT_ORDER_ID, STUDENT_A_ID);
        when(reportMapper.selectOne(any())).thenReturn(report);
        when(appointmentMapper.selectById(REPORT_ORDER_ID)).thenReturn(order);

        ApiResponse<StudyReportEntity> response = controller.getReport(REPORT_ORDER_ID);

        assertEquals(200, response.getCode());
        assertSame(report, response.getData());
    }

    @Test
    @DisplayName("管理员可以查看任意订单的学习报告")
    void adminCanViewAnyOrderReport() {
        UserContext.set(1L, UserContext.ROLE_ADMIN);
        StudyReportEntity report = report("函数与导数");
        AppointmentEntity order = order(REPORT_ORDER_ID, STUDENT_B_ID);
        when(reportMapper.selectOne(any())).thenReturn(report);
        when(appointmentMapper.selectById(REPORT_ORDER_ID)).thenReturn(order);

        ApiResponse<StudyReportEntity> response = controller.getReport(REPORT_ORDER_ID);

        assertEquals(200, response.getCode());
        assertSame(report, response.getData());
    }

    @Test
    @DisplayName("其他老师不能查看非本人订单的学习报告：403")
    void otherTutorIsRejected() {
        UserContext.set(99L, UserContext.ROLE_TUTOR);
        AppointmentEntity order = order(REPORT_ORDER_ID, STUDENT_A_ID);
        order.setTutorId(2L);
        when(appointmentMapper.selectById(REPORT_ORDER_ID)).thenReturn(order);

        BizException ex = assertThrows(BizException.class,
                () -> controller.getReport(REPORT_ORDER_ID));

        assertEquals(403, ex.getCode());
        verify(reportMapper, never()).selectOne(any());
    }

    @Test
    @DisplayName("提交报告 orderId 非数字：400 参数错误，而不是 500")
    void nonNumericOrderIdReturns400() {
        Map<String, String> body = new HashMap<>();
        body.put("orderId", "not-a-number");
        body.put("content", "函数与导数");

        BizException ex = assertThrows(BizException.class, () -> controller.submit(body));

        assertEquals(400, ex.getCode());
        assertEquals("订单ID格式不正确", ex.getMessage());
        verifyNoInteractions(appointmentMapper);
    }

    @Test
    @DisplayName("提交报告缺 orderId：400 参数错误，并明确提示")
    void missingOrderIdReturns400() {
        Map<String, String> body = new HashMap<>();
        body.put("content", "函数与导数");

        BizException ex = assertThrows(BizException.class, () -> controller.submit(body));

        assertEquals(400, ex.getCode());
        assertEquals("订单ID不能为空", ex.getMessage());
        verifyNoInteractions(appointmentMapper);
    }

    private StudyReportEntity report(String content) {
        StudyReportEntity report = new StudyReportEntity();
        report.setOrderId(REPORT_ORDER_ID);
        report.setTeacherId(2L);
        report.setStudentId(STUDENT_A_ID);
        report.setContent(content);
        return report;
    }

    private AppointmentEntity order(Long orderId, Long studentId) {
        AppointmentEntity order = new AppointmentEntity();
        order.setId(orderId);
        order.setStudentId(studentId);
        order.setTutorId(2L);
        order.setStatus(3);
        return order;
    }
}
