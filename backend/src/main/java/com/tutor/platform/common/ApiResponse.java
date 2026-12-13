package com.tutor.platform.common;

import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.Data;

/**
 * 统一返回结构 {code, message, data[, traceId]}
 */
@Data
public class ApiResponse<T> {

    private int code;
    private String message;
    private T data;

    /** 仅 5xx 响应填充；null 时不序列化，保持成功/4xx 响应结构不变 */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    private String traceId;

    public static <T> ApiResponse<T> ok(T data) {
        ApiResponse<T> r = new ApiResponse<>();
        r.code = 200;
        r.message = "success";
        r.data = data;
        return r;
    }

    public static <T> ApiResponse<T> ok() {
        return ok(null);
    }

    public static <T> ApiResponse<T> fail(int code, String message) {
        ApiResponse<T> r = new ApiResponse<>();
        r.code = code;
        r.message = message;
        return r;
    }

    public static <T> ApiResponse<T> fail(String message) {
        return fail(500, message);
    }
}
