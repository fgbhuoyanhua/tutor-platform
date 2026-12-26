package com.tutor.platform.domain;

import com.tutor.platform.common.BizException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

class OrderDomainGapTest {

    @Test
    @DisplayName("OrderDomain：拒绝/取消的越权与状态非法分支返回明确错误")
    void rejectAndCancelIllegalBranches() {
        BizException rejectByStudent = assertThrows(BizException.class,
                () -> OrderDomain.next(OrderDomain.PENDING, OrderDomain.OP_STUDENT, "reject"));
        assertEquals(403, rejectByStudent.getCode());
        assertEquals("仅老师可拒绝预约", rejectByStudent.getMessage());

        BizException rejectWrongStatus = assertThrows(BizException.class,
                () -> OrderDomain.next(OrderDomain.CONFIRMED, OrderDomain.OP_TUTOR, "reject"));
        assertEquals(400, rejectWrongStatus.getCode());
        assertEquals("订单当前状态不可拒绝", rejectWrongStatus.getMessage());

        BizException cancelWrongStatus = assertThrows(BizException.class,
                () -> OrderDomain.next(OrderDomain.CONFIRMED, OrderDomain.OP_STUDENT, "cancel"));
        assertEquals(400, cancelWrongStatus.getCode());
        assertEquals("仅待确认状态可取消", cancelWrongStatus.getMessage());
    }

    @Test
    @DisplayName("OrderDomain：取消来源文案覆盖 student/timeout/admin/未知/null")
    void cancelReasonTextAllBranches() {
        assertNull(OrderDomain.cancelReasonText(null));
        assertEquals("学生取消", OrderDomain.cancelReasonText(OrderDomain.CANCEL_STUDENT));
        assertEquals("系统超时自动关闭", OrderDomain.cancelReasonText(OrderDomain.CANCEL_TIMEOUT));
        assertEquals("管理员代取消", OrderDomain.cancelReasonText(OrderDomain.CANCEL_ADMIN));
        assertEquals("其他原因", OrderDomain.cancelReasonText("other"));
    }
}