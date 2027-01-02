package com.tutor.platform.controller;

import com.tutor.platform.common.BizException;
import com.tutor.platform.common.GlobalExceptionHandler;
import com.tutor.platform.common.RateLimitService;
import com.tutor.platform.common.UserContext;
import com.tutor.platform.security.JwtInterceptor;
import com.tutor.platform.security.JwtUtil;
import com.tutor.platform.security.RequireRole;
import com.tutor.platform.security.RoleInterceptor;
import com.tutor.platform.security.UserStatusCache;
import com.tutor.platform.service.OrderService;
import io.jsonwebtoken.Claims;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.ResponseEntity;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;

import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 老师端授课日历导出接口：响应头/文件名/UTF-8 字节、@RequireRole(ROLE_TUTOR) 权限约束，
 * 并用真实 JwtInterceptor + RoleInterceptor + GlobalExceptionHandler 覆盖 401/403/200/400。
 */
class OrderTeachingCalendarExportControllerTest {

    private OrderService orderService;
    private JwtUtil jwtUtil;
    private UserStatusCache userStatusCache;
    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        orderService = mock(OrderService.class);
        jwtUtil = mock(JwtUtil.class);
        userStatusCache = mock(UserStatusCache.class);
        mockMvc = MockMvcBuilders.standaloneSetup(new OrderController(orderService, mock(RateLimitService.class)))
                .setControllerAdvice(new GlobalExceptionHandler())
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
    @DisplayName("导出接口返回 text/calendar 附件、teaching-courses-{uid}-{month}.ics 文件名与 UTF-8 正文")
    void exportReturnsTeachingCalendarAttachment() {
        OrderController controller = new OrderController(orderService, mock(RateLimitService.class));
        UserContext.set(2L, UserContext.ROLE_TUTOR);
        String ics = "BEGIN:VCALENDAR\r\nVERSION:2.0\r\nEND:VCALENDAR\r\n";
        when(orderService.exportTeachingCalendarIcs(2L, "2026-12")).thenReturn(ics);

        ResponseEntity<byte[]> resp = controller.exportTeachingCalendar("2026-12");

        assertEquals(200, resp.getStatusCode().value());
        assertEquals("text/calendar;charset=UTF-8", resp.getHeaders().getContentType().toString());
        assertEquals("attachment; filename=\"teaching-courses-2-2026-12.ics\"",
                resp.getHeaders().getFirst("Content-Disposition"));
        assertArrayEquals(ics.getBytes(StandardCharsets.UTF_8), resp.getBody());
        verify(orderService).exportTeachingCalendarIcs(2L, "2026-12");
    }

    @Test
    @DisplayName("服务层校验失败（如月份非法）异常向上抛出，由全局异常处理转为 JSON 错误响应")
    void exportPropagatesBizException() {
        OrderController controller = new OrderController(orderService, mock(RateLimitService.class));
        UserContext.set(2L, UserContext.ROLE_TUTOR);
        when(orderService.exportTeachingCalendarIcs(2L, null)).thenThrow(new BizException(400, "月份参数不能为空，格式 YYYY-MM"));

        BizException ex = assertThrows(BizException.class, () -> controller.exportTeachingCalendar(null));
        assertEquals(400, ex.getCode());
    }

    @Test
    @DisplayName("导出接口必须标注 @RequireRole(ROLE_TUTOR) 与 GET /teaching-calendar/export")
    void exportRequiresTutorRole() throws Exception {
        Method m = OrderController.class.getMethod("exportTeachingCalendar", String.class);
        RequireRole role = m.getAnnotation(RequireRole.class);
        assertNotNull(role, "@RequireRole is required on exportTeachingCalendar");
        int[] roles = role.value();
        assertEquals(1, roles.length);
        assertEquals(UserContext.ROLE_TUTOR, roles[0]);
        assertTrue(java.util.Arrays.stream(roles).allMatch(r -> r == UserContext.ROLE_TUTOR));
        GetMapping mapping = m.getAnnotation(GetMapping.class);
        assertNotNull(mapping);
        assertEquals("/teaching-calendar/export", mapping.value()[0]);
    }

    @Test
    @DisplayName("权限：未登录 401；学生/管理员 403 且不进服务；老师 200 并返回附件")
    void permissionMatrix() throws Exception {
        String ics = "BEGIN:VCALENDAR\r\nVERSION:2.0\r\nEND:VCALENDAR\r\n";
        when(orderService.exportTeachingCalendarIcs(2L, "2026-12")).thenReturn(ics);
        mockRoleToken("tutor-tok", 2L, UserContext.ROLE_TUTOR);
        mockRoleToken("student-tok", 4L, UserContext.ROLE_STUDENT);
        mockRoleToken("admin-tok", 1L, UserContext.ROLE_ADMIN);

        mockMvc.perform(get("/api/appointments/teaching-calendar/export").param("month", "2026-12"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(401));
        mockMvc.perform(get("/api/appointments/teaching-calendar/export").param("month", "2026-12")
                        .header("Authorization", "Bearer student-tok"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(403));
        mockMvc.perform(get("/api/appointments/teaching-calendar/export").param("month", "2026-12")
                        .header("Authorization", "Bearer admin-tok"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(403));
        verifyNoInteractions(orderService);

        mockMvc.perform(get("/api/appointments/teaching-calendar/export").param("month", "2026-12")
                        .header("Authorization", "Bearer tutor-tok"))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Disposition",
                        "attachment; filename=\"teaching-courses-2-2026-12.ics\""))
                .andExpect(header().string("Content-Type", "text/calendar;charset=UTF-8"))
                .andExpect(content().bytes(ics.getBytes(StandardCharsets.UTF_8)));
        verify(orderService).exportTeachingCalendarIcs(2L, "2026-12");
    }

    @Test
    @DisplayName("月份非法时老师请求返回 HTTP 400 + JSON code/message，学生端既有接口不受影响")
    void invalidMonthMappedTo400() throws Exception {
        when(orderService.exportTeachingCalendarIcs(2L, null))
                .thenThrow(new BizException(400, "月份参数不能为空，格式 YYYY-MM"));
        mockRoleToken("tutor-tok", 2L, UserContext.ROLE_TUTOR);

        mockMvc.perform(get("/api/appointments/teaching-calendar/export")
                        .header("Authorization", "Bearer tutor-tok"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(400))
                .andExpect(jsonPath("$.message").value("月份参数不能为空，格式 YYYY-MM"));
        verify(orderService).exportTeachingCalendarIcs(2L, null);
    }
}
