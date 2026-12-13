package com.tutor.platform.common;

import jakarta.servlet.DispatcherType;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.MDC;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * 请求链路 ID：优先复用上游 X-Trace-Id，没有则生成 32 位无横线 UUID。
 *
 * <p>要点：
 * <ul>
 *   <li>普通请求和 ERROR 转发使用同一个 request attribute，避免 500 时拿不到 traceId；</li>
 *   <li>只接受白名单格式，防止把换行、百分号等日志注入字符带进日志；</li>
 *   <li>自身逻辑全部兜底，不能成为新的崩溃点；业务异常继续向上抛给全局异常处理器；</li>
 *   <li>finally 中清理 MDC，避免线程池复用导致请求之间串号。</li>
 * </ul>
 */
public class TraceIdFilter extends OncePerRequestFilter {

    public static final String TRACE_ID_HEADER = "X-Trace-Id";
    public static final String TRACE_ID_ATTRIBUTE = "X-Trace-Id";
    public static final String MDC_KEY = "traceId";

    /** W3C traceparent 的 32 位十六进制、UUID、base64url 都能覆盖；不允许日志注入字符 */
    private static final Pattern SAFE_TRACE_ID = Pattern.compile("^[A-Za-z0-9_-]{16,64}$");

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        String traceId = null;
        try {
            Object existing = request.getAttribute(TRACE_ID_ATTRIBUTE);
            if (existing instanceof String value && !value.isBlank()) {
                traceId = value.trim();
            } else {
                traceId = resolveTraceId(request);
                request.setAttribute(TRACE_ID_ATTRIBUTE, traceId);
            }
        } catch (Exception ignored) {
            traceId = generateTraceId();
        }

        try {
            MDC.put(MDC_KEY, traceId);
        } catch (Exception ignored) {
            // 日志上下文失败不能影响业务请求
        }
        try {
            response.setHeader(TRACE_ID_HEADER, traceId);
        } catch (Exception ignored) {
            // 响应头写入失败不能影响业务请求
        }

        try {
            filterChain.doFilter(request, response);
        } finally {
            try {
                MDC.clear();
            } catch (Exception ignored) {
                // 清理失败也不能覆盖业务异常
            }
        }
    }

    @Override
    protected boolean shouldNotFilterErrorDispatch() {
        // 必须参与 ERROR 转发：复用第一次请求写入的 attribute，否则 500 时 MDC 已被容器清掉
        return false;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        // ERROR 转发必须进入，才能把原请求的 traceId 重新放回 MDC
        if (request.getDispatcherType() == DispatcherType.ERROR) {
            return false;
        }
        String uri = request.getRequestURI();
        return uri.startsWith("/static/")
                || uri.startsWith("/assets/")
                || uri.startsWith("/webjars/")
                || uri.equals("/favicon.ico");
    }

    private String resolveTraceId(HttpServletRequest request) {
        try {
            String upstream = request.getHeader(TRACE_ID_HEADER);
            if (upstream != null) {
                String candidate = upstream.trim();
                if (SAFE_TRACE_ID.matcher(candidate).matches()) {
                    return candidate;
                }
            }
        } catch (Exception ignored) {
            // 读取请求头失败时退回本地生成
        }
        return generateTraceId();
    }

    private String generateTraceId() {
        try {
            return UUID.randomUUID().toString().replace("-", "");
        } catch (Exception ignored) {
            return String.format("%032x", System.nanoTime());
        }
    }
}
