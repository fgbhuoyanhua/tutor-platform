package com.tutor.platform.common;

import com.baomidou.mybatisplus.core.metadata.IPage;
import jakarta.servlet.DispatcherType;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.slf4j.MDC;
import org.springframework.data.redis.core.Cursor;
import org.springframework.data.redis.core.ScanOptions;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.io.IOException;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class CommonCoverageTest {

    @AfterEach
    void clearMdc() {
        MDC.clear();
    }

    // ---------- TraceIdFilter ----------

    @Test
    @DisplayName("TraceIdFilter：复用 request 属性中的 traceId 并写入响应头和 MDC，结束后清理 MDC")
    void traceIdReusesExistingAttribute() throws Exception {
        TraceIdFilter filter = new TraceIdFilter();
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/subjects");
        request.setAttribute(TraceIdFilter.TRACE_ID_ATTRIBUTE, "  0123456789abcdef  ");
        MockHttpServletResponse response = new MockHttpServletResponse();
        AtomicReference<String> inside = new AtomicReference<>();
        FilterChain chain = (req, res) -> inside.set(MDC.get(TraceIdFilter.MDC_KEY));

        filter.doFilterInternal(request, response, chain);

        assertEquals("0123456789abcdef", response.getHeader(TraceIdFilter.TRACE_ID_HEADER));
        assertEquals("0123456789abcdef", inside.get());
        assertEquals("  0123456789abcdef  ", request.getAttribute(TraceIdFilter.TRACE_ID_ATTRIBUTE));
        assertNull(MDC.get(TraceIdFilter.MDC_KEY));
    }

    @Test
    @DisplayName("TraceIdFilter：上游合法 X-Trace-Id 原样采用，不合法则生成 32 位十六进制")
    void traceIdUsesValidHeaderAndGeneratesForInvalidHeader() throws Exception {
        TraceIdFilter filter = new TraceIdFilter();
        MockHttpServletRequest validReq = new MockHttpServletRequest("GET", "/api/subjects");
        validReq.addHeader(TraceIdFilter.TRACE_ID_HEADER, "  AbCdEf0123_-XYZ9  ");
        MockHttpServletResponse validResp = new MockHttpServletResponse();
        filter.doFilterInternal(validReq, validResp, (req, res) -> { });
        assertEquals("AbCdEf0123_-XYZ9", validResp.getHeader(TraceIdFilter.TRACE_ID_HEADER));

        MockHttpServletRequest badReq = new MockHttpServletRequest("GET", "/api/subjects");
        badReq.addHeader(TraceIdFilter.TRACE_ID_HEADER, "bad\r\ninjected");
        MockHttpServletResponse badResp = new MockHttpServletResponse();
        filter.doFilterInternal(badReq, badResp, (req, res) -> { });
        String generated = badResp.getHeader(TraceIdFilter.TRACE_ID_HEADER);
        assertNotNull(generated);
        assertTrue(generated.matches("[0-9a-f]{32}"), generated);
        assertEquals(generated, badReq.getAttribute(TraceIdFilter.TRACE_ID_ATTRIBUTE));

        MockHttpServletRequest blankAttrReq = new MockHttpServletRequest("GET", "/api/subjects");
        blankAttrReq.setAttribute(TraceIdFilter.TRACE_ID_ATTRIBUTE, "   ");
        MockHttpServletResponse blankResp = new MockHttpServletResponse();
        filter.doFilterInternal(blankAttrReq, blankResp, (req, res) -> { });
        assertTrue(blankResp.getHeader(TraceIdFilter.TRACE_ID_HEADER).matches("[0-9a-f]{32}"));
    }

    @Test
    @DisplayName("TraceIdFilter：读取属性/请求头异常时仍生成 traceId 并继续过滤链")
    void traceIdFallsBackWhenRequestReadsThrow() throws Exception {
        TraceIdFilter filter = new TraceIdFilter();
        HttpServletRequest request = mock(HttpServletRequest.class);
        HttpServletResponse response = mock(HttpServletResponse.class);
        when(request.getAttribute(TraceIdFilter.TRACE_ID_ATTRIBUTE)).thenThrow(new IllegalStateException("boom"));
        FilterChain chain = mock(FilterChain.class);

        filter.doFilterInternal(request, response, chain);

        verify(chain).doFilter(request, response);
        verify(response).setHeader(anyString(), anyString());

        HttpServletRequest request2 = mock(HttpServletRequest.class);
        HttpServletResponse response2 = mock(HttpServletResponse.class);
        when(request2.getAttribute(TraceIdFilter.TRACE_ID_ATTRIBUTE)).thenReturn(null);
        when(request2.getHeader(TraceIdFilter.TRACE_ID_HEADER)).thenThrow(new IllegalStateException("header boom"));
        FilterChain chain2 = mock(FilterChain.class);

        filter.doFilterInternal(request2, response2, chain2);

        verify(chain2).doFilter(request2, response2);
        verify(response2).setHeader(anyString(), anyString());
    }

    @Test
    @DisplayName("TraceIdFilter：响应头写入失败不影响业务，过滤链异常继续抛出且 MDC 被清理")
    void traceIdSwallowsHeaderFailureAndCleansMdcOnChainException() throws Exception {
        TraceIdFilter filter = new TraceIdFilter();
        MockHttpServletRequest request = mock(MockHttpServletRequest.class);
        HttpServletResponse response = mock(HttpServletResponse.class);
        when(request.getAttribute(TraceIdFilter.TRACE_ID_ATTRIBUTE)).thenReturn("0123456789abcdef0123456789abcdef");
        doThrow(new RuntimeException("header fail")).when(response).setHeader(anyString(), anyString());
        FilterChain chain = mock(FilterChain.class);
        doThrow(new ServletException("chain fail")).when(chain).doFilter(request, response);

        ServletException ex = assertThrows(ServletException.class,
                () -> filter.doFilterInternal(request, response, chain));

        assertEquals("chain fail", ex.getMessage());
        assertNull(MDC.get(TraceIdFilter.MDC_KEY));
        verify(chain).doFilter(request, response);
    }

    @Test
    @DisplayName("TraceIdFilter：静态资源跳过过滤，普通请求和 ERROR 转发不跳过")
    void traceIdShouldNotFilterRules() {
        TraceIdFilter filter = new TraceIdFilter();
        assertFalse(filter.shouldNotFilterErrorDispatch());

        MockHttpServletRequest errorReq = new MockHttpServletRequest("GET", "/anything");
        errorReq.setDispatcherType(DispatcherType.ERROR);
        assertEquals(DispatcherType.ERROR, errorReq.getDispatcherType());
        assertFalse(filter.shouldNotFilter(errorReq));

        for (String uri : List.of("/static/app.js", "/assets/logo.png", "/webjars/x.js", "/favicon.ico")) {
            MockHttpServletRequest req = new MockHttpServletRequest("GET", uri);
            assertTrue(filter.shouldNotFilter(req), uri);
        }
        assertFalse(filter.shouldNotFilter(new MockHttpServletRequest("GET", "/api/subjects")));
    }

    // ---------- CacheEvictor ----------

    @Test
    @DisplayName("CacheEvictor：evictDashboard 空 ID 直接返回；成功时删除看板及子键")
    void evictDashboardCoversNullAndSuccess() {
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        CacheEvictor evictor = new CacheEvictor(redis);
        evictor.evictDashboard(null);
        verify(redis, never()).scan(any());

        Cursor<String> cursor = mockCursor("dashboard:2:stat");
        when(redis.scan(any(ScanOptions.class))).thenReturn(cursor);

        evictor.evictDashboard(2L);

        verify(redis).delete(List.of("dashboard:2", "dashboard:2:stat"));
    }

    @Test
    @DisplayName("CacheEvictor：evictDashboard 扫描或删除异常时降级不抛出")
    void evictDashboardSwallowsRedisFailures() {
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        CacheEvictor evictor = new CacheEvictor(redis);
        when(redis.scan(any(ScanOptions.class))).thenThrow(new RuntimeException("redis down"));
        evictor.evictDashboard(2L);
        verify(redis, never()).delete(any(java.util.Collection.class));

        Cursor<String> cursor = mockCursor();
        when(redis.scan(any(ScanOptions.class))).thenReturn(cursor);
        when(redis.delete(any(java.util.Collection.class))).thenThrow(new RuntimeException("delete fail"));
        evictor.evictDashboard(2L);
        verify(redis).delete(any(java.util.Collection.class));
    }

    @Test
    @DisplayName("CacheEvictor：evictTutorList 返回删除数量；空集合/扫描异常/删除异常返回 0")
    void evictTutorListBranches() {
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        CacheEvictor evictor = new CacheEvictor(redis);

        Cursor<String> firstCursor = mockCursor("tutor:list:1", "tutor:list:2");
        when(redis.scan(any(ScanOptions.class))).thenReturn(firstCursor);
        assertEquals(2, evictor.evictTutorList());
        verify(redis).delete(List.of("tutor:list:1", "tutor:list:2"));

        Cursor<String> emptyCursor = mockCursor();
        when(redis.scan(any(ScanOptions.class))).thenReturn(emptyCursor);
        assertEquals(0, evictor.evictTutorList());

        when(redis.scan(any(ScanOptions.class))).thenThrow(new RuntimeException("scan fail"));
        assertEquals(0, evictor.evictTutorList());

        Cursor<String> thirdCursor = mockCursor("tutor:list:3");
        when(redis.scan(any(ScanOptions.class))).thenReturn(thirdCursor);
        when(redis.delete(any(java.util.Collection.class))).thenThrow(new RuntimeException("delete fail"));
        assertEquals(0, evictor.evictTutorList());
    }

    @Test
    @DisplayName("CacheEvictor.jitter：结果落在 base ~ base+20% 之间")
    void jitterWithinRange() {
        for (int base : new int[]{1, 5, 300, 180}) {
            long actual = CacheEvictor.jitter(base);
            assertTrue(actual >= base && actual <= base + Math.max(1, base / 5), "base=" + base + " actual=" + actual);
        }
    }

    @SuppressWarnings("unchecked")
    private Cursor<String> mockCursor(String... keys) {
        Cursor<String> cursor = mock(Cursor.class);
        doAnswer(inv -> {
            Consumer<String> consumer = inv.getArgument(0);
            for (String k : keys) {
                consumer.accept(k);
            }
            return null;
        }).when(cursor).forEachRemaining(any());
        return cursor;
    }

    // ---------- PageResult ----------

    @Test
    @DisplayName("PageResult.of：复制 total/page/size/records，并具备完整值对象行为")
    @SuppressWarnings("unchecked")
    void pageResultCopiesPageFieldsAndValueSemantics() {
        IPage<String> page = mock(IPage.class);
        when(page.getTotal()).thenReturn(42L);
        when(page.getCurrent()).thenReturn(3L);
        when(page.getSize()).thenReturn(10L);
        when(page.getRecords()).thenReturn(List.of("a", "b"));

        PageResult<String> r = PageResult.of(page);

        assertEquals(42L, r.getTotal());
        assertEquals(3L, r.getPage());
        assertEquals(10L, r.getSize());
        assertEquals(List.of("a", "b"), r.getRecords());

        PageResult<String> same = PageResult.of(page);
        assertEquals(r, same);
        assertEquals(r.hashCode(), same.hashCode());
        assertTrue(r.toString().contains("records"));
        same.setPage(4L);
        assertNotEquals(r, same);
        assertNotEquals(r, null);
        assertNotEquals(r, "other");
    }

    // ---------- JsonResponseWriter ----------

    @Test
    @DisplayName("JsonResponseWriter：4xx 不带 traceId，5xx 带 traceId，并正确转义特殊字符")
    void jsonResponseWriterWritesEscapedBodies() throws Exception {
        StringWriter sw = new StringWriter();
        HttpServletResponse resp = mock(HttpServletResponse.class);
        when(resp.getWriter()).thenReturn(new PrintWriter(sw));

        JsonResponseWriter.writeError(resp, 400, "参数\"错误\"\\a\nb\rc\td\u0001e", "should-drop");
        String body4xx = sw.toString();
        assertEquals("{\"code\":400,\"message\":\"参数\\\"错误\\\"\\\\a\\nb\\rc\\td\\u0001e\",\"data\":null}", body4xx);
        verify(resp).setStatus(400);
        verify(resp).setContentType("application/json");
        verify(resp).setCharacterEncoding("UTF-8");

        StringWriter sw2 = new StringWriter();
        HttpServletResponse resp2 = mock(HttpServletResponse.class);
        when(resp2.getWriter()).thenReturn(new PrintWriter(sw2));
        JsonResponseWriter.writeError(resp2, 500, null, "trace-123");
        assertEquals("{\"code\":500,\"message\":null,\"data\":null,\"traceId\":\"trace-123\"}", sw2.toString());

        StringWriter sw3 = new StringWriter();
        HttpServletResponse resp3 = mock(HttpServletResponse.class);
        when(resp3.getWriter()).thenReturn(new PrintWriter(sw3));
        JsonResponseWriter.writeError(resp3, 503, "unavailable", "");
        assertEquals("{\"code\":503,\"message\":\"unavailable\",\"data\":null}", sw3.toString());
    }

    @Test
    @DisplayName("JsonResponseWriter：已提交响应跳过写入；写出异常被吞掉不覆盖原异常")
    void jsonResponseWriterSkipsCommittedAndSwallowsIoFailure() throws Exception {
        HttpServletResponse committed = mock(HttpServletResponse.class);
        when(committed.isCommitted()).thenReturn(true);
        JsonResponseWriter.writeError(committed, 400, "bad");
        verify(committed, never()).setStatus(anyInt());

        HttpServletResponse ioFail = mock(HttpServletResponse.class);
        when(ioFail.isCommitted()).thenReturn(false);
        when(ioFail.getWriter()).thenThrow(new IOException("client closed"));
        JsonResponseWriter.writeError(ioFail, 400, "bad");

        HttpServletResponse illegal = mock(HttpServletResponse.class);
        when(illegal.isCommitted()).thenReturn(false);
        when(illegal.getWriter()).thenThrow(new IllegalStateException("writer closed"));
        JsonResponseWriter.writeError(illegal, 500, "server error", "trace");
        verify(illegal).setCharacterEncoding("UTF-8");

        StringWriter sw = new StringWriter();
        HttpServletResponse writerFail = mock(HttpServletResponse.class);
        PrintWriter throwingWriter = new PrintWriter(sw) {
            @Override
            public void flush() {
                throw new IllegalStateException("flush fail");
            }
        };
        when(writerFail.getWriter()).thenReturn(throwingWriter);
        JsonResponseWriter.writeError(writerFail, 400, "bad");
        verify(writerFail).setStatus(400);
    }

    @Test
    @DisplayName("ApiResponse.fail 与 ok 的空数据/消息保持不变")
    void apiResponseFactoryBehaviors() {
        ApiResponse<Void> ok = ApiResponse.ok();
        assertEquals(200, ok.getCode());
        assertEquals("success", ok.getMessage());
        assertNull(ok.getData());

        ApiResponse<Void> fail = ApiResponse.fail("boom");
        assertEquals(500, fail.getCode());
        assertEquals("boom", fail.getMessage());
        ApiResponse<String> custom = ApiResponse.fail(401, "未登录");
        assertEquals(401, custom.getCode());
        assertEquals("未登录", custom.getMessage());
        assertNull(custom.getData());

        ApiResponse<String> withData = ApiResponse.ok("x");
        assertSame("x", withData.getData());
    }
}