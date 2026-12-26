package com.tutor.platform.controller;

import com.tutor.platform.common.BizException;
import com.tutor.platform.common.RateLimitService;
import com.tutor.platform.common.UserContext;
import com.tutor.platform.security.RequireRole;
import com.tutor.platform.service.OrderService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.ResponseEntity;

import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 学生课程表导出接口：响应头/文件名/UTF-8 字节，以及 @RequireRole(ROLE_STUDENT) 权限约束。
 */
class OrderCalendarExportControllerTest {

    @AfterEach
    void clear() {
        UserContext.clear();
    }

    @Test
    @DisplayName("导出接口返回 text/calendar 附件、courses-{uid}-{month}.ics 文件名与 UTF-8 正文")
    void exportReturnsCalendarAttachment() {
        OrderService orderService = mock(OrderService.class);
        OrderController controller = new OrderController(orderService, mock(RateLimitService.class));
        UserContext.set(4L, UserContext.ROLE_STUDENT);
        String ics = "BEGIN:VCALENDAR\r\nVERSION:2.0\r\nEND:VCALENDAR\r\n";
        when(orderService.exportCalendarIcs(4L, "2026-12")).thenReturn(ics);

        ResponseEntity<byte[]> resp = controller.exportCalendar("2026-12");

        assertEquals(200, resp.getStatusCode().value());
        assertEquals("text/calendar;charset=UTF-8", resp.getHeaders().getContentType().toString());
        assertEquals("attachment; filename=\"courses-4-2026-12.ics\"",
                resp.getHeaders().getFirst("Content-Disposition"));
        assertArrayEquals(ics.getBytes(StandardCharsets.UTF_8), resp.getBody());
        verify(orderService).exportCalendarIcs(4L, "2026-12");
    }

    @Test
    @DisplayName("服务层校验失败（如月份非法）异常向上抛出，由全局异常处理转为 JSON 错误响应")
    void exportPropagatesBizException() {
        OrderService orderService = mock(OrderService.class);
        OrderController controller = new OrderController(orderService, mock(RateLimitService.class));
        UserContext.set(4L, UserContext.ROLE_STUDENT);
        when(orderService.exportCalendarIcs(4L, null)).thenThrow(new BizException(400, "月份参数不能为空，格式 YYYY-MM"));

        BizException ex = assertThrows(BizException.class, () -> controller.exportCalendar(null));
        assertEquals(400, ex.getCode());
    }

    @Test
    @DisplayName("导出接口必须标注 @RequireRole(ROLE_STUDENT)，防止老师/管理员/匿名访问导出他人课表")
    void exportRequiresStudentRole() throws Exception {
        Method m = OrderController.class.getMethod("exportCalendar", String.class);
        RequireRole role = m.getAnnotation(RequireRole.class);
        assertNotNull(role, "@RequireRole is required on exportCalendar");
        int[] roles = role.value();
        assertEquals(1, roles.length);
        assertEquals(UserContext.ROLE_STUDENT, roles[0]);
        assertTrue(Arrays.stream(roles).allMatch(r -> r == UserContext.ROLE_STUDENT));
    }
}
