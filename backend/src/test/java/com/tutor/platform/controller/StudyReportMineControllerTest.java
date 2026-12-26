package com.tutor.platform.controller;

import com.tutor.platform.common.PageResult;
import com.tutor.platform.common.UserContext;
import com.tutor.platform.mapper.AppointmentMapper;
import com.tutor.platform.mapper.StudyReportMapper;
import com.tutor.platform.security.RequireRole;
import com.tutor.platform.service.StudyReportService;
import com.tutor.platform.vo.StudyReportSummaryVO;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.lang.reflect.Method;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 我的学习报告汇总接口：委托当前登录学生 ID，且仅允许学生角色访问。
 */
@ExtendWith(MockitoExtension.class)
class StudyReportMineControllerTest {

    @Mock StudyReportMapper reportMapper;
    @Mock AppointmentMapper appointmentMapper;
    @Mock StudyReportService studyReportService;
    @InjectMocks StudyReportController controller;

    @AfterEach
    void clear() {
        UserContext.clear();
    }

    @Test
    @DisplayName("mine：以当前登录学生 ID 调用服务并透传分页结果")
    void mineDelegatesWithCurrentStudentId() {
        UserContext.set(4L, UserContext.ROLE_STUDENT);
        PageResult<StudyReportSummaryVO> result = new PageResult<>();
        result.setTotal(1);
        result.setPage(1);
        result.setSize(10);
        result.setRecords(List.of(StudyReportSummaryVO.builder().id(1L).tutorName("王老师").build()));
        when(studyReportService.mine(4L, 2L, 10L)).thenReturn(result);

        var resp = controller.mine(2L, 10L);

        assertEquals(200, resp.getCode());
        assertSame(result, resp.getData());
        verify(studyReportService).mine(4L, 2L, 10L);
    }

    @Test
    @DisplayName("mine 必须标注 @RequireRole(ROLE_STUDENT)，老师/管理员不可访问")
    void mineRequiresStudentRole() throws Exception {
        Method m = StudyReportController.class.getMethod("mine", long.class, long.class);
        RequireRole role = m.getAnnotation(RequireRole.class);
        assertNotNull(role, "@RequireRole is required on mine");
        assertEquals(1, role.value().length);
        assertEquals(UserContext.ROLE_STUDENT, role.value()[0]);
    }
}
