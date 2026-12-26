package com.tutor.platform.controller;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.tutor.platform.common.ApiResponse;
import com.tutor.platform.common.UserContext;
import com.tutor.platform.entity.SubjectEntity;
import com.tutor.platform.mapper.SubjectMapper;
import com.tutor.platform.security.RequireRole;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;

import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@SuppressWarnings({"unchecked", "rawtypes"})
class AdminSubjectControllerTest {

    @Mock
    private SubjectMapper subjectMapper;

    @Test
    @DisplayName("管理端科目全量列表：返回全部科目并限定管理员角色、按 sort/id 升序")
    void listAllReturnsSubjectsAndRequiresAdmin() throws Exception {
        AdminSubjectController controller = new AdminSubjectController(subjectMapper);
        com.baomidou.mybatisplus.core.metadata.TableInfoHelper.initTableInfo(
                new org.apache.ibatis.builder.MapperBuilderAssistant(
                        new com.baomidou.mybatisplus.core.MybatisConfiguration(), ""),
                SubjectEntity.class);
        SubjectEntity top = new SubjectEntity();
        top.setId(1L);
        top.setName("数学");
        top.setParentId(0L);
        top.setSort(1);
        SubjectEntity child = new SubjectEntity();
        child.setId(7L);
        child.setName("小学数学");
        child.setParentId(1L);
        child.setSort(1);
        List<SubjectEntity> expected = Arrays.asList(top, child);
        when(subjectMapper.selectList(any(LambdaQueryWrapper.class))).thenReturn(expected);

        ApiResponse<List<SubjectEntity>> resp = controller.listAll();
        assertEquals(200, resp.getCode());
        assertEquals(expected, resp.getData());
        ArgumentCaptor<LambdaQueryWrapper<SubjectEntity>> captor =
                ArgumentCaptor.forClass(LambdaQueryWrapper.class);
        verify(subjectMapper).selectList(captor.capture());
        String sqlSegment = captor.getValue().getSqlSegment();
        assertNotNull(sqlSegment);
        org.junit.jupiter.api.Assertions.assertTrue(sqlSegment.contains("sort"));
        org.junit.jupiter.api.Assertions.assertTrue(sqlSegment.contains("id"));

        Method method = AdminSubjectController.class.getMethod("listAll");
        RequireRole require = method.getAnnotation(RequireRole.class);
        assertNotNull(require);
        assertEquals(List.of(UserContext.ROLE_ADMIN),
                Arrays.stream(require.value()).boxed().toList());
        assertNotNull(method.getAnnotation(GetMapping.class));
        assertEquals("/api/admin/subjects",
                AdminSubjectController.class.getAnnotation(RequestMapping.class).value()[0]);
    }
}
