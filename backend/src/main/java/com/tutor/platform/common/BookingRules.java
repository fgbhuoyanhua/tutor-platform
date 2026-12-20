package com.tutor.platform.common;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * 预约统一业务规则：固定四档时段 + 30 天预约上限。
 */
public final class BookingRules {

    public static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");
    public static final int MAX_ADVANCE_DAYS = 30;

    public static final List<String> TIME_SLOTS = Collections.unmodifiableList(Arrays.asList(
            "09:00-11:00",
            "13:00-15:00",
            "16:00-18:00",
            "19:00-21:00"
    ));

    private BookingRules() {
    }

    public static LocalDate today() {
        return LocalDate.now(ZONE);
    }

    public static boolean isValidSlot(String slot) {
        return slot != null && TIME_SLOTS.contains(slot.trim());
    }

    /** 校验时段白名单，不合法抛 400 */
    public static String requireValidSlot(String slot) {
        if (slot == null || slot.trim().isEmpty()) {
            throw new BizException(400, "请选择时间段");
        }
        String s = slot.trim();
        if (!TIME_SLOTS.contains(s)) {
            throw new BizException(400, "时间段不合法，仅支持：" + String.join("、", TIME_SLOTS));
        }
        return s;
    }

    /** 校验预约日期：今天 <= date <= 今天+30 天（含两端，Asia/Shanghai） */
    public static LocalDate requireValidDate(LocalDate date) {
        if (date == null) {
            throw new BizException(400, "预约日期不能为空");
        }
        LocalDate today = today();
        if (date.isBefore(today)) {
            throw new BizException(400, "预约日期不能早于今天");
        }
        LocalDate max = today.plusDays(MAX_ADVANCE_DAYS);
        if (date.isAfter(max)) {
            throw new BizException(400, "仅支持预约今天起 " + MAX_ADVANCE_DAYS + " 天内的课程（最晚 " + max + "）");
        }
        return date;
    }
}