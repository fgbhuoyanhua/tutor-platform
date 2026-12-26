package com.tutor.platform.domain;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * 完成来源常量与 finishSourceText 纯方法分支测试（保持 next 六状态机不变）。
 */
class OrderFinishSourceDomainTest {

    @Test
    @DisplayName("完成来源常量值与中文映射全覆盖，null 与未知安全返回 null")
    void finishSourceConstantsAndText() {
        assertEquals("student", OrderDomain.FINISH_SOURCE_STUDENT);
        assertEquals("timeout", OrderDomain.FINISH_SOURCE_TIMEOUT);
        assertEquals("admin", OrderDomain.FINISH_SOURCE_ADMIN);

        assertEquals("学生确认", OrderDomain.finishSourceText(OrderDomain.FINISH_SOURCE_STUDENT));
        assertEquals("系统超时自动确认", OrderDomain.finishSourceText(OrderDomain.FINISH_SOURCE_TIMEOUT));
        assertEquals("管理员代确认", OrderDomain.finishSourceText(OrderDomain.FINISH_SOURCE_ADMIN));

        assertNull(OrderDomain.finishSourceText(null));
        assertNull(OrderDomain.finishSourceText("unknown-source"));
        assertNull(OrderDomain.finishSourceText(""));
    }

    @Test
    @DisplayName("六状态机 next 未新增非法路径：不存在 finish 之外的自动完成 action")
    void stateMachineUnchanged() {
        assertEquals(OrderDomain.TEACHING,
                OrderDomain.next(OrderDomain.CONFIRMED, OrderDomain.OP_TUTOR, "start"));
        assertEquals(OrderDomain.FINISHED,
                OrderDomain.next(OrderDomain.TEACHING, OrderDomain.OP_STUDENT, "finish"));
        assertEquals("未知操作：timeoutFinish", assertThrowsBiz("timeoutFinish").getMessage());
    }

    private com.tutor.platform.common.BizException assertThrowsBiz(String action) {
        try {
            OrderDomain.next(OrderDomain.TEACHING, OrderDomain.OP_STUDENT, action);
            throw new AssertionError("应抛出未知操作异常");
        } catch (com.tutor.platform.common.BizException e) {
            return e;
        }
    }
}
