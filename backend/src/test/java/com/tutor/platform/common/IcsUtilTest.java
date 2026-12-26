package com.tutor.platform.common;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * iCalendar 工具纯单测：时区换算、转义、折行、空日历与稳定 UID。
 */
class IcsUtilTest {

    @Test
    @DisplayName("parseSlot：上海时区 09:30-11:15 正确转 UTC（含跨小时）")
    void parseSlotConvertsShanghaiToUtc() {
        Instant[] range = IcsUtil.parseSlot(LocalDate.of(2026, 12, 26), "09:30-11:15");
        assertNotNull(range);
        assertEquals(Instant.parse("2026-12-26T01:30:00Z"), range[0]);
        assertEquals(Instant.parse("2026-12-26T03:15:00Z"), range[1]);
        assertEquals("20261226T013000Z", IcsUtil.formatUtc(range[0]));
        assertEquals("20261226T031500Z", IcsUtil.formatUtc(range[1]));
    }

    @Test
    @DisplayName("parseSlot：单日 00:00-23:59 起止跨 UTC 日界且时间正确")
    void parseSlotFullDayCrossesUtcDateBoundary() {
        Instant[] range = IcsUtil.parseSlot(LocalDate.of(2026, 12, 26), "00:00-23:59");
        assertNotNull(range);
        assertEquals("20261225T160000Z", IcsUtil.formatUtc(range[0]));
        assertEquals("20261226T155900Z", IcsUtil.formatUtc(range[1]));
    }

    @Test
    @DisplayName("parseSlot：空值/缺横线/多横线/非法时间/非两位小时/结束不晚于开始均返回 null")
    void parseSlotRejectsInvalidInputs() {
        LocalDate day = LocalDate.of(2026, 12, 26);
        assertNull(IcsUtil.parseSlot(null, "09:00-11:00"));
        assertNull(IcsUtil.parseSlot(day, null));
        assertNull(IcsUtil.parseSlot(day, ""));
        assertNull(IcsUtil.parseSlot(day, "09:00"));
        assertNull(IcsUtil.parseSlot(day, "09:00-11:00-13:00"));
        assertNull(IcsUtil.parseSlot(day, "abc-def"));
        assertNull(IcsUtil.parseSlot(day, "9:00-11:00"));
        assertNull(IcsUtil.parseSlot(day, "11:00-09:00"));
        assertNull(IcsUtil.parseSlot(day, "09:00-09:00"));
    }

    @Test
    @DisplayName("escapeText：反斜杠/分号/逗号/CRLF/CR/LF 按 RFC 5545 转义，null 安全")
    void escapeTextEscapesSpecialChars() {
        assertEquals("", IcsUtil.escapeText(null));
        assertEquals("数学 · 王老师", IcsUtil.escapeText("数学 · 王老师"));
        assertEquals("a\\\\b\\;c\\,d\\ne\\nf\\ng", IcsUtil.escapeText("a\\b;c,d\ne\r\nf\rg"));
    }

    @Test
    @DisplayName("foldLine：短行不变；超 75 字节的 ASCII 行按 75 字节折行并以空格续行")
    void foldLineFoldsAsciiAt75Bytes() {
        assertEquals("SHORT", IcsUtil.foldLine("SHORT"));
        String line = "A".repeat(80);
        String folded = IcsUtil.foldLine(line);
        assertEquals("A".repeat(75) + "\r\n " + "A".repeat(5), folded);
        assertEquals(line, folded.replace("\r\n ", ""));
    }

    @Test
    @DisplayName("foldLine：长中文行按 UTF-8 字符边界折行，不拆坏汉字且每行不超过 75 字节")
    void foldLineKeepsUtf8Boundaries() {
        String line = "SUMMARY:" + "数".repeat(40);
        String folded = IcsUtil.foldLine(line);
        String[] lines = folded.split("\r\n", -1);
        assertTrue(lines.length > 1);
        for (String l : lines) {
            assertTrue(l.getBytes(StandardCharsets.UTF_8).length <= 75, "line too long: " + l);
            assertFalse(l.contains("\uFFFD"), "broken utf8 char");
        }
        assertTrue(lines[1].startsWith(" "));
        assertEquals(line, folded.replace("\r\n ", ""));
    }

    @Test
    @DisplayName("buildCalendar：无事件时返回合法空日历（无 VEVENT、全 CRLF、固定头字段）")
    void buildEmptyCalendar() {
        String ics = IcsUtil.buildCalendar(List.of(), Instant.parse("2026-12-26T12:00:00Z"));
        String expected = "BEGIN:VCALENDAR\r\n"
                + "VERSION:2.0\r\n"
                + "PRODID:-//TutorPlatform//Course Calendar//CN\r\n"
                + "CALSCALE:GREGORIAN\r\n"
                + "END:VCALENDAR\r\n";
        assertEquals(expected, ics);
        assertFalse(ics.contains("VEVENT"));
        assertCrlfOnly(ics);
    }

    @Test
    @DisplayName("buildCalendar：事件字段完整、文本转义、CRLF 换行、UID/DTSTAMP/时间正确")
    void buildCalendarWithEvent() {
        IcsUtil.Event e = new IcsUtil.Event(
                "tutor-order-88@tutor-platform",
                Instant.parse("2026-12-26T01:00:00Z"),
                Instant.parse("2026-12-26T03:00:00Z"),
                "家教课程：数学,进阶;A\\B",
                "订单号：NO-1\n状态：已完成\n时间：2026-12-26 09:00-11:00\n金额：¥100.00");
        String ics = IcsUtil.buildCalendar(List.of(e), Instant.parse("2026-12-26T12:00:00Z"));

        assertTrue(ics.startsWith("BEGIN:VCALENDAR\r\nVERSION:2.0\r\n"));
        assertTrue(ics.endsWith("END:VEVENT\r\nEND:VCALENDAR\r\n"));
        assertTrue(ics.contains("BEGIN:VEVENT\r\n"));
        assertTrue(ics.contains("UID:tutor-order-88@tutor-platform\r\n"));
        assertTrue(ics.contains("DTSTAMP:20261226T120000Z\r\n"));
        assertTrue(ics.contains("DTSTART:20261226T010000Z\r\n"));
        assertTrue(ics.contains("DTEND:20261226T030000Z\r\n"));
        String unfolded = ics.replace("\r\n ", "");
        assertTrue(unfolded.contains("SUMMARY:家教课程：数学\\,进阶\\;A\\\\B\r\n"));
        assertTrue(unfolded.contains("DESCRIPTION:订单号：NO-1\\n状态：已完成\\n时间：2026-12-26 09:00-11:00\\n金额：¥100.00\r\n"));
        assertTrue(ics.contains("STATUS:CONFIRMED\r\n"));
        assertEquals(1, countOccurrences(ics, "BEGIN:VEVENT\r\n"));
        assertEquals(1, countOccurrences(ics, "END:VEVENT\r\n"));
        assertCrlfOnly(ics);
    }

    @Test
    @DisplayName("buildCalendar：长 SUMMARY 自动折行，展开后内容完整且每行≤75字节")
    void buildCalendarFoldsLongLines() {
        String summary = "家教课程：" + "数学".repeat(30) + " · 王老师";
        IcsUtil.Event e = new IcsUtil.Event("tutor-order-1@tutor-platform",
                Instant.parse("2026-12-26T01:00:00Z"),
                Instant.parse("2026-12-26T03:00:00Z"),
                summary, "描述");
        String ics = IcsUtil.buildCalendar(List.of(e), Instant.parse("2026-12-26T12:00:00Z"));
        assertCrlfOnly(ics);
        for (String physical : ics.split("\r\n")) {
            assertTrue(physical.getBytes(StandardCharsets.UTF_8).length <= 75, "too long: " + physical);
        }
        String unfolded = ics.replace("\r\n ", "");
        assertTrue(unfolded.contains("SUMMARY:" + summary + "\r\n"));
    }

    private void assertCrlfOnly(String ics) {
        assertTrue(ics.endsWith("\r\n"));
        for (int i = 0; i < ics.length(); i++) {
            if (ics.charAt(i) == '\n') {
                assertTrue(i > 0 && ics.charAt(i - 1) == '\r', "bare LF at " + i);
            }
            if (ics.charAt(i) == '\r') {
                assertTrue(i + 1 < ics.length() && ics.charAt(i + 1) == '\n', "bare CR at " + i);
            }
        }
    }

    private int countOccurrences(String text, String sub) {
        int count = 0;
        int idx = 0;
        while ((idx = text.indexOf(sub, idx)) >= 0) {
            count++;
            idx += sub.length();
        }
        return count;
    }
}
