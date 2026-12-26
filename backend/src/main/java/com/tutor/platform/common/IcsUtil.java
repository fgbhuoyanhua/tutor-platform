package com.tutor.platform.common;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.format.ResolverStyle;
import java.util.List;

/**
 * iCalendar（RFC 5545）课程表生成工具：纯静态、无外部依赖。
 * 约定：所有时间按 Asia/Shanghai 解释后转 UTC（Z）输出；文本按 RFC 5545 转义；
 * 行结束符统一 CRLF，超过 75 字节的内容行按 UTF-8 字符边界折行。
 */
public final class IcsUtil {

    public static final ZoneId SHANGHAI = ZoneId.of("Asia/Shanghai");
    private static final DateTimeFormatter UTC_FMT = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'")
            .withZone(ZoneOffset.UTC);
    private static final DateTimeFormatter TIME_FMT = DateTimeFormatter.ofPattern("HH:mm")
            .withResolverStyle(ResolverStyle.STRICT);
    private static final int MAX_LINE_BYTES = 75;

    private IcsUtil() {
    }

    /** 一个 VEVENT 所需的最小字段集合 */
    public static final class Event {
        public final String uid;
        public final Instant start;
        public final Instant end;
        public final String summary;
        public final String description;

        public Event(String uid, Instant start, Instant end, String summary, String description) {
            this.uid = uid;
            this.start = start;
            this.end = end;
            this.summary = summary;
            this.description = description;
        }
    }

    /**
     * 解析日期 + 时间段（如 2026-12-26 + 09:00-11:00）为上海时区对应的起止 Instant。
     * 日期/时段缺失、格式非法、结束不晚于开始均返回 null（调用方跳过该条并记日志）。
     */
    public static Instant[] parseSlot(LocalDate date, String timeSlot) {
        if (date == null || timeSlot == null) {
            return null;
        }
        String[] parts = timeSlot.trim().split("-");
        if (parts.length != 2) {
            return null;
        }
        try {
            LocalTime start = LocalTime.parse(parts[0].trim(), TIME_FMT);
            LocalTime end = LocalTime.parse(parts[1].trim(), TIME_FMT);
            if (!end.isAfter(start)) {
                return null;
            }
            return new Instant[]{
                    date.atTime(start).atZone(SHANGHAI).toInstant(),
                    date.atTime(end).atZone(SHANGHAI).toInstant()
            };
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    /** RFC 5545 TEXT 转义：反斜杠、分号、逗号、换行（CRLF/CR/LF 统一转为字面量 \n） */
    public static String escapeText(String text) {
        if (text == null) {
            return "";
        }
        StringBuilder sb = new StringBuilder(text.length() + 8);
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            switch (c) {
                case '\\':
                    sb.append("\\\\");
                    break;
                case ';':
                    sb.append("\\;");
                    break;
                case ',':
                    sb.append("\\,");
                    break;
                case '\r':
                    if (i + 1 < text.length() && text.charAt(i + 1) == '\n') {
                        i++;
                    }
                    sb.append("\\n");
                    break;
                case '\n':
                    sb.append("\\n");
                    break;
                default:
                    sb.append(c);
                    break;
            }
        }
        return sb.toString();
    }

    /** 按 75 字节折行（续行以单个空格开头），不拆坏 UTF-8 多字节字符 */
    public static String foldLine(String line) {
        byte[] bytes = line.getBytes(StandardCharsets.UTF_8);
        if (bytes.length <= MAX_LINE_BYTES) {
            return line;
        }
        StringBuilder sb = new StringBuilder(line.length() + 8);
        int idx = 0;
        boolean first = true;
        while (idx < bytes.length) {
            int limit = first ? MAX_LINE_BYTES : MAX_LINE_BYTES - 1;
            int end = Math.min(bytes.length, idx + limit);
            while (end < bytes.length && (bytes[end] & 0xC0) == 0x80) {
                end--;
            }
            if (!first) {
                sb.append("\r\n ");
            }
            sb.append(new String(bytes, idx, end - idx, StandardCharsets.UTF_8));
            idx = end;
            first = false;
        }
        return sb.toString();
    }

    /** Instant 格式化为 UTC 时间（yyyyMMdd'T'HHmmss'Z'） */
    public static String formatUtc(Instant instant) {
        return UTC_FMT.format(instant);
    }

    /** 生成完整 VCALENDAR 文本（含 CRLF 行结束符）；events 为空时返回合法空日历 */
    public static String buildCalendar(List<Event> events, Instant dtstamp) {
        StringBuilder sb = new StringBuilder();
        appendLine(sb, "BEGIN:VCALENDAR");
        appendLine(sb, "VERSION:2.0");
        appendLine(sb, "PRODID:-//TutorPlatform//Course Calendar//CN");
        appendLine(sb, "CALSCALE:GREGORIAN");
        String stamp = formatUtc(dtstamp);
        for (Event e : events) {
            appendLine(sb, "BEGIN:VEVENT");
            appendLine(sb, "UID:" + e.uid);
            appendLine(sb, "DTSTAMP:" + stamp);
            appendLine(sb, "DTSTART:" + formatUtc(e.start));
            appendLine(sb, "DTEND:" + formatUtc(e.end));
            appendLine(sb, "SUMMARY:" + escapeText(e.summary));
            appendLine(sb, "DESCRIPTION:" + escapeText(e.description));
            appendLine(sb, "STATUS:CONFIRMED");
            appendLine(sb, "END:VEVENT");
        }
        appendLine(sb, "END:VCALENDAR");
        return sb.toString();
    }

    private static void appendLine(StringBuilder sb, String line) {
        sb.append(foldLine(line)).append("\r\n");
    }
}
