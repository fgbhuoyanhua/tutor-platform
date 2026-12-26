package com.tutor.platform.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.tutor.platform.common.BatchLoader;
import com.tutor.platform.common.PageParam;
import com.tutor.platform.common.PageResult;
import com.tutor.platform.entity.AppointmentEntity;
import com.tutor.platform.entity.StudyReportEntity;
import com.tutor.platform.entity.SubjectEntity;
import com.tutor.platform.entity.UserEntity;
import com.tutor.platform.mapper.AppointmentMapper;
import com.tutor.platform.mapper.StudyReportMapper;
import com.tutor.platform.mapper.SubjectMapper;
import com.tutor.platform.mapper.UserMapper;
import com.tutor.platform.service.StudyReportService;
import com.tutor.platform.vo.StudyReportSummaryVO;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * 学习报告汇总查询：分页 + 批量回填订单/老师/科目，避免 N+1
 */
@Service
@RequiredArgsConstructor
public class StudyReportServiceImpl implements StudyReportService {

    private final StudyReportMapper reportMapper;
    private final AppointmentMapper appointmentMapper;
    private final UserMapper userMapper;
    private final SubjectMapper subjectMapper;

    @Override
    public PageResult<StudyReportSummaryVO> mine(Long studentId, long page, long size) {
        Page<StudyReportEntity> pageParam = new Page<>(PageParam.normalizePage(page), PageParam.normalizeSize(size));
        IPage<StudyReportEntity> result = reportMapper.selectPage(pageParam,
                new LambdaQueryWrapper<StudyReportEntity>()
                        .eq(StudyReportEntity::getStudentId, studentId)
                        // update_time 为空时按 create_time 倒序，再按 id 倒序保证结果稳定
                        .last("ORDER BY COALESCE(update_time, create_time) DESC, id DESC"));
        List<StudyReportEntity> records = result == null || result.getRecords() == null
                ? new ArrayList<>() : result.getRecords();

        List<Long> orderIds = records.stream().map(StudyReportEntity::getOrderId)
                .filter(Objects::nonNull).distinct().toList();
        Map<Long, AppointmentEntity> orderMap = BatchLoader.load(orderIds,
                appointmentMapper::selectBatchIds, AppointmentEntity::getId);

        List<Long> tutorIds = new ArrayList<>();
        List<Long> subjectIds = new ArrayList<>();
        for (StudyReportEntity r : records) {
            AppointmentEntity o = orderMap.get(r.getOrderId());
            Long tid = o != null && o.getTutorId() != null ? o.getTutorId() : r.getTeacherId();
            if (tid != null) {
                tutorIds.add(tid);
            }
            if (o != null && o.getSubjectId() != null) {
                subjectIds.add(o.getSubjectId());
            }
        }
        Map<Long, UserEntity> userMap = BatchLoader.load(tutorIds, userMapper::selectBatchIds, UserEntity::getId);
        Map<Long, SubjectEntity> subjectMap = BatchLoader.load(subjectIds, subjectMapper::selectBatchIds,
                SubjectEntity::getId);

        List<StudyReportSummaryVO> vos = new ArrayList<>();
        for (StudyReportEntity r : records) {
            AppointmentEntity o = orderMap.get(r.getOrderId());
            Long tutorId = o != null && o.getTutorId() != null ? o.getTutorId() : r.getTeacherId();
            UserEntity tutor = tutorId == null ? null : userMap.get(tutorId);
            Long subjectId = o == null ? null : o.getSubjectId();
            SubjectEntity subject = subjectId == null ? null : subjectMap.get(subjectId);
            vos.add(StudyReportSummaryVO.builder()
                    .id(r.getId())
                    .orderId(r.getOrderId())
                    .orderNo(o == null ? null : o.getOrderNo())
                    .tutorId(tutorId)
                    .tutorName(resolveTutorName(tutor))
                    .subjectId(subjectId)
                    .subjectName(resolveSubjectName(subject))
                    .appointDate(o == null ? null : o.getAppointDate())
                    .timeSlot(o == null ? null : o.getTimeSlot())
                    .status(o == null ? null : o.getStatus())
                    .content(r.getContent())
                    .createTime(r.getCreateTime())
                    .updateTime(r.getUpdateTime())
                    .build());
        }

        PageResult<StudyReportSummaryVO> pr = new PageResult<>();
        pr.setTotal(result == null ? 0L : result.getTotal());
        pr.setPage(pageParam.getCurrent());
        pr.setSize(pageParam.getSize());
        pr.setRecords(vos);
        return pr;
    }

    /** 老师展示名：真实姓名 → 用户名 → 老师 */
    private String resolveTutorName(UserEntity tutor) {
        if (tutor != null) {
            if (tutor.getRealName() != null && !tutor.getRealName().isBlank()) {
                return tutor.getRealName();
            }
            if (tutor.getUsername() != null && !tutor.getUsername().isBlank()) {
                return tutor.getUsername();
            }
        }
        return "老师";
    }

    /** 科目展示名：缺失或空白统一回退「未知科目」 */
    private String resolveSubjectName(SubjectEntity subject) {
        if (subject == null || subject.getName() == null || subject.getName().isBlank()) {
            return "未知科目";
        }
        return subject.getName();
    }
}
