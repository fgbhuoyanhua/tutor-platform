package com.tutor.platform.controller;

import com.tutor.platform.common.ApiResponse;
import com.tutor.platform.common.BizException;
import com.tutor.platform.common.UserContext;
import com.tutor.platform.entity.AppointmentEntity;
import com.tutor.platform.mapper.AppointmentMapper;
import com.tutor.platform.mapper.StudyReportMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class StudyReportGapTest {

    @Mock StudyReportMapper reportMapper;
    @Mock AppointmentMapper appointmentMapper;
    @InjectMocks StudyReportController controller;

    @BeforeEach
    void setUp() {
        UserContext.set(4L, UserContext.ROLE_STUDENT);
    }

    @AfterEach
    void tearDown() {
        UserContext.clear();
    }

    @Test
    @DisplayName("submit：orderId 空白、content 为 null 或空白均返回 400 且不查订单")
    void submitBlankValidation() {
        Map<String, String> blankOrderId = new HashMap<>();
        blankOrderId.put("orderId", "   ");
        blankOrderId.put("content", "内容");
        BizException e1 = assertThrows(BizException.class, () -> controller.submit(blankOrderId));
        assertEquals(400, e1.getCode());
        assertEquals("订单ID不能为空", e1.getMessage());

        Map<String, String> nullContent = new HashMap<>();
        nullContent.put("orderId", "7");
        BizException e2 = assertThrows(BizException.class, () -> controller.submit(nullContent));
        assertEquals(400, e2.getCode());
        assertEquals("报告内容不能为空", e2.getMessage());

        Map<String, String> blankContent = new HashMap<>();
        blankContent.put("orderId", "7");
        blankContent.put("content", "   ");
        BizException e3 = assertThrows(BizException.class, () -> controller.submit(blankContent));
        assertEquals(400, e3.getCode());
        assertEquals("报告内容不能为空", e3.getMessage());
        verify(appointmentMapper, never()).selectById(any());
    }

    @Test
    @DisplayName("getReport：登录上下文角色为 null 时非管理员，但订单学生本人仍可读取")
    void getReportWithNullRoleOwnStudent() {
        UserContext.set(4L, null);
        AppointmentEntity order = new AppointmentEntity();
        order.setId(7L);
        order.setStudentId(4L);
        order.setTutorId(2L);
        order.setStatus(3);
        when(appointmentMapper.selectById(7L)).thenReturn(order);
        when(reportMapper.selectOne(any())).thenReturn(null);

        ApiResponse<?> response = controller.getReport(7L);

        assertEquals(200, response.getCode());
        assertNull(response.getData());
        verify(appointmentMapper).selectById(7L);
    }
}