package com.tutor.platform.common;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.tutor.platform.config.RateLimitProperties;
import jakarta.servlet.FilterChain;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import org.slf4j.MDC;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.validation.BindingResult;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class CommonGapTest {

    @AfterEach
    void clearMdc() {
        MDC.clear();
    }

    @Test
    @DisplayName("BookingRules：null 时段与 null 日期分别给出明确 400 提示")
    void bookingRulesRejectNullSlotAndDate() {
        BizException slot = assertThrows(BizException.class, () -> BookingRules.requireValidSlot(null));
        assertEquals(400, slot.getCode());
        assertEquals("请选择时间段", slot.getMessage());

        BizException date = assertThrows(BizException.class, () -> BookingRules.requireValidDate(null));
        assertEquals(400, date.getCode());
        assertEquals("预约日期不能为空", date.getMessage());

        assertTrue(BookingRules.isValidSlot(" 09:00-11:00 "));
        LocalDate today = BookingRules.today();
        assertEquals(today, BookingRules.requireValidDate(today));
    }

    @Test
    @DisplayName("BatchLoader：批量查询返回 null/空、结果含 null 行、id 为空时安全跳过")
    void batchLoaderNullRowsAndNullIdsAreSkipped() {
        AtomicInteger calls = new AtomicInteger();
        assertTrue(BatchLoader.<Integer, Row>load(List.of(1, 2), ids -> {
            calls.incrementAndGet();
            return null;
        }, Row::id).isEmpty());
        assertTrue(BatchLoader.<Integer, Row>load(List.of(1, 2), ids -> {
            calls.incrementAndGet();
            return List.of();
        }, Row::id).isEmpty());
        assertEquals(2, calls.get());

        Row valid = new Row(7);
        Row noId = new Row(null);
        List<Row> rows = new java.util.ArrayList<>();
        rows.add(null);
        rows.add(noId);
        rows.add(valid);
        var result = BatchLoader.load(List.of(7, 7, 8), ids -> rows, Row::id);
        assertEquals(1, result.size());
        assertEquals(valid, result.get(7));
        assertFalse(result.containsKey(null));
    }

    @Test
    @DisplayName("SecurityAnswerUtil：null/空白规范化与空白编码不匹配")
    void securityAnswerUtilNormalizesNullAndBlank() {
        assertEquals("", SecurityAnswerUtil.normalize(null));
        assertEquals("实验小学", SecurityAnswerUtil.normalize("  实验小学  "));
        assertEquals("abc", SecurityAnswerUtil.normalize(" AbC "));
        assertFalse(SecurityAnswerUtil.matches("实验小学", null));
        assertFalse(SecurityAnswerUtil.matches("实验小学", "   "));
        String encoded = SecurityAnswerUtil.encode("  实验小学 ");
        assertTrue(SecurityAnswerUtil.matches("实验小学", encoded));
        assertFalse(SecurityAnswerUtil.matches("实验中学", encoded));
    }

    @Test
    @DisplayName("FailLimiter：Redis 正常计数/首次 TTL/空计数，以及本地锁过期与异常降级")
    @SuppressWarnings("unchecked")
    void failLimiterRedisAndExpiredLocalBranches() {
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        ValueOperations<String, String> ops = mock(ValueOperations.class);
        when(redis.opsForValue()).thenReturn(ops);
        when(ops.increment("k:first")).thenReturn(1L);
        when(ops.increment("k:next")).thenReturn(2L);
        when(ops.increment("k:null")).thenReturn(null);

        FailLimiter limiter = new FailLimiter(redis);
        assertEquals(1, limiter.recordFail("k:first", 5, 3));
        verify(redis).expire("k:first", 3, TimeUnit.MINUTES);

        assertEquals(2, limiter.recordFail("k:next", 5, 3));
        verify(redis, never()).expire(eq("k:next"), anyLong(), any(TimeUnit.class));

        assertEquals(1, limiter.recordFail("k:null", 5, 3));

        when(ops.get("k:status")).thenReturn(null);
        assertFalse(limiter.isLocked("k:status", 5));
        when(ops.get("k:status")).thenReturn("5");
        assertTrue(limiter.isLocked("k:status", 5));
        when(ops.get("k:status")).thenReturn("4");
        assertFalse(limiter.isLocked("k:status", 5));
        when(ops.get("k:status")).thenReturn("not-a-number");
        assertFalse(limiter.isLocked("k:status", 5));

        limiter.clear("k:clear");
        verify(redis).delete("k:clear");

        StringRedisTemplate down = mock(StringRedisTemplate.class);
        when(down.opsForValue()).thenThrow(new RuntimeException("down"));
        FailLimiter localLimiter = new FailLimiter(down);
        assertEquals(1, localLimiter.recordFail("expired", 1, -1));
        assertFalse(localLimiter.isLocked("expired", 1), "过期本地锁应被清理并返回未锁定");
        assertFalse(localLimiter.isLocked("missing", 1));
    }

    @Test
    @DisplayName("RateLimitService：登录配置为空跳过；非法规则/空窗口/空阈值直接放行")
    void rateLimitSkipsMissingLoginAndInvalidRules() {
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        HttpServletRequest request = mock(HttpServletRequest.class);

        RateLimitProperties noLogin = new RateLimitProperties();
        noLogin.setLogin(null);
        new RateLimitService(redis, noLogin).checkLogin("u", request);

        RateLimitProperties noOrder = new RateLimitProperties();
        noOrder.setOrder(null);
        new RateLimitService(redis, noOrder).checkOrder(1L, request);

        RateLimitProperties zeroLimit = new RateLimitProperties();
        zeroLimit.setOrder(new RateLimitProperties.Rule(0, 60));
        new RateLimitService(redis, zeroLimit).checkOrder(1L, request);

        RateLimitProperties zeroWindow = new RateLimitProperties();
        zeroWindow.setOrder(new RateLimitProperties.Rule(20, 0));
        new RateLimitService(redis, zeroWindow).checkOrder(1L, request);

        verifyNoInteractions(redis);
    }

    @Test
    @DisplayName("RateLimitService：未登录按 IP，null/空白 IP 归一 unknown，用户名空值归一 unknown")
    @SuppressWarnings("unchecked")
    void rateLimitSubjectFallbacks() {
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        RateLimitProperties props = new RateLimitProperties();
        RateLimitService service = new RateLimitService(redis, props);
        when(redis.execute(any(RedisScript.class), anyList(), any())).thenReturn(1L);

        HttpServletRequest request = mock(HttpServletRequest.class);
        when(request.getRemoteAddr()).thenReturn("10.8.0.2");

        service.checkOrder(null, request);
        verify(redis).execute(any(RedisScript.class), eq(List.of("rate:order:ip:10.8.0.2")), eq("60"));

        service.checkMessage(null, request);
        verify(redis).execute(any(RedisScript.class), eq(List.of("rate:message:ip:10.8.0.2")), eq("60"));

        service.checkOrder(null, null);
        verify(redis).execute(any(RedisScript.class), eq(List.of("rate:order:ip:unknown")), eq("60"));

        service.checkLogin(null, request);
        verify(redis).execute(any(RedisScript.class), eq(List.of("rate:login:user:unknown")), eq("60"));

        HttpServletRequest blankIp = mock(HttpServletRequest.class);
        when(blankIp.getRemoteAddr()).thenReturn("   ");
        service.checkLogin("student", blankIp);
        verify(redis).execute(any(RedisScript.class), eq(List.of("rate:login:ip:unknown")), eq("60"));

        HttpServletRequest nullIp = mock(HttpServletRequest.class);
        when(nullIp.getRemoteAddr()).thenReturn(null);
        service.checkLogin("student", nullIp);
        verify(redis, times(2)).execute(any(RedisScript.class), eq(List.of("rate:login:ip:unknown")), eq("60"));
    }

    @Test
    @DisplayName("CreditRules：负当前分按满分重置；推荐分/理由的空值与边界归一")
    void creditRulesBoundaryAndNullHandling() {
        assertEquals(90, CreditRules.apply(-5, -10));
        assertEquals(100, CreditRules.apply(-1, 500));

        CreditRules rules = new CreditRules(0.35, 0.25, 0.20, 0.20);
        assertEquals(0.2, rules.recommendScore(null, null, null, null), 0.0001);
        assertEquals(0.57, rules.recommendScore(1, 9.0, -3L, 150), 0.0001);
        assertEquals(1.0, rules.recommendScore(2, 5.0, 99L, 100), 0.0001);

        assertEquals("新入驻老师", rules.reasonLabel(null, null, null, null));
        assertEquals("完课 10 单 · 好评 4.5 · 信用 90",
                rules.reasonLabel(1, 4.5, 10L, 90));
        assertEquals("已认证教师 · 完课 12 单 · 好评 4.8 · 信用 95",
                rules.reasonLabel(2, 4.8, 12L, 95));
    }

    @Test
    @DisplayName("GlobalExceptionHandler：600 归一 500、响应状态兜底值与校验消息分支")
    void globalExceptionHandlerEdgeBranches() throws Exception {
        MDC.put(TraceIdFilter.MDC_KEY, "trace-edge");
        GlobalExceptionHandler handler = new GlobalExceptionHandler();

        MockHttpServletResponse response = new MockHttpServletResponse();
        handler.handleBiz(new BizException(600, "非常规错误码"), response);
        assertEquals(500, response.getStatus());
        String body = response.getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
        assertTrue(body.contains("\"code\":500"));
        assertTrue(body.contains("\"traceId\":\"trace-edge\""));

        HttpServletResponse mockedResponse = mock(HttpServletResponse.class);
        StringWriter sw = new StringWriter();
        when(mockedResponse.getWriter()).thenReturn(new PrintWriter(sw));
        when(mockedResponse.getStatus()).thenReturn(200);
        handler.handleBiz(new BizException(500, "boom"), mockedResponse);
        verify(mockedResponse, org.mockito.Mockito.atLeastOnce()).setStatus(500);
        assertTrue(sw.toString().contains("\"code\":500"));

        MethodArgumentNotValidException validEx = mock(MethodArgumentNotValidException.class);
        BindingResult bindingResult = mock(BindingResult.class);
        FieldError fieldError = mock(FieldError.class);
        when(fieldError.getDefaultMessage()).thenReturn("用户名不能为空");
        when(bindingResult.getFieldError()).thenReturn(fieldError);
        when(validEx.getBindingResult()).thenReturn(bindingResult);
        MockHttpServletResponse validResp = new MockHttpServletResponse();
        handler.handleValid(validEx, validResp);
        assertTrue(validResp.getContentAsString(java.nio.charset.StandardCharsets.UTF_8)
                .contains("用户名不能为空"));

        jakarta.validation.ConstraintViolationException constraintEx =
                mock(jakarta.validation.ConstraintViolationException.class);
        when(constraintEx.getMessage()).thenReturn("手机号格式不正确");
        MockHttpServletResponse constraintResp = new MockHttpServletResponse();
        handler.handleConstraint(constraintEx, constraintResp);
        assertTrue(constraintResp.getContentAsString(java.nio.charset.StandardCharsets.UTF_8)
                .contains("手机号格式不正确"));
    }

    @Test
    @DisplayName("TraceIdFilter：UUID 生成异常降级为纳秒十六进制；MDC 写入/清理异常不影响过滤链")
    void traceIdFilterFallbackAndMdcFailures() throws Exception {
        TraceIdFilter filter = new TraceIdFilter();
        MockHttpServletResponse response = new MockHttpServletResponse();
        AtomicBoolean chainCalled = new AtomicBoolean();
        FilterChain chain = (req, res) -> chainCalled.set(true);

        try (MockedStatic<UUID> uuid = mockStatic(UUID.class);
             MockedStatic<MDC> mdc = mockStatic(MDC.class)) {
            uuid.when(UUID::randomUUID).thenThrow(new IllegalStateException("uuid broken"));
            mdc.when(() -> MDC.put(anyString(), anyString()))
                    .thenThrow(new IllegalStateException("mdc put broken"));
            MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/subjects");
            filter.doFilterInternal(request, response, chain);
        }

        String traceId = response.getHeader(TraceIdFilter.TRACE_ID_HEADER);
        assertTrue(traceId.matches("[0-9a-f]{32}"), traceId);
        assertTrue(chainCalled.get());

        try (MockedStatic<MDC> mdc = mockStatic(MDC.class)) {
            mdc.when(MDC::clear).thenThrow(new IllegalStateException("mdc clear broken"));
            MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/subjects");
            request.setAttribute(TraceIdFilter.TRACE_ID_ATTRIBUTE, "0123456789abcdef");
            MockHttpServletResponse second = new MockHttpServletResponse();
            filter.doFilterInternal(request, second, (req, res) -> { });
            assertEquals("0123456789abcdef", second.getHeader(TraceIdFilter.TRACE_ID_HEADER));
        }
    }

    private record Row(Integer id) {
    }
}