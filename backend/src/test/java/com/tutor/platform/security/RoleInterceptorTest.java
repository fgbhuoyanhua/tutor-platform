package com.tutor.platform.security;

import com.tutor.platform.common.BizException;
import com.tutor.platform.common.UserContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.web.method.HandlerMethod;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 角色拦截器回归：
 * 2026-12-05 实测发现 /api/tutors/mine 被 JwtInterceptor 当公开 GET 放行，
 * UserContext.role 为 null，RoleInterceptor 里 `r == role` 拆箱直接 NPE → 500。
 * 这里锁住「未登录/角色缺失必须是 403，不能是 500」。
 */
class RoleInterceptorTest {

    private final RoleInterceptor interceptor = new RoleInterceptor();

    static class Target {
        @RequireRole({UserContext.ROLE_TUTOR})
        public void tutorOnly() {
        }

        public void open() {
        }
    }

    private HandlerMethod handler(String name) throws NoSuchMethodException {
        Target target = new Target();
        return new HandlerMethod(target, Target.class.getMethod(name));
    }

    @AfterEach
    void clear() {
        UserContext.clear();
    }

    @Test
    void roleMissing_shouldBe403_notNpe() throws Exception {
        UserContext.clear();
        BizException ex = assertThrows(BizException.class,
                () -> interceptor.preHandle(null, null, handler("tutorOnly")));
        assertEquals(403, ex.getCode());
    }

    @Test
    void wrongRole_shouldBe403() throws Exception {
        UserContext.set(9L, UserContext.ROLE_STUDENT);
        BizException ex = assertThrows(BizException.class,
                () -> interceptor.preHandle(null, null, handler("tutorOnly")));
        assertEquals(403, ex.getCode());
    }

    @Test
    void rightRole_shouldPass() throws Exception {
        UserContext.set(9L, UserContext.ROLE_TUTOR);
        assertTrue(interceptor.preHandle(null, null, handler("tutorOnly")));
    }

    @Test
    void noAnnotation_shouldPassWithoutContext() throws Exception {
        UserContext.clear();
        assertTrue(interceptor.preHandle(null, null, handler("open")));
    }
}
