package com.tutor.platform.config;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springdoc.core.properties.SpringDocConfigProperties;
import org.springdoc.core.properties.SwaggerUiConfigProperties;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.test.context.ActiveProfiles;

import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Swagger 文档接口的 profile 隔离回归：
 * prod profile 下 springdoc 的 api-docs 与 swagger-ui 都必须关闭，
 * 防止以后误删 application-prod.yml 的 false 配置。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE,
        classes = SwaggerProfileIsolationTest.MinimalConfig.class)
@ActiveProfiles("prod")
class SwaggerProfileIsolationTest {

    @Configuration
    @org.springframework.boot.context.properties.EnableConfigurationProperties({
            SpringDocConfigProperties.class, SwaggerUiConfigProperties.class})
    static class MinimalConfig {
    }

    @Autowired
    private Environment environment;

    @Autowired
    private SpringDocConfigProperties springDocConfigProperties;

    @Autowired
    private SwaggerUiConfigProperties swaggerUiConfigProperties;

    @Test
    @DisplayName("prod profile 下 springdoc 的 api-docs 和 swagger-ui 均关闭")
    void prodProfileDisablesSwagger() {
        assertArrayEquals(new String[]{"prod"}, environment.getActiveProfiles());
        assertTrue(Arrays.asList(environment.getActiveProfiles()).contains("prod"));
        assertFalse(springDocConfigProperties.getApiDocs().isEnabled(),
                "prod 下 springdoc.api-docs.enabled 必须为 false");
        assertFalse(swaggerUiConfigProperties.isEnabled(),
                "prod 下 springdoc.swagger-ui.enabled 必须为 false");
    }
}
