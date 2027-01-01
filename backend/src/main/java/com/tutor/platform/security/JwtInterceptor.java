package com.tutor.platform.security;

import com.tutor.platform.common.BizException;
import com.tutor.platform.common.UserContext;
import io.jsonwebtoken.Claims;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpMethod;
import org.springframework.stereotype.Component;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.resource.ResourceHttpRequestHandler;

/**
 * JWT 拦截器：统一解析 Authorization 头，写入用户上下文；放行登录/注册/验证码等公开接口
 */
@Component
@RequiredArgsConstructor
public class JwtInterceptor implements HandlerInterceptor {

    private final JwtUtil jwtUtil;
    private final UserStatusCache userStatusCache;

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        if (HttpMethod.OPTIONS.matches(request.getMethod())) {
            return true;
        }
        // 路径匹配不到任何 Controller，也不是静态资源：交给 Spring 走 404，
        // 不能在这里抛 401，否则"资源不存在"会被前端误判成"登录失效"而跳登录页。
        if (missesAllHandlers(handler)) {
            return true;
        }
        // 公开查询接口：家教列表/详情、老师历史评价，无需登录
        // 注意：/api/tutors/income、/api/tutors/my-students、/api/tutors/availability 是老师私有接口，不能放行
        String uri = request.getRequestURI();
        boolean publicGet = HttpMethod.GET.matches(request.getMethod())
                && !uri.startsWith("/api/tutors/income")
                && !uri.startsWith("/api/tutors/my-students")
                && !uri.startsWith("/api/tutors/dashboard")
                // /api/tutors/mine 必须带 token 才能知道"我是谁"，不能当公开详情放行
                && !uri.startsWith("/api/tutors/mine")
                // 教师可授课时间：GET /api/tutors/availability 为老师私有；公开查询 /api/tutors/{id}/available-slots 不受影响
                && !uri.startsWith("/api/tutors/availability")
                && (uri.equals("/api/tutors") || uri.startsWith("/api/tutors/")
                || uri.equals("/api/evaluations/tutor/") || uri.startsWith("/api/evaluations/tutor/")
                // 系统公告：公开只读（仅已发布），管理端 /api/admin/announcements 不受影响
                || uri.equals("/api/announcements") || uri.startsWith("/api/announcements/")
                || uri.equals("/api/messages/admin-contact"));
        if (publicGet) {
            // 公告接口公开可读，但带有效 token 时解析当前用户，用于返回 isRead / unread-count
            if (uri.startsWith("/api/announcements")) {
                trySetContext(request.getHeader("Authorization"));
            }
            return true;
        }
        String auth = request.getHeader("Authorization");
        // 图片/材料/证据用 <img src> 或小程序 image 加载时无法带 Authorization 头；
        // 仅对这些读取接口允许 ?token=，仍然要求 JWT 有效与归属/管理员权限。
        if ((auth == null || !auth.startsWith("Bearer "))
                && HttpMethod.GET.matches(request.getMethod())
                && (uri.startsWith("/api/users/avatar/")
                    || uri.startsWith("/api/tutor-cert/file/")
                    || uri.startsWith("/api/complaints/evidence/"))) {
            String queryToken = request.getParameter("token");
            if (queryToken != null && !queryToken.isEmpty()) {
                auth = "Bearer " + queryToken;
            }
        }
        if (auth == null || !auth.startsWith("Bearer ")) {
            throw new BizException(401, "未登录或登录已过期");
        }
        Claims claims = jwtUtil.parseToken(auth.substring(7));
        Long uid = claims.get("uid", Long.class);
        // JWT 签发后本身不可撤销：必须每次确认账号当前仍然可用，
        // 否则管理员禁用 / 违规冻结 / 永久封禁后，旧 token 还能继续用满 7 天。
        // 状态与令牌版本走 60 秒 Redis 缓存，状态/改密变更处会主动清缓存（见 UserStatusCache 注释）。
        UserStatusCache.AuthSnapshot snapshot = userStatusCache.getSnapshot(uid);
        if (snapshot == null) {
            throw new BizException(401, "账号不存在或登录状态无效，请重新登录");
        }
        if (snapshot.status() != 1) {
            throw new BizException(403, "账号已被禁用或冻结，请联系管理员");
        }
        // 改密/密保找回/管理员重置密码会让 token_version 自增，旧 token 版本不一致立即 401
        if (snapshot.tokenVersion() != jwtUtil.getTokenVersion(claims)) {
            throw new BizException(401, "登录状态已失效，请重新登录");
        }
        UserContext.set(uid, claims.get("role", Integer.class));
        return true;
    }

    /** 公开接口的可选登录态解析：token 无效或账号禁用时静默忽略，不阻断公开访问 */
    private void trySetContext(String auth) {
        if (auth == null || !auth.startsWith("Bearer ")) {
            return;
        }
        try {
            Claims claims = jwtUtil.parseToken(auth.substring(7));
            Long uid = claims.get("uid", Long.class);
            if (uid == null) {
                return;
            }
            UserStatusCache.AuthSnapshot snapshot = userStatusCache.getSnapshot(uid);
            if (snapshot != null && snapshot.status() == 1
                    && snapshot.tokenVersion() == jwtUtil.getTokenVersion(claims)) {
                UserContext.set(uid, claims.get("role", Integer.class));
            }
        } catch (Exception ignored) {
            // 公开接口不因坏 token 失败
        }
    }

    /**
     * 判断当前请求是否没有匹配到任何接口。
     *
     * <p>Spring 找不到 handler 时会交给 {@code ResourceHttpRequestHandler} 处理，再由
     * {@code NoResourceFoundException} 统一转 404。这类请求必须先放行，
     * 否则拦截器会先抛 401，把 404 吃掉。
     */
    private boolean missesAllHandlers(Object handler) {
        if (handler instanceof HandlerMethod) {
            return false;
        }
        return handler instanceof ResourceHttpRequestHandler;
    }

    @Override
    public void afterCompletion(HttpServletRequest request, HttpServletResponse response, Object handler, Exception ex) {
        UserContext.clear();
    }
}
