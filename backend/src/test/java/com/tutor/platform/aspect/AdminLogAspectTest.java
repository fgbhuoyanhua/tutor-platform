package com.tutor.platform.aspect;

import com.tutor.platform.common.UserContext;
import com.tutor.platform.entity.AdminLogEntity;
import com.tutor.platform.entity.UserEntity;
import com.tutor.platform.mapper.AdminLogMapper;
import com.tutor.platform.mapper.UserMapper;
import com.tutor.platform.security.AdminLog;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.reflect.MethodSignature;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AdminLogAspectTest {

    @Mock AdminLogMapper adminLogMapper;
    @Mock UserMapper userMapper;
    @Mock ProceedingJoinPoint pjp;
    @Mock MethodSignature signature;
    @Mock AdminLog adminLog;

    @AfterEach
    void clearContext() {
        UserContext.clear();
    }

    @Test
    @DisplayName("AdminLogAspect：成功执行后写入管理员日志，目标 ID 取数字参数，详情超 255 字截断，空 targetType 存 null")
    void recordsAdminLogWithTruncatedDetail() throws Throwable {
        UserContext.set(1L, UserContext.ROLE_ADMIN);
        UserEntity admin = new UserEntity();
        admin.setId(1L);
        admin.setUsername("admin");
        when(userMapper.selectById(1L)).thenReturn(admin);
        when(pjp.getSignature()).thenReturn(signature);
        when(signature.getParameterNames()).thenReturn(new String[]{"id", "name"});
        String longName = "长".repeat(300);
        when(pjp.getArgs()).thenReturn(new Object[]{88L, longName});
        when(pjp.proceed()).thenReturn("result");
        when(adminLog.action()).thenReturn("审核家教");
        when(adminLog.targetType()).thenReturn("   ");
        when(adminLog.target()).thenReturn("#id");
        when(adminLog.detail()).thenReturn("#name");

        Object result = new AdminLogAspect(adminLogMapper, userMapper).record(pjp, adminLog);

        assertSame("result", result);
        ArgumentCaptor<AdminLogEntity> captor = ArgumentCaptor.forClass(AdminLogEntity.class);
        verify(adminLogMapper).insert(captor.capture());
        AdminLogEntity saved = captor.getValue();
        assertEquals(1L, saved.getAdminId());
        assertEquals("admin", saved.getAdminName());
        assertEquals("审核家教", saved.getAction());
        assertNull(saved.getTargetType());
        assertEquals(88L, saved.getTargetId());
        assertNotNull(saved.getDetail());
        assertEquals(255, saved.getDetail().length());
        assertNotNull(saved.getCreateTime());
    }

    @Test
    @DisplayName("AdminLogAspect：未登录不落库；管理员账号缺失时 adminName 为 null，非数字目标与非字符串详情也为 null")
    void skipsWhenNoUserAndHandlesMissingAdminAndNonNumericTarget() throws Throwable {
        UserContext.clear();
        when(pjp.proceed()).thenReturn("ok");
        Object result = new AdminLogAspect(adminLogMapper, userMapper).record(pjp, adminLog);
        assertEquals("ok", result);
        verify(adminLogMapper, never()).insert(any());

        UserContext.set(9L, UserContext.ROLE_ADMIN);
        when(userMapper.selectById(9L)).thenReturn(null);
        when(pjp.getSignature()).thenReturn(signature);
        when(signature.getParameterNames()).thenReturn(null);
        when(pjp.getArgs()).thenReturn(new Object[]{});
        when(adminLog.action()).thenReturn("测试动作");
        when(adminLog.targetType()).thenReturn("user");
        when(adminLog.target()).thenReturn("#id");
        when(adminLog.detail()).thenReturn("");

        new AdminLogAspect(adminLogMapper, userMapper).record(pjp, adminLog);

        ArgumentCaptor<AdminLogEntity> captor = ArgumentCaptor.forClass(AdminLogEntity.class);
        verify(adminLogMapper).insert(captor.capture());
        AdminLogEntity saved = captor.getValue();
        assertNull(saved.getAdminName());
        assertEquals("user", saved.getTargetType());
        assertNull(saved.getTargetId());
        assertNull(saved.getDetail());
    }

    @Test
    @DisplayName("AdminLogAspect：非数字目标 ID 记为 null，字符串详情完整保留")
    void recordsNonNumericTargetAndStringDetail() throws Throwable {
        UserContext.set(9L, UserContext.ROLE_ADMIN);
        when(userMapper.selectById(9L)).thenReturn(null);
        when(pjp.proceed()).thenReturn("ok");
        when(pjp.getSignature()).thenReturn(signature);
        when(signature.getParameterNames()).thenReturn(new String[]{"label"});
        when(pjp.getArgs()).thenReturn(new Object[]{"文本目标"});
        when(adminLog.action()).thenReturn("测试动作");
        when(adminLog.targetType()).thenReturn("user");
        when(adminLog.target()).thenReturn("#label");
        when(adminLog.detail()).thenReturn("#label");

        Object result = new AdminLogAspect(adminLogMapper, userMapper).record(pjp, adminLog);

        assertEquals("ok", result);
        ArgumentCaptor<AdminLogEntity> captor = ArgumentCaptor.forClass(AdminLogEntity.class);
        verify(adminLogMapper).insert(captor.capture());
        assertNull(captor.getValue().getAdminName());
        assertNull(captor.getValue().getTargetId());
        assertEquals("文本目标", captor.getValue().getDetail());
    }

    @Test
    @DisplayName("AdminLogAspect：SpEL 解析异常返回 null；日志落库异常不影响主流程；业务异常原样抛出且不落库")
    void swallowsLogFailuresButPropagatesBusinessException() throws Throwable {
        UserContext.set(1L, UserContext.ROLE_ADMIN);
        when(userMapper.selectById(1L)).thenReturn(null);
        when(pjp.getSignature()).thenReturn(signature);
        when(signature.getParameterNames()).thenReturn(new String[]{"id"});
        when(pjp.getArgs()).thenReturn(new Object[]{1L});
        when(pjp.proceed()).thenReturn("ok");
        when(adminLog.action()).thenReturn("测试");
        when(adminLog.targetType()).thenReturn("");
        when(adminLog.target()).thenReturn("#id");
        when(adminLog.detail()).thenReturn("#missing.foo");
        new AdminLogAspect(adminLogMapper, userMapper).record(pjp, adminLog);
        ArgumentCaptor<AdminLogEntity> captor = ArgumentCaptor.forClass(AdminLogEntity.class);
        verify(adminLogMapper).insert(captor.capture());
        assertNull(captor.getValue().getDetail());

        when(adminLogMapper.insert(any())).thenThrow(new RuntimeException("db fail"));
        when(adminLog.target()).thenReturn(null);
        when(adminLog.detail()).thenReturn(null);
        Object returned = new AdminLogAspect(adminLogMapper, userMapper).record(pjp, adminLog);
        assertEquals("ok", returned);

        when(pjp.proceed()).thenThrow(new IllegalStateException("business fail"));
        IllegalStateException ex = assertThrows(IllegalStateException.class,
                () -> new AdminLogAspect(adminLogMapper, userMapper).record(pjp, adminLog));
        assertEquals("business fail", ex.getMessage());
    }
}