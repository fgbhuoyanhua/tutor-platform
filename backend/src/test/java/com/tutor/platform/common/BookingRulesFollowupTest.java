package com.tutor.platform.common;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 预约统一规则：中午休息的两小时一档四时段 + 30 天预约上限 */
class BookingRulesFollowupTest {

    @Test
    @DisplayName("时段仅四档：09-11、13-15、16-18、19-21，中午 11-13 与 15-16 留空")
    void fixedFourSlots() {
        assertEquals(java.util.List.of("09:00-11:00", "13:00-15:00", "16:00-18:00", "19:00-21:00"),
                BookingRules.TIME_SLOTS);
        for (String s : BookingRules.TIME_SLOTS) {
            assertTrue(BookingRules.isValidSlot(s));
        }
        assertFalse(BookingRules.isValidSlot("11:00-13:00"));
        assertFalse(BookingRules.isValidSlot("08:00-10:00"));
        assertFalse(BookingRules.isValidSlot("15:00-17:00"));
        assertFalse(BookingRules.isValidSlot("14:00-16:00"));
        assertFalse(BookingRules.isValidSlot(null));
    }

    @Test
    @DisplayName("非法时段给出白名单提示，空值提示请选择")
    void invalidSlotMessage() {
        BizException empty = assertThrows(BizException.class, () -> BookingRules.requireValidSlot(" "));
        assertEquals(400, empty.getCode());
        BizException bad = assertThrows(BizException.class, () -> BookingRules.requireValidSlot("07:00-09:00"));
        assertTrue(bad.getMessage().contains("仅支持"));
    }

    @Test
    @DisplayName("30 天预约上限：今天与 +30 天允许，昨天与 +31 天拒绝")
    void advanceLimit30Days() {
        LocalDate today = BookingRules.today();
        assertEquals(today, BookingRules.requireValidDate(today));
        assertEquals(today.plusDays(30), BookingRules.requireValidDate(today.plusDays(30)));

        BizException past = assertThrows(BizException.class,
                () -> BookingRules.requireValidDate(today.minusDays(1)));
        assertEquals(400, past.getCode());
        assertTrue(past.getMessage().contains("不能早于今天"));

        BizException tooFar = assertThrows(BizException.class,
                () -> BookingRules.requireValidDate(today.plusDays(31)));
        assertEquals(400, tooFar.getCode());
        assertTrue(tooFar.getMessage().contains("30 天内"),
                "超过 30 天明确提示上限，不再出现 2027 年可预约的脏数据");
    }
}