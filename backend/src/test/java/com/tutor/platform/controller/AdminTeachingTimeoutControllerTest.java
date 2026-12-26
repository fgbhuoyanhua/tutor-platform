package com.tutor.platform.controller;

import com.tutor.platform.common.ApiResponse;
import com.tutor.platform.common.BizException;
import com.tutor.platform.common.GlobalExceptionHandler;
import com.tutor.platform.common.UserContext;
import com.tutor.platform.security.AdminLog;
import com.tutor.platform.security.JwtInterceptor;
import com.tutor.platform.security.JwtUtil;
import com.tutor.platform.security.RequireRole;
import com.tutor.platform.security.RoleInterceptor;
import com.tutor.platform.security.UserStatusCache;
import com.tutor.platform.service.TeachingTimeoutService;
import com.tutor.platform.vo.OrderVO;
import io.jsonwebtoken.Claims;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;

import java.lang.reflect.Method;
import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 管理员授课超时 Controller 测试：
 * 1) 通过 MockMvc 挂载<strong>真实的 JwtInterceptor + RoleInterceptor + GlobalExceptionHandler</strong>
 *    验证未登录 401、学生/老师 403、管理员 200 与业务异常状态码透传；
 * 2) 通过反射锁定路径、@RequireRole 与 @AdminLog 审计注解属性，避免重构误删审计。
 */
class AdminTeachingTimeoutControllerTest {

    private TeachingTimeoutService service;
    private JwtUtil jwtUtil;
    private UserStatusCache userStatusCache;
    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        service = mock(TeachingTimeoutService.class);
        jwtUtil = mock(JwtUtil.class);
        userStatusCache = mock(UserStatusCache.class);

        JwtInterceptor jwtInterceptor = new JwtInterceptor(jwtUtil, userStatusCache);
        RoleInterceptor roleInterceptor = new RoleInterceptor();

        mockMvc = MockMvcBuilders.standaloneSetup(new AdminTeachingTimeoutController(service))
                .setControllerAdvice(new GlobalExceptionHandler())
                .addInterceptors(jwtInterceptor, roleInterceptor)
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
    @DisplayName("未登录（无 Authorization）访问两个新接口 → HTTP 401 且业务 code=401，不进服务")
    void unauthenticatedReturns401() throws Exception {
        mockMvc.perform(get("/api/admin/orders/teaching-pending"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(401));

        mockMvc.perform(put("/api/admin/orders/10/teaching-finish"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(401));

        verifyNoInteractions(service);
    }

    @Test
    @DisplayName("学生(role=1)与老师(role=2)访问两个新接口 → HTTP 403，不进服务")
    void studentAndTutorForbidden403() throws Exception {
        mockRoleToken("student-tok", 4L, UserContext.ROLE_STUDENT);
        mockRoleToken("tutor-tok", 2L, UserContext.ROLE_TUTOR);

        for (String token : List.of("student-tok", "tutor-tok")) {
            mockMvc.perform(get("/api/admin/orders/teaching-pending").header("Authorization", "Bearer " + token))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.code").value(403));

            mockMvc.perform(put("/api/admin/orders/10/teaching-finish").header("Authorization", "Bearer " + token))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.code").value(403));
        }
        verifyNoInteractions(service);
    }

    @Test
    @DisplayName("管理员：teaching-pending 默认 limit=200 与自定义 limit 正确传递并序列化新字段")
    void adminTeachingPendingOk() throws Exception {
        mockRoleToken("admin-tok", 1L, UserContext.ROLE_ADMIN);
        OrderVO vo = OrderVO.builder()
                .id(10L).orderNo("20261226990009").status(2).statusName("授课中")
                .startTime(LocalDateTime.of(2026, 12, 18, 9, 0))
                .finishRemindCount(2).build();
        when(service.teachingPending(200)).thenReturn(List.of(vo));
        when(service.teachingPending(50)).thenReturn(List.of(vo));

        mockMvc.perform(get("/api/admin/orders/teaching-pending").header("Authorization", "Bearer admin-tok"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data[0].startTime").exists())
                .andExpect(jsonPath("$.data[0].finishRemindCount").value(2));
        verify(service).teachingPending(200);

        mockMvc.perform(get("/api/admin/orders/teaching-pending?limit=50")
                        .header("Authorization", "Bearer admin-tok"))
                .andExpect(status().isOk());
        verify(service).teachingPending(50);
    }

    @Test
    @DisplayName("管理员：teaching-finish 调用服务传 token 中的 adminId，返回 200")
    void adminFinishOkPassesAdminId() throws Exception {
        mockRoleToken("admin-tok", 1L, UserContext.ROLE_ADMIN);
        mockMvc.perform(put("/api/admin/orders/123/teaching-finish")
                        .header("Authorization", "Bearer admin-tok"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200));
        verify(service).finishTeachingByAdmin(123L, 1L);
    }

    @Test
    @DisplayName("管理员：服务抛 BizException(404/400) 时透传真实 HTTP 状态码与错误 message")
    void adminBizExceptionsMapped() throws Exception {
        mockRoleToken("admin-tok", 1L, UserContext.ROLE_ADMIN);
        doThrow(new BizException(404, "订单不存在")).when(service).finishTeachingByAdmin(404L, 1L);
        doThrow(new BizException(400, "该订单尚未达到管理员介入时限")).when(service).finishTeachingByAdmin(400L, 1L);

        mockMvc.perform(put("/api/admin/orders/404/teaching-finish")
                        .header("Authorization", "Bearer admin-tok"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("订单不存在"));

        mockMvc.perform(put("/api/admin/orders/400/teaching-finish")
                        .header("Authorization", "Bearer admin-tok"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("该订单尚未达到管理员介入时限"));
    }

    @Test
    @DisplayName("注解契约：路径、@RequireRole(ROLE_ADMIN)、@AdminLog 审计属性齐全")
    void annotationsContract() throws Exception {
        RequestMapping rm = AdminTeachingTimeoutController.class.getAnnotation(RequestMapping.class);
        assertNotNull(rm);
        assertArrayEquals(new String[]{"/api/admin/orders"}, rm.value());

        Method pending = AdminTeachingTimeoutController.class.getMethod("teachingPending", int.class);
        assertArrayEquals(new String[]{"/teaching-pending"}, pending.getAnnotation(GetMapping.class).value());
        assertArrayEquals(new int[]{UserContext.ROLE_ADMIN},
                pending.getAnnotation(RequireRole.class).value());

        Method finish = AdminTeachingTimeoutController.class.getMethod("finishTeaching", Long.class);
        assertArrayEquals(new String[]{"/{id}/teaching-finish"}, finish.getAnnotation(PutMapping.class).value());
        assertArrayEquals(new int[]{UserContext.ROLE_ADMIN},
                finish.getAnnotation(RequireRole.class).value());
        AdminLog log = finish.getAnnotation(AdminLog.class);
        assertNotNull(log);
        assertEquals("授课超时-代确认完成", log.action());
        assertEquals("appointment", log.targetType());
        assertEquals("#id", log.target());
        assertTrue(log.detail().contains("#id"));
    }

    @Test
    @DisplayName("Controller 直接调用冒烟：包装 ApiResponse code=200")
    void directControllerSmoke() {
        TeachingTimeoutService s = mock(TeachingTimeoutService.class);
        when(s.teachingPending(200)).thenReturn(List.of());
        AdminTeachingTimeoutController c = new AdminTeachingTimeoutController(s);
        assertEquals(200, c.teachingPending(200).getCode());
        UserContext.set(1L, UserContext.ROLE_ADMIN);
        ApiResponse<Void> r = c.finishTeaching(5L);
        assertEquals(200, r.getCode());
        verify(s).teachingPending(200);
        verify(s).finishTeachingByAdmin(5L, 1L);
        verify(s, never()).scanOnce(any());
    }
}
