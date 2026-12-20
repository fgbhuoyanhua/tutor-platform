package com.tutor.platform.service.impl;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.tutor.platform.common.BizException;
import com.tutor.platform.common.CacheEvictor;
import com.tutor.platform.dto.CertSubmitDTO;
import com.tutor.platform.entity.TutorCertEntity;
import com.tutor.platform.entity.TutorEntity;
import com.tutor.platform.mapper.TutorCertMapper;
import com.tutor.platform.mapper.TutorMapper;
import com.tutor.platform.mapper.UserMapper;
import com.tutor.platform.service.MessageService;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.dao.DuplicateKeyException;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 老师资格认证单元测试：提交校验、唯一索引冲突转 409、审核通过/驳回、重复审核、重复提交。
 */
class TutorCertServiceTest {

    @BeforeAll
    static void initTableInfo() {
        // LambdaUpdateWrapper 需要 MyBatis-Plus 的实体元数据缓存；纯 Mockito 单测不会启动容器，手动初始化
        MybatisConfiguration configuration = new MybatisConfiguration();
        MapperBuilderAssistant assistant = new MapperBuilderAssistant(configuration, "");
        TableInfoHelper.initTableInfo(assistant, TutorEntity.class);
        TableInfoHelper.initTableInfo(assistant, TutorCertEntity.class);
    }

    private TutorCertMapper tutorCertMapper;
    private TutorMapper tutorMapper;
    private UserMapper userMapper;
    private MessageService messageService;
    private CacheEvictor cacheEvictor;
    private TutorCertServiceImpl service;

    @BeforeEach
    void setUp() {
        tutorCertMapper = mock(TutorCertMapper.class);
        tutorMapper = mock(TutorMapper.class);
        userMapper = mock(UserMapper.class);
        messageService = mock(MessageService.class);
        cacheEvictor = mock(CacheEvictor.class);
        service = new TutorCertServiceImpl(tutorCertMapper, tutorMapper, userMapper, messageService, cacheEvictor);
    }

    private TutorEntity tutor(int certStatus) {
        TutorEntity t = new TutorEntity();
        t.setId(1L);
        t.setUserId(2L);
        t.setCertStatus(certStatus);
        t.setSchool("原学校");
        t.setMajor("原专业");
        t.setGradeLevel("大一");
        return t;
    }

    private CertSubmitDTO validDto() {
        CertSubmitDTO d = new CertSubmitDTO();
        d.setSchool("苏州大学");
        d.setMajor("软件工程");
        d.setGradeLevel("大二");
        d.setCertType(1);
        return d;
    }

    private TutorCertEntity cert(long id, long tutorId, int status) {
        TutorCertEntity c = new TutorCertEntity();
        c.setId(id);
        c.setTutorId(tutorId);
        c.setSchool("苏州大学");
        c.setMajor("软件工程");
        c.setGradeLevel("大二");
        c.setCertType(1);
        c.setStatus(status);
        return c;
    }

    @SuppressWarnings("unchecked")
    private LambdaUpdateWrapper<TutorEntity> captureTutorUpdate() {
        ArgumentCaptor<LambdaUpdateWrapper<TutorEntity>> captor =
                ArgumentCaptor.forClass(LambdaUpdateWrapper.class);
        verify(tutorMapper).update(isNull(), captor.capture());
        return captor.getValue();
    }

    @Test
    @DisplayName("提交：没有家教信息记录的老师返回 400「请先发布家教信息」")
    void submitRejectedWithoutTutorProfile() {
        when(tutorMapper.selectList(any())).thenReturn(List.of());

        BizException e = assertThrows(BizException.class, () -> service.submit(2L, validDto()));

        assertEquals(400, e.getCode());
        assertTrue(e.getMessage().contains("请先发布家教信息"));
        verify(tutorCertMapper, never()).insert(any(TutorCertEntity.class));
    }

    @Test
    @DisplayName("提交：学信网报告类型缺少报告编号返回 400")
    void submitRejectedWhenXuexinReportNoMissing() {
        when(tutorMapper.selectList(any())).thenReturn(List.of(tutor(0)));
        CertSubmitDTO d = validDto();
        d.setCertType(2);
        d.setCertNo("  ");

        BizException e = assertThrows(BizException.class, () -> service.submit(2L, d));

        assertEquals(400, e.getCode());
        assertTrue(e.getMessage().contains("报告编号"));
        verify(tutorCertMapper, never()).insert(any(TutorCertEntity.class));
    }

    @Test
    @DisplayName("提交：并发重复提交由唯一索引兜底，DuplicateKeyException 转 409 而不是 500")
    void submitDuplicatePendingUniqueIndexTo409() {
        when(tutorMapper.selectList(any())).thenReturn(List.of(tutor(0)));
        // 模拟先查后插之间的并发窗口：查重返回 0，但 insert 时唯一索引 uk_cert_pending 冲突
        when(tutorCertMapper.selectCount(any())).thenReturn(0L);
        when(tutorCertMapper.insert(any(TutorCertEntity.class)))
                .thenThrow(new DuplicateKeyException("Duplicate entry for key 'uk_cert_pending'"));

        BizException e = assertThrows(BizException.class, () -> service.submit(2L, validDto()));

        assertEquals(409, e.getCode());
        assertTrue(e.getMessage().contains("待审核"));
        verify(cacheEvictor, never()).evictTutorList();
    }

    @Test
    @DisplayName("提交：已有待审申请时先查后插返回 409")
    void submitDuplicatePendingPrecheckTo409() {
        when(tutorMapper.selectList(any())).thenReturn(List.of(tutor(1)));
        when(tutorCertMapper.selectCount(any())).thenReturn(1L);

        BizException e = assertThrows(BizException.class, () -> service.submit(2L, validDto()));

        assertEquals(409, e.getCode());
        verify(tutorCertMapper, never()).insert(any(TutorCertEntity.class));
    }

    @Test
    @DisplayName("审核通过：申请 status=1，tutor.cert_status=2，院校/专业/年级/认证时间写回 tutor")
    void auditPassWritesTutorProfileAndCertTime() {
        TutorCertEntity c = cert(7L, 2L, 0);
        when(tutorCertMapper.selectById(7L)).thenReturn(c);
        when(tutorMapper.update(any(), any())).thenReturn(1);

        service.audit(7L, true, null, 1L);

        assertEquals(1, c.getStatus(), "申请表应置为通过");
        assertEquals(1L, c.getReviewerId());
        assertNotNull(c.getReviewTime(), "审核时间应有值");
        assertTrue(c.getReviewTime().isBefore(LocalDateTime.now().plusSeconds(1)));

        LambdaUpdateWrapper<TutorEntity> uw = captureTutorUpdate();
        String sqlSet = uw.getSqlSet();
        Map<String, Object> params = uw.getParamNameValuePairs();
        assertTrue(sqlSet.contains("cert_status"));
        assertTrue(sqlSet.contains("school"));
        assertTrue(sqlSet.contains("major"));
        assertTrue(sqlSet.contains("grade_level"));
        assertTrue(sqlSet.contains("cert_time"));
        assertTrue(params.containsValue(2), "tutor.cert_status 应为 2");
        assertTrue(params.containsValue("苏州大学"));
        assertTrue(params.containsValue("软件工程"));
        assertTrue(params.containsValue("大二"));
        assertTrue(params.values().stream().anyMatch(v -> v instanceof LocalDateTime), "cert_time 应有值");

        verify(messageService).send(eq(0L), eq(2L), eq(3), contains("已通过"));
        verify(cacheEvictor).evictTutorList();
    }

    @Test
    @DisplayName("审核驳回：申请 status=2、review_note 有值，tutor 字段不动且 cert_status=3")
    void auditRejectKeepsTutorProfileAndMarksCertStatus3() {
        TutorEntity original = tutor(1);
        TutorCertEntity c = cert(7L, 2L, 0);
        when(tutorCertMapper.selectById(7L)).thenReturn(c);
        when(tutorMapper.update(any(), any())).thenReturn(1);

        service.audit(7L, false, "证明材料不清晰", 1L);

        assertEquals(2, c.getStatus(), "申请表应置为驳回");
        assertEquals("证明材料不清晰", c.getReviewNote());
        assertEquals(1L, c.getReviewerId());
        assertNotNull(c.getReviewTime());

        LambdaUpdateWrapper<TutorEntity> uw = captureTutorUpdate();
        String sqlSet = uw.getSqlSet();
        assertTrue(sqlSet.contains("cert_status"));
        assertFalse(sqlSet.contains("school"), "驳回不应写 school");
        assertFalse(sqlSet.contains("major"), "驳回不应写 major");
        assertFalse(sqlSet.contains("grade_level"), "驳回不应写 grade_level");
        assertFalse(sqlSet.contains("cert_time"), "驳回不应写 cert_time");
        assertTrue(uw.getParamNameValuePairs().containsValue(3), "tutor.cert_status 应为 3");
        assertEquals("原学校", original.getSchool(), "驳回不能改老师原有院校");
        assertEquals("原专业", original.getMajor());
        assertEquals("大一", original.getGradeLevel());

        verify(messageService).send(eq(0L), eq(2L), eq(3), contains("未通过"));
    }

    @Test
    @DisplayName("驳回后重新提交：允许，申请重新回到待审，tutor.cert_status 回到 1")
    void submitAgainAfterRejectSucceeds() {
        // 驳回后老师已有历史记录，但没有待审记录；重新提交应成功
        when(tutorMapper.selectList(any())).thenReturn(List.of(tutor(3)));
        when(tutorCertMapper.selectCount(any())).thenReturn(0L);
        when(tutorCertMapper.insert(any(TutorCertEntity.class))).thenAnswer(invocation -> {
            TutorCertEntity e = invocation.getArgument(0);
            e.setId(101L);
            return 1;
        });
        when(tutorMapper.update(any(), any())).thenReturn(1);

        Long id = service.submit(2L, validDto());

        assertEquals(101L, id);
        ArgumentCaptor<TutorCertEntity> certCaptor = ArgumentCaptor.forClass(TutorCertEntity.class);
        verify(tutorCertMapper).insert(certCaptor.capture());
        assertEquals(0, certCaptor.getValue().getStatus(), "重新提交后申请应为待审");
        LambdaUpdateWrapper<TutorEntity> uw = captureTutorUpdate();
        assertTrue(uw.getSqlSet().contains("cert_status"));
        assertTrue(uw.getParamNameValuePairs().containsValue(1), "重新提交后 tutor.cert_status 应为 1");
    }

    @Test
    @DisplayName("重复审核同一条申请返回 400，且不再改 tutor、不再发消息")
    void auditTwiceRejected400() {
        TutorCertEntity c = cert(7L, 2L, 1);
        when(tutorCertMapper.selectById(7L)).thenReturn(c);

        BizException e = assertThrows(BizException.class, () -> service.audit(7L, true, null, 1L));

        assertEquals(400, e.getCode());
        assertTrue(e.getMessage().contains("已处理"));
        verify(tutorCertMapper, never()).updateById(any(TutorCertEntity.class));
        verify(tutorMapper, never()).update(any(), any());
        verify(messageService, never()).send(any(), any(), any(), any());
    }

    @Test
    @DisplayName("审核不存在的申请返回 404")
    void auditMissingId404() {
        when(tutorCertMapper.selectById(999L)).thenReturn(null);

        BizException e = assertThrows(BizException.class, () -> service.audit(999L, true, null, 1L));

        assertEquals(404, e.getCode());
        verify(tutorCertMapper, never()).updateById(any(TutorCertEntity.class));
        verify(tutorMapper, never()).update(any(), any());
    }

    @Test
    @DisplayName("已认证老师再次提交：允许，状态回到 1，用于院校专业变更")
    void certifiedTutorCanResubmit() {
        when(tutorMapper.selectList(any())).thenReturn(List.of(tutor(2)));
        when(tutorCertMapper.selectCount(any())).thenReturn(0L);
        when(tutorCertMapper.insert(any(TutorCertEntity.class))).thenAnswer(invocation -> {
            TutorCertEntity e = invocation.getArgument(0);
            e.setId(102L);
            return 1;
        });
        when(tutorMapper.update(any(), any())).thenReturn(1);

        Long id = service.submit(2L, validDto());

        assertEquals(102L, id);
        LambdaUpdateWrapper<TutorEntity> uw = captureTutorUpdate();
        assertTrue(uw.getSqlSet().contains("cert_status"));
        assertTrue(uw.getParamNameValuePairs().containsValue(1), "已认证老师重新提交后也应回到待审");
    }

    @Test
    @DisplayName("审核驳回理由超长：review_note 按 varchar(255) 截断，通知文案使用截断后的内容")
    void auditRejectOverlongReasonTruncatedTo255() {
        TutorCertEntity c = cert(7L, 2L, 0);
        when(tutorCertMapper.selectById(7L)).thenReturn(c);
        String longReason = "丙".repeat(300);

        service.audit(7L, false, longReason, 1L);

        assertEquals(255, c.getReviewNote().length());
        assertEquals("丙".repeat(255), c.getReviewNote());
        org.mockito.ArgumentCaptor<String> msgCaptor = org.mockito.ArgumentCaptor.forClass(String.class);
        verify(messageService).send(eq(0L), eq(2L), eq(3), msgCaptor.capture());
        assertTrue(msgCaptor.getValue().contains("原因：" + "丙".repeat(255)));
    }
}
