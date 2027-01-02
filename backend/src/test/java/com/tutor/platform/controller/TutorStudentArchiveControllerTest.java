package com.tutor.platform.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.tutor.platform.common.BizException;
import com.tutor.platform.common.GlobalExceptionHandler;
import com.tutor.platform.common.UserContext;
import com.tutor.platform.security.JwtInterceptor;
import com.tutor.platform.security.JwtUtil;
import com.tutor.platform.security.RequireRole;
import com.tutor.platform.security.RoleInterceptor;
import com.tutor.platform.security.UserStatusCache;
import com.tutor.platform.service.OrderService;
import com.tutor.platform.service.TutorService;
import com.tutor.platform.vo.StudentArchiveVO;
import io.jsonwebtoken.Claims;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;

import java.lang.reflect.Method;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 老师端学生学习档案接口：真实 JwtInterceptor + RoleInterceptor + GlobalExceptionHandler，
 * 覆盖未登录 401、学生/管理员 403、老师 200 委托当前 uid、非本人学生 404 不泄露数据、注解契约。
 */
class TutorStudentArchiveControllerTest {

    private OrderService orderService;
    private JwtUtil jwtUtil;
    private UserStatusCache userStatusCache;
    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        orderService = mock(OrderService.class);
        jwtUtil = mock(JwtUtil.class);
        userStatusCache = mock(UserStatusCache.class);
        ObjectMapper objectMapper = new ObjectMapper();
        objectMapper.findAndRegisterModules();
        objectMapper.disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);
        mockMvc = MockMvcBuilders.standaloneSetup(new TutorController(mock(TutorService.class), orderService))
                .setControllerAdvice(new GlobalExceptionHandler())
                .setMessageConverters(new MappingJackson2HttpMessageConverter(objectMapper))
                .addInterceptors(new JwtInterceptor(jwtUtil, userStatusCache), new RoleInterceptor())
                .build();
    }

    @AfterEach
    void tearDown() {
        UserContext.clear();
    }

    private void mockRoleToken(String rawToken, Long uid, int role) {
        Claims claims = mock(Claims.class);
        when(claims.get("uid", Long.class)).thenReturn(uid);
        when(claims.get("role", Integer.class)).thenReturn(role);
        when(jwtUtil.parseToken(rawToken)).thenReturn(claims);
        when(jwtUtil.getTokenVersion(claims)).thenReturn(0);
        when(userStatusCache.getSnapshot(uid)).thenReturn(new UserStatusCache.AuthSnapshot(1, 0));
    }

    @Test
    @DisplayName("未登录访问档案接口 -> 401（/api/tutors/my-students 前缀不被公开白名单放行）")
    void unauthenticated401() throws Exception {
        mockMvc.perform(get("/api/tutors/my-students/4/archive"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(401));
        verifyNoInteractions(orderService);
    }

    @Test
    @DisplayName("学生(role=1)/管理员(role=3)访问档案接口 -> 403 且不进服务")
    void studentAndAdmin403() throws Exception {
        mockRoleToken("student-tok", 4L, UserContext.ROLE_STUDENT);
        mockRoleToken("admin-tok", 1L, UserContext.ROLE_ADMIN);

        for (String token : Arrays.asList("student-tok", "admin-tok")) {
            mockMvc.perform(get("/api/tutors/my-students/4/archive").header("Authorization", "Bearer " + token))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.code").value(403));
        }
        verifyNoInteractions(orderService);
    }

    @Test
    @DisplayName("老师访问 -> 200，以当前登录 uid 委托服务并返回档案结构")
    void tutor200DelegatesWithCurrentUid() throws Exception {
        mockRoleToken("tutor-tok", 2L, UserContext.ROLE_TUTOR);
        StudentArchiveVO vo = StudentArchiveVO.builder()
                .studentId(4L).studentName("张同学")
                .orderCount(5L).finishedCount(3L).waitingCount(2L).lastDate("2026-12-20")
                .finishedHours(6L).totalAmount(new BigDecimal("300.50"))
                .subjectHours(List.of(StudentArchiveVO.SubjectHoursVO.builder()
                        .subjectId(2L).subjectName("数学").finishedCount(2L).hours(4L)
                        .amount(new BigDecimal("200.00")).build()))
                .monthlyTrend(List.of(StudentArchiveVO.MonthlyTrendVO.builder()
                        .month("2027-01").finishedCount(2L).hours(4L).build()))
                .reportCount(1L)
                .reports(List.of(StudentArchiveVO.ReportItemVO.builder()
                        .id(11L).orderId(101L).orderNo("NO-101").subjectName("数学")
                        .appointDate(LocalDate.of(2026, 12, 1)).timeSlot("09:00-11:00").content("报告").build()))
                .evaluationCount(1L).averageScore(new BigDecimal("4.50"))
                .evaluations(List.of(StudentArchiveVO.EvaluationItemVO.builder()
                        .id(21L).orderId(101L).orderNo("NO-101").subjectName("数学").score(5).content("好").build()))
                .build();
        when(orderService.studentArchive(2L, 4L)).thenReturn(vo);

        mockMvc.perform(get("/api/tutors/my-students/4/archive").header("Authorization", "Bearer tutor-tok"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.studentId").value(4))
                .andExpect(jsonPath("$.data.studentName").value("张同学"))
                .andExpect(jsonPath("$.data.orderCount").value(5))
                .andExpect(jsonPath("$.data.finishedHours").value(6))
                .andExpect(jsonPath("$.data.totalAmount").value(300.5))
                .andExpect(jsonPath("$.data.subjectHours[0].subjectName").value("数学"))
                .andExpect(jsonPath("$.data.monthlyTrend[0].month").value("2027-01"))
                .andExpect(jsonPath("$.data.reportCount").value(1))
                .andExpect(jsonPath("$.data.reports[0].orderNo").value("NO-101"))
                .andExpect(jsonPath("$.data.evaluationCount").value(1))
                .andExpect(jsonPath("$.data.averageScore").value(4.5))
                .andExpect(jsonPath("$.data.evaluations[0].score").value(5));

        verify(orderService).studentArchive(2L, 4L);
        assertNull(UserContext.getUid());
    }

    @Test
    @DisplayName("非本人学生/不存在 -> 404 业务异常，仅返回通用错误不泄露姓名等数据")
    void notMyStudent404() throws Exception {
        mockRoleToken("tutor-tok", 2L, UserContext.ROLE_TUTOR);
        when(orderService.studentArchive(2L, 99L)).thenThrow(new BizException(404, "学生不存在或不是您的学生"));

        mockMvc.perform(get("/api/tutors/my-students/99/archive").header("Authorization", "Bearer tutor-tok"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value(404))
                .andExpect(jsonPath("$.message").value("学生不存在或不是您的学生"));
        verify(orderService).studentArchive(2L, 99L);
    }

    @Test
    @DisplayName("契约反射：GET /my-students/{studentId}/archive 且 @RequireRole 仅老师")
    void contractAnnotationsLocked() throws Exception {
        assertEquals("/api/tutors", TutorController.class.getAnnotation(RequestMapping.class).value()[0]);
        Method m = TutorController.class.getMethod("studentArchive", Long.class);
        GetMapping mapping = m.getAnnotation(GetMapping.class);
        assertNotNull(mapping);
        assertEquals("/my-students/{studentId}/archive", mapping.value()[0]);
        RequireRole role = m.getAnnotation(RequireRole.class);
        assertNotNull(role, "@RequireRole is required on studentArchive");
        assertEquals(List.of(UserContext.ROLE_TUTOR), Arrays.stream(role.value()).boxed().toList());
    }
}
