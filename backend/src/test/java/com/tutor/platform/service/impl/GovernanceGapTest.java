package com.tutor.platform.service.impl;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.tutor.platform.common.BizException;
import com.tutor.platform.common.CacheEvictor;
import com.tutor.platform.entity.ComplaintEntity;
import com.tutor.platform.entity.TutorEntity;
import com.tutor.platform.entity.TutorViolationEntity;
import com.tutor.platform.mapper.AppointmentMapper;
import com.tutor.platform.mapper.ComplaintMapper;
import com.tutor.platform.mapper.SubjectMapper;
import com.tutor.platform.mapper.TutorMapper;
import com.tutor.platform.mapper.TutorViolationMapper;
import com.tutor.platform.mapper.UserMapper;
import com.tutor.platform.service.MessageService;
import com.tutor.platform.service.PenaltyService;
import com.tutor.platform.vo.ComplaintVO;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.multipart.MultipartFile;

import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class GovernanceGapTest {

    @BeforeAll
    static void initTableInfo() {
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), ""),
                TutorViolationEntity.class);
    }

    @TempDir
    Path tempDir;

    private AppointmentMapper appointmentMapper;
    private TutorMapper tutorMapper;
    private UserMapper userMapper;
    private ComplaintMapper complaintMapper;
    private TutorViolationMapper violationMapper;
    private MessageService messageService;
    private CacheEvictor cacheEvictor;
    private PenaltyService penaltyService;
    private GovernanceServiceImpl service;

    @BeforeEach
    void setUp() {
        appointmentMapper = mock(AppointmentMapper.class);
        tutorMapper = mock(TutorMapper.class);
        userMapper = mock(UserMapper.class);
        subjectMapper = mock(SubjectMapper.class);
        complaintMapper = mock(ComplaintMapper.class);
        violationMapper = mock(TutorViolationMapper.class);
        messageService = mock(MessageService.class);
        cacheEvictor = mock(CacheEvictor.class);
        penaltyService = mock(PenaltyService.class);
        service = new GovernanceServiceImpl(appointmentMapper, tutorMapper, userMapper, subjectMapper,
                complaintMapper, violationMapper, messageService, cacheEvictor, penaltyService);
        ReflectionTestUtils.setField(service, "uploadDir", tempDir.toString());
    }

    private SubjectMapper subjectMapper;

    private ComplaintEntity complaint(Long id, Long complainantId, Long tutorId) {
        ComplaintEntity c = new ComplaintEntity();
        c.setId(id);
        c.setComplainantId(complainantId);
        c.setTutorId(tutorId);
        c.setType(1);
        c.setContent("投诉内容");
        c.setStatus(0);
        return c;
    }

    private TutorViolationEntity violation(Long id, Integer status) {
        TutorViolationEntity v = new TutorViolationEntity();
        v.setId(id);
        v.setTutorId(2L);
        v.setType(1);
        v.setStatus(status);
        v.setReason("原因");
        return v;
    }

    @Test
    @DisplayName("handleComplaint 驳回：说明为 null 或空白均拒绝；合法说明且投诉双方缺失时 VO 回退空串")
    void rejectNoteValidationAndMissingUsers() {
        ComplaintEntity c = complaint(11L, null, null);
        when(complaintMapper.selectById(11L)).thenReturn(c);

        BizException nullNote = assertThrows(BizException.class,
                () -> service.handleComplaint(11L, false, null, null, 1L));
        assertEquals(400, nullNote.getCode());
        assertEquals("驳回投诉需填写处理说明", nullNote.getMessage());
        assertEquals(400, assertThrows(BizException.class,
                () -> service.handleComplaint(11L, false, null, "   ", 1L)).getCode());
        verify(complaintMapper, never()).updateById(any(ComplaintEntity.class));

        ComplaintVO vo = service.handleComplaint(11L, false, null, " 证据不足 ", 1L);

        assertEquals(2, c.getStatus());
        assertEquals("证据不足", c.getHandleNote());
        assertEquals(0, c.getDeductScore());
        assertEquals("", vo.getComplainantName());
        assertEquals("", vo.getTutorName());
        assertNull(vo.getOrderNo());
        verify(userMapper, never()).selectById(any());
        verify(messageService, times(2)).send(eq(0L), isNull(), eq(3), anyString());
    }

    @Test
    @DisplayName("handleComplaint 成立：说明为 null 原样落库；无家教档案时按默认 100 分通知且仍写违规")
    void acceptWithNullNoteAndMissingTutor() {
        ComplaintEntity c = complaint(22L, 4L, 2L);
        when(complaintMapper.selectById(22L)).thenReturn(c);
        when(tutorMapper.selectList(any())).thenReturn(Collections.emptyList());

        ComplaintVO vo = service.handleComplaint(22L, true, null, null, 1L);

        assertEquals(1, c.getStatus());
        assertNull(c.getHandleNote());
        assertEquals(10, c.getDeductScore());
        assertEquals("成立", vo.getStatusLabel());
        verify(violationMapper).insert(any(TutorViolationEntity.class));
        verify(penaltyService).evaluate(eq(2L), any(LocalDateTime.class));
        verify(messageService).send(eq(0L), eq(2L), eq(3), contains("当前信用分 100"));
        verify(cacheEvictor).evictTutorList();
    }

    @Test
    @DisplayName("revokeViolation：原因为 null 拒绝；violations limit 为 null 走默认 100；证据大小 0 拒绝")
    void revokeNullReasonLimitNullAndZeroEvidence() {
        when(violationMapper.selectById(3L)).thenReturn(violation(3L, 1));
        BizException e = assertThrows(BizException.class, () -> service.revokeViolation(3L, null, 1L));
        assertEquals("请填写撤销原因", e.getMessage());
        verify(violationMapper, never()).updateById(any(TutorViolationEntity.class));

        when(violationMapper.selectList(any())).thenReturn(Collections.emptyList());
        assertTrue(service.violations(2L, null).isEmpty());
        ArgumentCaptor<LambdaQueryWrapper<TutorViolationEntity>> cap = ArgumentCaptor.forClass(LambdaQueryWrapper.class);
        verify(violationMapper).selectList(cap.capture());
        assertTrue(cap.getValue().getSqlSegment().contains("LIMIT 100"));

        MultipartFile zero = mock(MultipartFile.class);
        when(zero.isEmpty()).thenReturn(false);
        when(zero.getSize()).thenReturn(0L);
        BizException zeroEx = assertThrows(BizException.class, () -> service.uploadEvidence(4L, zero));
        assertEquals(400, zeroEx.getCode());
        assertEquals("请选择要上传的证据文件", zeroEx.getMessage());
    }
}