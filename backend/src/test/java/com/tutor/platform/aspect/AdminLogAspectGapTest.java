package com.tutor.platform.aspect;

import com.tutor.platform.common.UserContext;
import com.tutor.platform.entity.AdminLogEntity;
import com.tutor.platform.mapper.AdminLogMapper;
import com.tutor.platform.mapper.UserMapper;
import com.tutor.platform.security.AdminLog;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.reflect.MethodSignature;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AdminLogAspectGapTest {

    @AfterEach
    void clear() {
        UserContext.clear();
    }

    @Test
    @DisplayName("AdminLogAspect：参数名多于参数值时只绑定实际参数；targetType 为 null 保持 null")
    void parameterNamesLongerThanArgsAndNullTargetType() throws Throwable {
        AdminLogMapper adminLogMapper = mock(AdminLogMapper.class);
        UserMapper userMapper = mock(UserMapper.class);
        ProceedingJoinPoint pjp = mock(ProceedingJoinPoint.class);
        MethodSignature signature = mock(MethodSignature.class);
        AdminLog adminLog = mock(AdminLog.class);

        UserContext.set(3L, UserContext.ROLE_ADMIN);
        when(userMapper.selectById(3L)).thenReturn(null);
        when(pjp.proceed()).thenReturn("result");
        when(pjp.getSignature()).thenReturn(signature);
        when(signature.getParameterNames()).thenReturn(new String[]{"id", "extra"});
        when(pjp.getArgs()).thenReturn(new Object[]{42L});
        when(adminLog.action()).thenReturn("操作");
        when(adminLog.targetType()).thenReturn(null);
        when(adminLog.target()).thenReturn("#id");
        when(adminLog.detail()).thenReturn(null);

        Object result = new AdminLogAspect(adminLogMapper, userMapper).record(pjp, adminLog);

        assertSame("result", result);
        ArgumentCaptor<AdminLogEntity> captor = ArgumentCaptor.forClass(AdminLogEntity.class);
        verify(adminLogMapper).insert(captor.capture());
        AdminLogEntity saved = captor.getValue();
        assertEquals(42L, saved.getTargetId());
        assertNull(saved.getTargetType());
        assertNull(saved.getAdminName());
        assertNull(saved.getDetail());
    }
}