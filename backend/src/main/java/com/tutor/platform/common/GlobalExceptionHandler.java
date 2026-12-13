package com.tutor.platform.common;

import io.jsonwebtoken.ExpiredJwtException;
import io.jsonwebtoken.JwtException;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.ConstraintViolationException;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.MDC;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.HttpMediaTypeNotAcceptableException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

/**
 * 全局异常处理：业务异常转友好提示，参数/类型/格式/重复键/JWT 等异常统一转为可读提示，不再暴露 500。
 *
 * <p><b>响应体一律由 {@link JsonResponseWriter} 手动写出</b>，不使用 {@code return ApiResponse}：
 * 客户端发 {@code Accept: application/xml} 时，框架序列化 ApiResponse 会因找不到 XML converter
 * 二次失败，最终把 4xx/5xx 变成空响应体。手动写可完全绕过内容协商。
 *
 * <p>HTTP 状态码与业务 code 保持一致（400/401/403/404/500），便于前端拦截器、网关、监控和日志
 * 按标准语义识别错误；响应体仍保持 {@code {code, message, data}} 结构不变，前端兼容。
 * 4xx 不带 traceId，5xx 带 traceId。
 */
@Slf4j
@RestControllerAdvice
public class GlobalExceptionHandler {

    /** 把业务 code 同步到 HTTP 状态码，非法/非常用 code 归一到 500 */
    private static void applyStatus(HttpServletResponse response, int code) {
        if (code >= 400 && code <= 599) {
            response.setStatus(code);
        } else {
            response.setStatus(HttpServletResponse.SC_INTERNAL_SERVER_ERROR);
        }
    }

    /** 是否客户端错误（4xx）：4xx 手动写响应，5xx 走框架序列化并附 traceId */
    private static boolean isClientError(int code) {
        return code >= 400 && code <= 499;
    }

    /**
     * 写出 5xx 响应：带 traceId，手动写以规避 Accept 不可接受时的空响应体。
     *
     * <p>5xx 同样不能靠框架序列化：客户端若发 {@code Accept: application/xml}，
     * 序列化会二次失败，最终只剩一个 500 空体，恰好丢掉最重要的排障信息。
     */
    private static void writeServerError(HttpServletResponse response, ApiResponse<Void> body) {
        int status = response.getStatus();
        JsonResponseWriter.writeError(response, status >= 500 ? status : 500,
                body == null ? "系统繁忙，请稍后再试" : body.getMessage(), MDC.get(TraceIdFilter.MDC_KEY));
    }

    /** 5xx 才带 traceId；4xx 保持 null，由 ApiResponse 的 NON_NULL 自动省略 */
    private static ApiResponse<Void> failWithTrace(int code, String message) {
        ApiResponse<Void> response = ApiResponse.fail(code, message);
        // 以最终写出的 HTTP 状态为准：code 不在 400-599 时 applyStatus 会归一为 500，
        // 这种响应同样是 5xx，必须带 traceId，不能只看原始 code。
        int status = code >= 400 && code <= 599 ? code : HttpServletResponse.SC_INTERNAL_SERVER_ERROR;
        if (status >= 500) {
            response.setTraceId(MDC.get(TraceIdFilter.MDC_KEY));
        }
        return response;
    }

    @ExceptionHandler(BizException.class)
    public void handleBiz(BizException e, HttpServletResponse response) {
        // 4xx 手动写、5xx 交给框架序列化：只有 5xx 需要 traceId，且 5xx 场景客户端通常接受 JSON
        if (isClientError(e.getCode())) {
            JsonResponseWriter.writeError(response, e.getCode(), e.getMessage());
            return;
        }
        applyStatus(response, e.getCode());
        ApiResponse<Void> body = failWithTrace(e.getCode(), e.getMessage());
        writeServerError(response, body);
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public void handleValid(MethodArgumentNotValidException e, HttpServletResponse response) {
        FieldError fe = e.getBindingResult().getFieldError();
        String msg = fe == null ? "参数错误" : fe.getDefaultMessage();
        JsonResponseWriter.writeError(response, 400, msg);
    }

    @ExceptionHandler(ConstraintViolationException.class)
    public void handleConstraint(ConstraintViolationException e, HttpServletResponse response) {
        JsonResponseWriter.writeError(response, 400,
                e.getMessage() == null ? "参数不合法" : e.getMessage());
    }

    @ExceptionHandler(MissingServletRequestParameterException.class)
    public void handleMissingParam(MissingServletRequestParameterException e,
                                   HttpServletResponse response) {
        JsonResponseWriter.writeError(response, 400, "缺少必要参数：" + e.getParameterName());
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public void handleTypeMismatch(MethodArgumentTypeMismatchException e,
                                   HttpServletResponse response) {
        JsonResponseWriter.writeError(response, 400, "参数类型不正确：" + e.getName());
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public void handleNotReadable(HttpMessageNotReadableException e,
                                  HttpServletResponse response) {
        JsonResponseWriter.writeError(response, 400, "请求体格式错误，请检查 JSON 或日期格式");
    }

    /** 请求 Content-Type 不被接口支持（如把 text/plain 打到 JSON 接口）→ 415，客户端错误不带 traceId */
    @ExceptionHandler(HttpMediaTypeNotSupportedException.class)
    public void handleMediaTypeNotSupported(HttpMediaTypeNotSupportedException e,
                                            HttpServletResponse response) {
        log.debug("请求内容类型不支持：{}", e.getMessage());
        JsonResponseWriter.writeError(response, 415, "不支持的请求内容类型");
    }

    /** Accept 指定的响应格式无法提供 → 406，客户端错误不带 traceId */
    @ExceptionHandler(HttpMediaTypeNotAcceptableException.class)
    public void handleMediaTypeNotAcceptable(HttpMediaTypeNotAcceptableException e,
                                             HttpServletResponse response) {
        log.debug("无法提供客户端要求的响应格式：{}", e.getMessage());
        JsonResponseWriter.writeError(response, 406, "无法提供客户端请求的响应格式");
    }

    /** 上传文件超过 multipart 上限：给明确提示，而不是落到通用 500 */
    @ExceptionHandler(org.springframework.web.multipart.MaxUploadSizeExceededException.class)
    public void handleFileTooLarge(
            org.springframework.web.multipart.MaxUploadSizeExceededException e,
            HttpServletResponse response) {
        JsonResponseWriter.writeError(response, 400, "上传文件不能超过 5MB");
    }

    @ExceptionHandler(DuplicateKeyException.class)
    public void handleDuplicateKey(DuplicateKeyException e, HttpServletResponse response) {
        log.warn("唯一键冲突：{}", e.getMessage());
        JsonResponseWriter.writeError(response, 400, "数据重复，请勿重复提交");
    }

    @ExceptionHandler(ExpiredJwtException.class)
    public void handleJwtExpired(ExpiredJwtException e, HttpServletResponse response) {
        JsonResponseWriter.writeError(response, 401, "登录已过期，请重新登录");
    }

    @ExceptionHandler(JwtException.class)
    public void handleJwt(JwtException e, HttpServletResponse response) {
        JsonResponseWriter.writeError(response, 401, "登录状态无效，请重新登录");
    }

    /** 接口存在但请求方法不匹配（如对只支持 PUT 的路径发 GET）→ 405，而非 500 */
    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    public void handleMethodNotSupported(HttpRequestMethodNotSupportedException e,
                                         HttpServletResponse response) {
        log.debug("请求方法不支持：{}", e.getMessage());
        JsonResponseWriter.writeError(response, 405, "请求方法不支持：" + e.getMethod());
    }

    /** 静态资源/未知路径 404，不打 error 日志 */
    @ExceptionHandler(org.springframework.web.servlet.resource.NoResourceFoundException.class)
    public void handleNotFound(
            org.springframework.web.servlet.resource.NoResourceFoundException e,
            HttpServletResponse response) {
        log.debug("接口不存在：{}", e.getMessage());
        JsonResponseWriter.writeError(response, 404, "接口不存在");
    }

    /** 通用异常兜底 → 500，5xx 必须带 traceId */
    @ExceptionHandler(Exception.class)
    public void handleOther(Exception e, HttpServletResponse response) {
        log.error("系统异常", e);
        applyStatus(response, 500);
        writeServerError(response, failWithTrace(500, "系统繁忙，请稍后再试"));
    }
}
