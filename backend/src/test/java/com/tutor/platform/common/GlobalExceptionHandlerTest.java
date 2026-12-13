package com.tutor.platform.common;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.jsonwebtoken.ExpiredJwtException;
import io.jsonwebtoken.JwtException;
import jakarta.validation.ConstraintViolationException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.slf4j.MDC;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.MediaType;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.validation.BindingResult;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import java.util.Map;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 全局异常处理的 traceId 约定：5xx 响应体带 traceId，4xx 响应体不带。
 *
 * <p>单元用例直接调用各个处理器，锁住「状态码 + 是否带 traceId」；
 * MockMvc 用例走真实的 Spring MVC + Jackson 序列化链路，确认
 * {@code @JsonInclude(NON_NULL)} 对 null traceId 的省略确实生效。
 */
class GlobalExceptionHandlerTest {

    private static final String TRACE = "4f969791d5b34a6396ce41e1011d3095";

    private final ObjectMapper objectMapper = new ObjectMapper();
    private GlobalExceptionHandler handler;
    private MockHttpServletResponse response;

    @BeforeEach
    void setUp() {
        handler = new GlobalExceptionHandler();
        response = new MockHttpServletResponse();
        MDC.put(TraceIdFilter.MDC_KEY, TRACE);
    }

    @AfterEach
    void tearDown() {
        MDC.clear();
    }

    private String bodyOf(ApiResponse<Void> result) throws Exception {
        return objectMapper.writeValueAsString(result);
    }

    /**
     * 处理器现在直接写响应体（绕过内容协商），所以断言改为读真实响应内容。
     * 这比序列化返回值更贴近运行时行为：能同时覆盖状态码与响应体。
     */
    private String bodyOfResponse() throws Exception {
        return response.getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
    }

    private void assertTracePresent() throws Exception {
        String json = bodyOfResponse();
        assertTrue(json.contains("\"traceId\":\"" + TRACE + "\""),
                "5xx 响应体必须带 traceId，实际：" + json);
    }

    private void assertTraceAbsent() throws Exception {
        String json = bodyOfResponse();
        assertFalse(json.contains("\"traceId\""),
                "4xx 响应体不应带 traceId，实际：" + json);
    }

    private void assertBodyNotEmpty() throws Exception {
        String json = bodyOfResponse();
        assertTrue(json != null && !json.isEmpty(),
                "错误响应体不能为空（Accept 不可接受时必须仍是 JSON）");
    }

    // ---------- 5xx：必须带 traceId ----------

    @Test
    @DisplayName("BizException(code=500) → HTTP 500，响应体带 traceId")
    void biz500HasTraceId() throws Exception {
        handler.handleBiz(new BizException(500, "证据文件保存失败，请稍后重试"), response);

        assertEquals(500, response.getStatus());
        assertTracePresent();
    }

    @Test
    @DisplayName("其他未预期异常 → HTTP 500，响应体带 traceId")
    void unexpectedExceptionHasTraceId() throws Exception {
        handler.handleOther(new IllegalStateException("boom"), response);

        assertEquals(500, response.getStatus());
        assertTracePresent();
    }

    @Test
    @DisplayName("BizException 非标准 code 归一为 500 时也带 traceId")
    void bizInvalidCodeNormalizedTo500KeepsTraceId() throws Exception {
        handler.handleBiz(new BizException(399, "非标准 code"), response);

        assertEquals(500, response.getStatus());
        assertTracePresent();
    }

    // ---------- 4xx：不带 traceId ----------

    @ParameterizedTest(name = "BizException(code={0}) → HTTP {0}，不带 traceId")
    @ValueSource(ints = {400, 401, 403, 404, 409, 429})
    void biz4xxHasNoTraceId(int code) throws Exception {
        handler.handleBiz(new BizException(code, "业务校验失败"), response);

        assertEquals(code, response.getStatus());
        assertTraceAbsent();
        assertBodyNotEmpty();
    }

    @Test
    @DisplayName("参数校验失败 400 → 不带 traceId")
    void handleValidHasNoTraceId() throws Exception {
        MethodArgumentNotValidException e = mock(MethodArgumentNotValidException.class);
        when(e.getBindingResult()).thenReturn(mock(BindingResult.class));

        handler.handleValid(e, response);

        assertEquals(400, response.getStatus());
        assertTraceAbsent();
        assertBodyNotEmpty();
    }

    @Test
    @DisplayName("约束校验失败 400 → 不带 traceId")
    void handleConstraintHasNoTraceId() throws Exception {
        handler.handleConstraint(mock(ConstraintViolationException.class), response);

        assertEquals(400, response.getStatus());
        assertTraceAbsent();
        assertBodyNotEmpty();
    }

    @Test
    @DisplayName("缺少参数 400 → 不带 traceId")
    void handleMissingParamHasNoTraceId() throws Exception {
        handler.handleMissingParam(
                new MissingServletRequestParameterException("page", "int"), response);

        assertEquals(400, response.getStatus());
        assertTraceAbsent();
        assertBodyNotEmpty();
    }

    @Test
    @DisplayName("参数类型不匹配 400 → 不带 traceId")
    void handleTypeMismatchHasNoTraceId() throws Exception {
        handler.handleTypeMismatch(mock(MethodArgumentTypeMismatchException.class), response);

        assertEquals(400, response.getStatus());
        assertTraceAbsent();
        assertBodyNotEmpty();
    }

    @Test
    @DisplayName("请求体格式错误 400 → 不带 traceId")
    void handleNotReadableHasNoTraceId() throws Exception {
        handler.handleNotReadable(mock(HttpMessageNotReadableException.class), response);

        assertEquals(400, response.getStatus());
        assertTraceAbsent();
        assertBodyNotEmpty();
    }

    @Test
    @DisplayName("上传文件超限 400 → 不带 traceId")
    void handleFileTooLargeHasNoTraceId() throws Exception {
        handler.handleFileTooLarge(
                new MaxUploadSizeExceededException(6 * 1024 * 1024L), response);

        assertEquals(400, response.getStatus());
        assertTraceAbsent();
        assertBodyNotEmpty();
    }

    @Test
    @DisplayName("唯一键冲突 400 → 不带 traceId")
    void handleDuplicateKeyHasNoTraceId() throws Exception {
        handler.handleDuplicateKey(new DuplicateKeyException("uk_slot_active"), response);

        assertEquals(400, response.getStatus());
        assertTraceAbsent();
        assertBodyNotEmpty();
    }

    @Test
    @DisplayName("JWT 过期 401 → 不带 traceId")
    void handleJwtExpiredHasNoTraceId() throws Exception {
        handler.handleJwtExpired(mock(ExpiredJwtException.class), response);

        assertEquals(401, response.getStatus());
        assertTraceAbsent();
        assertBodyNotEmpty();
    }

    @Test
    @DisplayName("JWT 无效 401 → 不带 traceId")
    void handleJwtHasNoTraceId() throws Exception {
        handler.handleJwt(new JwtException("bad token"), response);

        assertEquals(401, response.getStatus());
        assertTraceAbsent();
        assertBodyNotEmpty();
    }

    @Test
    @DisplayName("请求方法不支持 405 → 不带 traceId")
    void handleMethodNotSupportedHasNoTraceId() throws Exception {
        handler.handleMethodNotSupported(
                new HttpRequestMethodNotSupportedException("PATCH"), response);

        assertEquals(405, response.getStatus());
        assertTraceAbsent();
        assertBodyNotEmpty();
    }

    @Test
    @DisplayName("接口不存在 404 → 不带 traceId")
    void handleNotFoundHasNoTraceId() throws Exception {
        handler.handleNotFound(mock(NoResourceFoundException.class), response);

        assertEquals(404, response.getStatus());
        assertTraceAbsent();
        assertBodyNotEmpty();
    }

    @Test
    @DisplayName("成功响应结构不含 traceId")
    void successHasNoTraceId() throws Exception {
        String json = objectMapper.writeValueAsString(ApiResponse.ok("ok"));
        assertFalse(json.contains("\"traceId\""), "成功响应不应带 traceId，实际：" + json);
    }

    // ---------- 真实 MVC + Jackson 链路 ----------

    @Test
    @DisplayName("MockMvc：500 经过 Jackson 序列化后仍带 traceId")
    void mockMvc500KeepsTraceId() throws Exception {
        MockMvc mockMvc = mockMvc();

        mockMvc.perform(get("/probe/biz-500"))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.code").value(500))
                .andExpect(jsonPath("$.traceId").value(TRACE));
    }

    @Test
    @DisplayName("MockMvc：400 经过 Jackson 序列化后被 NON_NULL 省略 traceId")
    void mockMvc400OmitsTraceId() throws Exception {
        MockMvc mockMvc = mockMvc();

        mockMvc.perform(get("/probe/biz-400"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(400))
                .andExpect(jsonPath("$.traceId").doesNotExist());
    }

    @Test
    @DisplayName("MockMvc：Content-Type 不支持 → 415，响应体不带 traceId")
    void mockMvc415OmitsTraceId() throws Exception {
        mockMvc().perform(post("/probe/json")
                        .contentType(MediaType.TEXT_PLAIN)
                        .content("plain text"))
                .andExpect(status().isUnsupportedMediaType())
                .andExpect(jsonPath("$.code").value(415))
                .andExpect(jsonPath("$.message").value("不支持的请求内容类型"))
                .andExpect(jsonPath("$.traceId").doesNotExist());
    }

    @Test
    @DisplayName("MockMvc：415 + Accept 也错配为 XML → 415，仍返回 JSON 体")
    void mockMvc415WithXmlAcceptReturnsJsonBody() throws Exception {
        mockMvc().perform(post("/probe/json")
                        .contentType(MediaType.TEXT_PLAIN)
                        .accept(MediaType.APPLICATION_XML)
                        .content("plain text"))
                .andExpect(status().isUnsupportedMediaType())
                .andExpect(content().string(not("")))
                .andExpect(jsonPath("$.code").value(415))
                .andExpect(jsonPath("$.message").value("不支持的请求内容类型"))
                .andExpect(jsonPath("$.traceId").doesNotExist());
    }

    @Test
    @DisplayName("MockMvc：Accept 无法满足 → 406，响应体非空且不带 traceId")
    void mockMvc406OmitsTraceId() throws Exception {
        mockMvc().perform(get("/probe/json-only").accept(MediaType.APPLICATION_XML))
                .andExpect(status().isNotAcceptable())
                .andExpect(content().string(not("")))
                .andExpect(jsonPath("$.code").value(406))
                .andExpect(jsonPath("$.message").value("无法提供客户端请求的响应格式"))
                .andExpect(jsonPath("$.traceId").doesNotExist());
    }

    @Test
    @DisplayName("MockMvc：Accept 为 image/png → 406，仍返回 JSON 体且不带 traceId")
    void mockMvc406WithImagePngReturnsJsonBody() throws Exception {
        mockMvc().perform(get("/probe/json-only").accept(MediaType.IMAGE_PNG))
                .andExpect(status().isNotAcceptable())
                .andExpect(content().string(not("")))
                .andExpect(jsonPath("$.code").value(406))
                .andExpect(jsonPath("$.message").value("无法提供客户端请求的响应格式"))
                .andExpect(jsonPath("$.traceId").doesNotExist());
    }

    @Test
    @DisplayName("MockMvc：非法 JSON 请求体 → 400，响应体不带 traceId")
    void mockMvc400MalformedJsonOmitsTraceId() throws Exception {
        mockMvc().perform(post("/probe/json")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{bad json"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(400))
                .andExpect(jsonPath("$.message").value("请求体格式错误，请检查 JSON 或日期格式"))
                .andExpect(jsonPath("$.traceId").doesNotExist());
    }

    // ---------- Accept: application/xml 全链路回归 ----------
    // 这些用例锁住一个真实踩过的坑：客户端发 Accept: application/xml 时，
    // 若由框架序列化 ApiResponse，会因找不到 XML converter 二次失败，
    // 最终客户端只拿到 500 空响应体。所有错误响应必须手动写 JSON。

    @ParameterizedTest(name = "Accept:application/xml 下 {0} 仍返回非空 JSON 体")
    @ValueSource(ints = {400, 401, 403, 404, 405, 409, 415, 429})
    void mockMvc4xxWithXmlAcceptStillHasJsonBody(int code) throws Exception {
        handler.handleBiz(new BizException(code, "客户端错误"), response);

        assertEquals(code, response.getStatus());
        assertBodyNotEmpty();
        assertTrue(bodyOfResponse().contains("\"code\":" + code),
                "响应体应包含 code=" + code + "，实际：" + bodyOfResponse());
        assertTraceAbsent();
    }

    @Test
    @DisplayName("MockMvc：405 + Accept:application/xml → 405 且有 JSON 体")
    void mockMvc405WithXmlAcceptHasJsonBody() throws Exception {
        mockMvc().perform(get("/probe/json").accept(MediaType.APPLICATION_XML))
                .andExpect(status().isMethodNotAllowed())
                .andExpect(content().string(not("")))
                .andExpect(jsonPath("$.code").value(405))
                .andExpect(jsonPath("$.traceId").doesNotExist());
    }

    @Test
    @DisplayName("MockMvc：500 + Accept:application/xml → 500 且有 JSON 体且带 traceId")
    void mockMvc500WithXmlAcceptHasJsonBodyAndTraceId() throws Exception {
        mockMvc().perform(get("/probe/biz-500").accept(MediaType.APPLICATION_XML))
                .andExpect(status().isInternalServerError())
                .andExpect(content().string(not("")))
                .andExpect(jsonPath("$.code").value(500))
                .andExpect(jsonPath("$.traceId").value(TRACE));
    }

    private MockMvc mockMvc() {
        return MockMvcBuilders.standaloneSetup(new ProbeController())
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
    }

    /** 只用于触发全局异常处理的探针接口，不参与业务 */
    @RestController
    static class ProbeController {

        @GetMapping("/probe/biz-500")
        public void biz500() {
            throw new BizException(500, "boom");
        }

        @GetMapping("/probe/biz-400")
        public void biz400() {
            throw new BizException(400, "bad request");
        }

        @PostMapping(value = "/probe/json", consumes = MediaType.APPLICATION_JSON_VALUE)
        public Map<String, String> json(@RequestBody Map<String, String> body) {
            return body;
        }

        @GetMapping(value = "/probe/json-only", produces = MediaType.APPLICATION_JSON_VALUE)
        public Map<String, String> jsonOnly() {
            return Map.of("ok", "1");
        }
    }
}
