package com.tutor.platform.controller;

import com.tutor.platform.common.BizException;
import com.tutor.platform.common.GlobalExceptionHandler;
import com.tutor.platform.common.UserContext;
import com.tutor.platform.dto.TutorAvailabilityBatchExceptionDTO;
import com.tutor.platform.dto.TutorAvailabilityExceptionDTO;
import com.tutor.platform.dto.TutorAvailabilitySaveDTO;
import com.tutor.platform.security.JwtInterceptor;
import com.tutor.platform.security.JwtUtil;
import com.tutor.platform.security.RequireRole;
import com.tutor.platform.security.RoleInterceptor;
import com.tutor.platform.security.UserStatusCache;
import com.tutor.platform.service.TutorAvailabilityService;
import com.tutor.platform.vo.TutorAvailabilityVO;
import com.tutor.platform.vo.TutorSlotVO;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import io.jsonwebtoken.Claims;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;

import java.lang.reflect.Method;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 教师可授课时间（一期）Controller 权限/路径/委托测试：
 * 挂载真实 JwtInterceptor + RoleInterceptor + GlobalExceptionHandler，
 * 覆盖未登录 401（publicGet 已排除 availability）、学生/管理员 403、老师 200、公开 slots 无 token 200。
 */
class TutorAvailabilityControllerTest {

    private TutorAvailabilityService service;
    private JwtUtil jwtUtil;
    private UserStatusCache userStatusCache;
    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        service = mock(TutorAvailabilityService.class);
        jwtUtil = mock(JwtUtil.class);
        userStatusCache = mock(UserStatusCache.class);
        ObjectMapper objectMapper = new ObjectMapper();
        objectMapper.findAndRegisterModules();
        objectMapper.disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);
        mockMvc = MockMvcBuilders.standaloneSetup(new TutorAvailabilityController(service))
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

    private TutorAvailabilityVO emptyVO() {
        return TutorAvailabilityVO.builder()
                .templateConfigured(false)
                .rules(Collections.emptyList())
                .exceptions(Collections.emptyList())
                .upcomingActiveOrders(Collections.emptyList())
                .build();
    }

    @Test
    @DisplayName("未登录访问 4 个私有接口 → HTTP 401 且 code=401，不进服务（GET availability 不再被公开放行）")
    void unauthenticatedPrivateEndpoints401() throws Exception {
        mockMvc.perform(get("/api/tutors/availability"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(401));
        mockMvc.perform(put("/api/tutors/availability").contentType(MediaType.APPLICATION_JSON).content("{\"rules\":[]}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(401));
        mockMvc.perform(put("/api/tutors/availability/exceptions").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(401));
        mockMvc.perform(delete("/api/tutors/availability/exceptions").param("date", "2027-01-05").param("timeSlot", "09:00-11:00"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(401));
        mockMvc.perform(put("/api/tutors/availability/exceptions/batch").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(401));
        mockMvc.perform(delete("/api/tutors/availability/exceptions/expired"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(401));
        verifyNoInteractions(service);
    }

    @Test
    @DisplayName("学生(role=1)与管理员(role=3)访问私有接口 → HTTP 403，不进服务")
    void studentAndAdminForbidden403() throws Exception {
        mockRoleToken("student-tok", 4L, UserContext.ROLE_STUDENT);
        mockRoleToken("admin-tok", 1L, UserContext.ROLE_ADMIN);

        for (String token : Arrays.asList("student-tok", "admin-tok")) {
            mockMvc.perform(get("/api/tutors/availability").header("Authorization", "Bearer " + token))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.code").value(403));
            mockMvc.perform(put("/api/tutors/availability").header("Authorization", "Bearer " + token)
                            .contentType(MediaType.APPLICATION_JSON).content("{\"rules\":[]}"))
                    .andExpect(status().isForbidden());
            mockMvc.perform(put("/api/tutors/availability/exceptions").header("Authorization", "Bearer " + token)
                            .contentType(MediaType.APPLICATION_JSON).content("{}"))
                    .andExpect(status().isForbidden());
            mockMvc.perform(delete("/api/tutors/availability/exceptions").header("Authorization", "Bearer " + token)
                            .param("date", "2027-01-05").param("timeSlot", "09:00-11:00"))
                    .andExpect(status().isForbidden());
            mockMvc.perform(put("/api/tutors/availability/exceptions/batch").header("Authorization", "Bearer " + token)
                            .contentType(MediaType.APPLICATION_JSON).content("{}"))
                    .andExpect(status().isForbidden());
            mockMvc.perform(delete("/api/tutors/availability/exceptions/expired").header("Authorization", "Bearer " + token))
                    .andExpect(status().isForbidden());
        }
        verifyNoInteractions(service);
    }

    @Test
    @DisplayName("老师访问 4 个私有接口 → HTTP 200 且均以当前登录 uid 委托服务")
    void tutorEndpointsDelegateWithCurrentUid() throws Exception {
        mockRoleToken("tutor-tok", 2L, UserContext.ROLE_TUTOR);
        TutorAvailabilityVO vo = emptyVO();
        when(service.getMyAvailability(2L)).thenReturn(vo);
        when(service.saveMyAvailability(eq(2L), any(TutorAvailabilitySaveDTO.class))).thenReturn(vo);
        when(service.saveException(eq(2L), any(TutorAvailabilityExceptionDTO.class))).thenReturn(vo);
        when(service.saveExceptionBatch(eq(2L), any(TutorAvailabilityBatchExceptionDTO.class))).thenReturn(vo);
        when(service.deleteException(2L, "2027-01-05", "09:00-11:00")).thenReturn(vo);
        when(service.cleanupExpiredExceptions(2L)).thenReturn(4);

        mockMvc.perform(get("/api/tutors/availability").header("Authorization", "Bearer tutor-tok"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.templateConfigured").value(false));
        mockMvc.perform(put("/api/tutors/availability").header("Authorization", "Bearer tutor-tok")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"rules\":[]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200));
        mockMvc.perform(put("/api/tutors/availability/exceptions").header("Authorization", "Bearer tutor-tok")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"date\":\"2027-01-05\",\"timeSlot\":\"09:00-11:00\",\"available\":false,\"note\":\"出差\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200));
        mockMvc.perform(delete("/api/tutors/availability/exceptions").header("Authorization", "Bearer tutor-tok")
                        .param("date", "2027-01-05").param("timeSlot", "09:00-11:00"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200));
        mockMvc.perform(put("/api/tutors/availability/exceptions/batch").header("Authorization", "Bearer tutor-tok")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"startDate\":\"2027-01-05\",\"endDate\":\"2027-01-06\",\"available\":false}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200));
        mockMvc.perform(delete("/api/tutors/availability/exceptions/expired").header("Authorization", "Bearer tutor-tok"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data").value(4));

        verify(service).getMyAvailability(2L);
        verify(service).saveMyAvailability(eq(2L), any(TutorAvailabilitySaveDTO.class));
        verify(service).saveException(eq(2L), any(TutorAvailabilityExceptionDTO.class));
        verify(service).saveExceptionBatch(eq(2L), any(TutorAvailabilityBatchExceptionDTO.class));
        verify(service).deleteException(2L, "2027-01-05", "09:00-11:00");
        verify(service).cleanupExpiredExceptions(2L);
        assertNull(UserContext.getUid());
    }

    @Test
    @DisplayName("公开接口 available-slots：未登录/学生 token 均可 GET 200，不解析 token，不泄露写权限")
    void publicAvailableSlotsAccessibleWithoutToken() throws Exception {
        TutorSlotVO slot = TutorSlotVO.builder()
                .date(LocalDate.of(2027, 1, 5)).timeSlot("09:00-11:00").available(true).build();
        when(service.getAvailableSlots(2L, "2027-01-05", "2027-01-05")).thenReturn(List.of(slot));

        mockMvc.perform(get("/api/tutors/2/available-slots")
                        .param("startDate", "2027-01-05").param("endDate", "2027-01-05"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data[0].date").value("2027-01-05"))
                .andExpect(jsonPath("$.data[0].timeSlot").value("09:00-11:00"))
                .andExpect(jsonPath("$.data[0].available").value(true));

        verify(service).getAvailableSlots(2L, "2027-01-05", "2027-01-05");
        verifyNoInteractions(jwtUtil, userStatusCache);
    }

    @Test
    @DisplayName("业务异常透传：私有/公开接口的 400 与 404 由全局异常处理器返回对应 code/message")
    void businessExceptionsMapped() throws Exception {
        mockRoleToken("tutor-tok", 2L, UserContext.ROLE_TUTOR);
        when(service.getMyAvailability(2L)).thenThrow(new BizException(400, "测试参数错误"));
        when(service.getAvailableSlots(99L, "2027-01-05", "2027-01-05"))
                .thenThrow(new BizException(404, "老师不存在或不是老师账号"));

        mockMvc.perform(get("/api/tutors/availability").header("Authorization", "Bearer tutor-tok"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(400))
                .andExpect(jsonPath("$.message").value("测试参数错误"));
        mockMvc.perform(get("/api/tutors/99/available-slots")
                        .param("startDate", "2027-01-05").param("endDate", "2027-01-05"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value(404))
                .andExpect(jsonPath("$.message").value("老师不存在或不是老师账号"));
    }

    @Test
    @DisplayName("契约反射校验：类/方法路径、@RequireRole 仅标注私有接口、公开 slots 无权限注解")
    void contractAnnotationsLocked() throws Exception {
        assertEquals("/api/tutors", TutorAvailabilityController.class.getAnnotation(RequestMapping.class).value()[0]);

        assertPrivate(TutorAvailabilityController.class.getMethod("getMyAvailability"),
                GetMapping.class, "/availability");
        assertPrivate(TutorAvailabilityController.class.getMethod("saveMyAvailability", TutorAvailabilitySaveDTO.class),
                PutMapping.class, "/availability");
        assertPrivate(TutorAvailabilityController.class.getMethod("saveException", TutorAvailabilityExceptionDTO.class),
                PutMapping.class, "/availability/exceptions");
        assertPrivate(TutorAvailabilityController.class.getMethod("deleteException", String.class, String.class),
                DeleteMapping.class, "/availability/exceptions");
        assertPrivate(TutorAvailabilityController.class.getMethod("saveExceptionBatch", TutorAvailabilityBatchExceptionDTO.class),
                PutMapping.class, "/availability/exceptions/batch");
        assertPrivate(TutorAvailabilityController.class.getMethod("cleanupExpiredExceptions"),
                DeleteMapping.class, "/availability/exceptions/expired");

        Method slots = TutorAvailabilityController.class.getMethod("getAvailableSlots", Long.class, String.class, String.class);
        assertNotNull(slots.getAnnotation(GetMapping.class));
        assertEquals("/{tutorUserId}/available-slots", slots.getAnnotation(GetMapping.class).value()[0]);
        assertNull(slots.getAnnotation(RequireRole.class), "公开查询不能标注 @RequireRole");
    }

    private void assertPrivate(Method method, Class<? extends java.lang.annotation.Annotation> mappingType, String path) {
        RequireRole role = method.getAnnotation(RequireRole.class);
        assertNotNull(role, method.getName() + " 必须标注 @RequireRole");
        assertEquals(List.of(UserContext.ROLE_TUTOR), Arrays.stream(role.value()).boxed().toList());
        try {
            java.lang.annotation.Annotation mapping = method.getAnnotation(mappingType);
            assertNotNull(mapping);
            String[] value = (String[]) mappingType.getMethod("value").invoke(mapping);
            assertEquals(path, value[0]);
        } catch (Exception e) {
            throw new AssertionError(e);
        }
    }
}
