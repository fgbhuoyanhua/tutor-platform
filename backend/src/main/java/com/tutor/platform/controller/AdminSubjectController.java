package com.tutor.platform.controller;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.tutor.platform.common.ApiResponse;
import com.tutor.platform.common.UserContext;
import com.tutor.platform.entity.SubjectEntity;
import com.tutor.platform.mapper.SubjectMapper;
import com.tutor.platform.security.RequireRole;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 管理端科目查询：返回全部科目（含子分类），供科目管理页展示与选择上级分类。
 * 公开接口 GET /api/subjects 仍只返回 parent_id=0 的顶级科目，口径不变。
 */
@Tag(name = "管理员·科目管理")
@RestController
@RequestMapping("/api/admin/subjects")
@RequiredArgsConstructor
public class AdminSubjectController {

    private final SubjectMapper subjectMapper;

    @Operation(summary = "管理端查看全部科目（含子分类，按 sort、id 升序）")
    @GetMapping
    @RequireRole({UserContext.ROLE_ADMIN})
    public ApiResponse<List<SubjectEntity>> listAll() {
        List<SubjectEntity> list = subjectMapper.selectList(new LambdaQueryWrapper<SubjectEntity>()
                .orderByAsc(SubjectEntity::getSort)
                .orderByAsc(SubjectEntity::getId));
        return ApiResponse.ok(list);
    }
}
