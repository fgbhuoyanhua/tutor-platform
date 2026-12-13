package com.tutor.platform.common;

import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.MediaType;

import java.io.IOException;

/**
 * 异常响应统一写入器：绕过 Spring 内容协商，直接把 JSON 写进响应体。
 *
 * <p>为什么需要它：
 * <ul>
 *   <li>客户端 {@code Accept: application/xml} 时，Spring 找不到 XML converter，
 *       序列化 {@code ApiResponse} 会抛 {@code HttpMediaTypeNotAcceptableException}；</li>
 *   <li>这个异常从 {@code @ExceptionHandler} 内部抛出后不会再回到异常处理链，
 *       最终落到 Tomcat 兜底，客户端拿到的是 <b>500 空响应体</b>；</li>
 *   <li>所以 4xx 响应必须自己写 JSON，不能 {@code return ApiResponse} 交给框架序列化。</li>
 * </ul>
 *
 * <p>写入失败只记录 warn，不再抛异常：本来就在处理异常，二次抛出只会覆盖原始错误。
 */
@Slf4j
public final class JsonResponseWriter {

    private JsonResponseWriter() {
    }

    /**
     * 写出 4xx 错误响应。
     *
     * <p>4xx 一律不带 traceId（现有约定：只有 5xx 才带，避免前端弹窗出现 UUID）。
     *
     * @param response 响应对象
     * @param code     HTTP 状态码，同时也是响应体里的 {@code code} 字段
     * @param message  中文提示
     */
    public static void writeError(HttpServletResponse response, int code, String message) {
        write(response, code, buildBody(code, message, null));
    }

    /**
     * 写出错误响应，{@code code >= 500} 时附带 traceId。
     *
     * @param response 响应对象
     * @param code     HTTP 状态码
     * @param message  中文提示
     * @param traceId  当前请求的 traceId，可为 null
     */
    public static void writeError(HttpServletResponse response, int code, String message, String traceId) {
        boolean isServerError = code >= 500;
        write(response, code, buildBody(code, message, isServerError ? traceId : null));
    }

    /** 拼 JSON 响应体，与 {@link ApiResponse} 的字段结构保持一致 */
    private static String buildBody(int code, String message, String traceId) {
        StringBuilder sb = new StringBuilder(96);
        sb.append("{\"code\":").append(code)
          .append(",\"message\":").append(escape(message))
          .append(",\"data\":null");
        if (traceId != null && !traceId.isEmpty()) {
            sb.append(",\"traceId\":").append(escape(traceId));
        }
        return sb.append('}').toString();
    }

    private static void write(HttpServletResponse response, int code, String body) {
        if (response.isCommitted()) {
            // 已经写过响应（比如异常发生在写入响应体的过程中），不能再改
            log.warn("响应已提交，跳过错误体写入 code={} body={}", code, body);
            return;
        }
        try {
            response.setStatus(code);
            response.setContentType(MediaType.APPLICATION_JSON_VALUE);
            response.setCharacterEncoding("UTF-8");
            response.getWriter().write(body);
            response.getWriter().flush();
        } catch (IOException | IllegalStateException e) {
            // 客户端已断开、连接被重置等：只记录，不再抛出，避免覆盖原始异常
            log.warn("写出错误响应失败 code={} error={}", code, e.getMessage());
        }
    }

    /** 最小 JSON 字符串转义：只处理会破坏 JSON 结构的字符 */
    private static String escape(String raw) {
        if (raw == null) {
            return "null";
        }
        StringBuilder sb = new StringBuilder(raw.length() + 16);
        sb.append('"');
        for (int i = 0; i < raw.length(); i++) {
            char c = raw.charAt(i);
            switch (c) {
                case '"' -> sb.append("\\\"");
                case '\\' -> sb.append("\\\\");
                case '\n' -> sb.append("\\n");
                case '\r' -> sb.append("\\r");
                case '\t' -> sb.append("\\t");
                default -> {
                    if (c < 0x20) {
                        sb.append(String.format("\\u%04x", (int) c));
                    } else {
                        sb.append(c);
                    }
                }
            }
        }
        return sb.append('"').toString();
    }
}
