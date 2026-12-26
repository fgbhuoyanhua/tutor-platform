package com.tutor.platform.service.impl;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.tutor.platform.common.BizException;
import com.tutor.platform.common.CacheEvictor;
import com.tutor.platform.dto.CertSubmitDTO;
import com.tutor.platform.entity.TutorCertEntity;
import com.tutor.platform.entity.TutorEntity;
import com.tutor.platform.entity.UserEntity;
import com.tutor.platform.mapper.TutorCertMapper;
import com.tutor.platform.mapper.TutorMapper;
import com.tutor.platform.mapper.UserMapper;
import com.tutor.platform.service.MessageService;
import com.tutor.platform.vo.TutorCertVO;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;
import org.springframework.core.io.Resource;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.multipart.MultipartFile;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class TutorCertCoverageTest {

    @BeforeAll
    static void initTableInfo() {
        MybatisConfiguration configuration = new MybatisConfiguration();
        MapperBuilderAssistant assistant = new MapperBuilderAssistant(configuration, "");
        TableInfoHelper.initTableInfo(assistant, TutorEntity.class);
        TableInfoHelper.initTableInfo(assistant, TutorCertEntity.class);
    }

    @TempDir
    Path tempDir;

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
        ReflectionTestUtils.setField(service, "uploadDir", tempDir.toString());
    }

    private TutorEntity tutor(Integer certStatus) {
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
        d.setSchool(" 苏州大学 ");
        d.setMajor(" 软件工程 ");
        d.setGradeLevel(" 大二 ");
        d.setCertType(1);
        return d;
    }

    private TutorCertEntity cert(Long id, Long tutorId, Integer type) {
        TutorCertEntity c = new TutorCertEntity();
        c.setId(id);
        c.setTutorId(tutorId);
        c.setSchool("苏州大学");
        c.setMajor("软件工程");
        c.setGradeLevel("大二");
        c.setCertType(type);
        c.setStatus(0);
        return c;
    }

    @Test
    @DisplayName("upload：null/空/超5MB/无扩展名/不支持类型均 400，不落盘")
    void uploadValidationBranches() throws Exception {
        assertEquals(400, assertThrows(BizException.class, () -> service.upload(2L, null)).getCode());
        MockMultipartFile empty = new MockMultipartFile("file", "a.png", "image/png", new byte[0]);
        assertEquals(400, assertThrows(BizException.class, () -> service.upload(2L, empty)).getCode());

        MultipartFile big = mock(MultipartFile.class);
        when(big.isEmpty()).thenReturn(false);
        when(big.getSize()).thenReturn(5L * 1024 * 1024 + 1);
        assertEquals("证明文件不能超过 5MB",
                assertThrows(BizException.class, () -> service.upload(2L, big)).getMessage());

        MultipartFile noName = mock(MultipartFile.class);
        when(noName.isEmpty()).thenReturn(false);
        when(noName.getSize()).thenReturn(10L);
        when(noName.getOriginalFilename()).thenReturn(null);
        assertEquals(400, assertThrows(BizException.class, () -> service.upload(2L, noName)).getCode());

        MultipartFile noExt = mock(MultipartFile.class);
        when(noExt.isEmpty()).thenReturn(false);
        when(noExt.getSize()).thenReturn(10L);
        when(noExt.getOriginalFilename()).thenReturn("pngfile");
        assertEquals(400, assertThrows(BizException.class, () -> service.upload(2L, noExt)).getCode());

        MockMultipartFile txt = new MockMultipartFile("file", "a.txt", "text/plain", new byte[]{1});
        assertEquals("仅支持 JPG、PNG、PDF 格式的证明材料",
                assertThrows(BizException.class, () -> service.upload(2L, txt)).getMessage());
        assertFalse(Files.exists(tempDir.resolve("cert")));
    }

    @Test
    @DisplayName("upload：大写扩展名接受并生成随机文件名落盘到 cert/{userId}，返回接口路径")
    void uploadSuccessWritesFile() throws Exception {
        MockMultipartFile file = new MockMultipartFile("file", "证明.PNG", "image/png",
                "hello-cert".getBytes(StandardCharsets.UTF_8));

        String url = service.upload(2L, file);

        assertTrue(url.startsWith("/api/tutor-cert/file/2/"));
        String name = url.substring("/api/tutor-cert/file/2/".length());
        assertTrue(name.matches("^[a-zA-Z0-9]{8,64}\\.(png|pdf|jpg|jpeg)$"), "文件名应为服务端随机生成");
        assertTrue(name.endsWith(".png"));
        Path saved = tempDir.resolve("cert").resolve("2").resolve(name);
        assertTrue(Files.exists(saved));
        assertArrayEquals("hello-cert".getBytes(StandardCharsets.UTF_8), Files.readAllBytes(saved));
    }

    @Test
    @DisplayName("upload：底层写文件抛 IOException 时返回 500")
    void uploadIoFailureReturns500() throws Exception {
        MultipartFile bad = mock(MultipartFile.class);
        when(bad.isEmpty()).thenReturn(false);
        when(bad.getSize()).thenReturn(10L);
        when(bad.getOriginalFilename()).thenReturn("photo.JPG");
        doThrow(new IOException("disk full")).when(bad).transferTo(any(File.class));

        BizException e = assertThrows(BizException.class, () -> service.upload(2L, bad));
        assertEquals(500, e.getCode());
        assertEquals("证明材料保存失败，请稍后重试", e.getMessage());
    }

    @Test
    @DisplayName("loadFile：参数/文件名格式不合法 404；非本人非管理员 403；本人与管理员可读，不存在 404")
    void loadFileBranches() throws Exception {
        assertEquals(404, assertThrows(BizException.class,
                () -> service.loadFile(2L, 1, null, "abcd1234.png")).getCode());
        assertEquals(404, assertThrows(BizException.class,
                () -> service.loadFile(2L, 1, 2L, null)).getCode());
        assertEquals(404, assertThrows(BizException.class,
                () -> service.loadFile(2L, 1, 2L, "   ")).getCode());
        assertEquals(404, assertThrows(BizException.class,
                () -> service.loadFile(2L, 1, 2L, "../abcd1234.png")).getCode());
        assertEquals(404, assertThrows(BizException.class,
                () -> service.loadFile(2L, 1, 2L, "short.png")).getCode());

        Path dir = tempDir.resolve("cert").resolve("2");
        Files.createDirectories(dir);
        Path real = dir.resolve("abcd1234.png");
        Files.writeString(real, "certificate");

        assertEquals(403, assertThrows(BizException.class,
                () -> service.loadFile(3L, 1, 2L, "abcd1234.png")).getCode());
        assertEquals(403, assertThrows(BizException.class,
                () -> service.loadFile(3L, null, 2L, "abcd1234.png")).getCode());

        Resource own = service.loadFile(2L, 1, 2L, "abcd1234.png");
        assertTrue(own.exists());
        assertEquals("certificate", Files.readString(own.getFile().toPath()));
        Resource admin = service.loadFile(99L, 3, 2L, "abcd1234.png");
        assertTrue(admin.exists());

        assertEquals(404, assertThrows(BizException.class,
                () -> service.loadFile(2L, 1, 2L, "missing12.png")).getCode());
    }

    @Test
    @DisplayName("my：无家教/无申请返回空资料；有家教无申请保留认证状态；有申请映射字段与未脱敏手机号")
    void myBranchesAndToVo() {
        when(tutorMapper.selectList(any())).thenReturn(List.of());
        when(tutorCertMapper.selectList(any())).thenReturn(List.of());
        TutorCertVO none = service.my(2L);
        assertEquals(2L, none.getTutorId());
        assertEquals(0, none.getCertStatus());
        assertNull(none.getSchool());
        assertNull(none.getMajor());
        assertNull(none.getGradeLevel());

        when(tutorMapper.selectList(any())).thenReturn(List.of(tutor(null)));
        TutorCertVO nullStatus = service.my(2L);
        assertEquals(0, nullStatus.getCertStatus());
        assertEquals("原学校", nullStatus.getSchool());
        assertEquals("原专业", nullStatus.getMajor());
        assertEquals("大一", nullStatus.getGradeLevel());

        when(tutorMapper.selectList(any())).thenReturn(List.of(tutor(2)));
        when(tutorCertMapper.selectList(any())).thenReturn(List.of(cert(7L, 2L, 1)));
        UserEntity user = new UserEntity();
        user.setId(2L);
        user.setRealName("王老师");
        user.setPhone("13812345678");
        when(userMapper.selectById(2L)).thenReturn(user);
        TutorCertVO vo = service.my(2L);
        assertEquals(7L, vo.getId());
        assertEquals(2, vo.getCertStatus());
        assertEquals("王老师", vo.getTutorName());
        assertEquals("13812345678", vo.getPhone(), "本人查看不脱敏");
        assertEquals("学生证", vo.getCertTypeLabel());

        Integer[] types = {1, 2, 3, 4, 5, 6, null};
        String[] labels = {"学生证", "学信网在线验证报告", "校园卡", "校园邮箱", "其他", "未知", "未知"};
        for (int i = 0; i < types.length; i++) {
            when(tutorCertMapper.selectList(any())).thenReturn(List.of(cert(8L, 2L, types[i])));
            assertEquals(labels[i], service.my(2L).getCertTypeLabel());
        }

        clearInvocations(userMapper);
        TutorCertEntity orphan = cert(9L, null, 3);
        when(tutorCertMapper.selectList(any())).thenReturn(List.of(orphan));
        TutorCertVO orphanVo = service.my(2L);
        assertEquals("校园卡", orphanVo.getCertTypeLabel());
        assertNull(orphanVo.getTutorName());
        assertNull(orphanVo.getPhone());
        verifyNoInteractions(userMapper);
    }

    @Test
    @DisplayName("pendingList：空列表不查用户；缺失用户/空 tutorId 回退 null；手机号脱敏；certStatus 固定 1")
    void pendingListBranches() {
        when(tutorCertMapper.selectList(any())).thenReturn(List.of());
        assertTrue(service.pendingList().isEmpty());
        verifyNoInteractions(userMapper);

        TutorCertEntity c1 = cert(1L, 2L, 2);
        TutorCertEntity c2 = cert(2L, null, 4);
        TutorCertEntity c3 = cert(3L, 3L, null);
        when(tutorCertMapper.selectList(any())).thenReturn(List.of(c1, c2, c3));
        UserEntity user = new UserEntity();
        user.setId(2L);
        user.setRealName("王老师");
        user.setPhone("13800001111");
        when(userMapper.selectBatchIds(any())).thenReturn(List.of(user));

        List<TutorCertVO> list = service.pendingList();
        assertEquals(3, list.size());
        assertEquals("王老师", list.get(0).getTutorName());
        assertEquals("138****1111", list.get(0).getPhone());
        assertEquals(1, list.get(0).getCertStatus());
        assertEquals("学信网在线验证报告", list.get(0).getCertTypeLabel());
        assertNull(list.get(1).getTutorName());
        assertNull(list.get(1).getPhone());
        assertEquals("校园邮箱", list.get(1).getCertTypeLabel());
        assertNull(list.get(2).getTutorName());
        assertNull(list.get(2).getPhone());
        assertEquals("未知", list.get(2).getCertTypeLabel());
    }

    @Test
    @DisplayName("audit：status 为 null 返回 400；驳回空理由使用默认文案；消息发送失败不影响审核")
    void auditNullStatusDefaultReasonAndMessageFailure() {
        TutorCertEntity nullStatus = cert(1L, 2L, 1);
        nullStatus.setStatus(null);
        when(tutorCertMapper.selectById(1L)).thenReturn(nullStatus);
        assertEquals("该认证申请已处理，不能重复审核",
                assertThrows(BizException.class, () -> service.audit(1L, true, null, 1L)).getMessage());
        verify(tutorCertMapper, never()).updateById(any(TutorCertEntity.class));

        TutorCertEntity c = cert(7L, 2L, 0);
        when(tutorCertMapper.selectById(7L)).thenReturn(c);
        doThrow(new RuntimeException("mq down")).when(messageService)
                .send(eq(0L), eq(2L), eq(3), any(String.class));
        service.audit(7L, false, "   ", 1L);
        assertEquals(2, c.getStatus());
        assertEquals("证明材料不清晰，请重新提交", c.getReviewNote());
        verify(tutorCertMapper).updateById(c);
        verify(tutorMapper).update(isNull(), any());
        verify(cacheEvictor).evictTutorList();
    }

    @Test
    @DisplayName("submit：dto 为空 400")
    void submitNullDto() {
        assertEquals("提交内容不能为空",
                assertThrows(BizException.class, () -> service.submit(2L, null)).getMessage());
    }

    @Test
    @DisplayName("submit validate：院校/专业/年级/类型/编号/说明/路径逐项非法均 400 且不写库")
    void submitValidateAllBranches() {
        when(tutorMapper.selectList(any())).thenReturn(List.of(tutor(0)));

        CertSubmitDTO d1 = validDto();
        d1.setSchool(" ");
        assertInvalid(d1, "就读院校不能为空且不超过100字");
        CertSubmitDTO d2 = validDto();
        d2.setSchool("字".repeat(101));
        assertInvalid(d2, "就读院校不能为空且不超过100字");
        CertSubmitDTO d3 = validDto();
        d3.setMajor(null);
        assertInvalid(d3, "专业不能为空且不超过100字");
        CertSubmitDTO d4 = validDto();
        d4.setMajor("字".repeat(101));
        assertInvalid(d4, "专业不能为空且不超过100字");
        CertSubmitDTO d5 = validDto();
        d5.setGradeLevel(" ");
        assertInvalid(d5, "年级不能为空且不超过20字");
        CertSubmitDTO d6 = validDto();
        d6.setGradeLevel("字".repeat(21));
        assertInvalid(d6, "年级不能为空且不超过20字");
        CertSubmitDTO d7 = validDto();
        d7.setCertType(null);
        assertInvalid(d7, "证明类型不合法");
        CertSubmitDTO d8 = validDto();
        d8.setCertType(0);
        assertInvalid(d8, "证明类型不合法");
        CertSubmitDTO d9 = validDto();
        d9.setCertType(6);
        assertInvalid(d9, "证明类型不合法");
        CertSubmitDTO d10 = validDto();
        d10.setCertType(2);
        d10.setCertNo(null);
        assertInvalid(d10, "学信网在线验证报告需填写报告编号");
        CertSubmitDTO d11 = validDto();
        d11.setCertNo("1".repeat(65));
        assertInvalid(d11, "证明编号不能超过64字");
        CertSubmitDTO d12 = validDto();
        d12.setNote("字".repeat(501));
        assertInvalid(d12, "补充说明不能超过500字");
        CertSubmitDTO d13 = validDto();
        d13.setCertUrl("http://evil.com/a.png");
        assertInvalid(d13, "证明文件路径不合法");
        CertSubmitDTO d14 = validDto();
        d14.setCertUrl("/api/tutor-cert/file/2/" + "a".repeat(250) + ".png");
        assertInvalid(d14, "证明文件路径不合法");
        verify(tutorCertMapper, never()).insert(any(TutorCertEntity.class));
    }

    private void assertInvalid(CertSubmitDTO dto, String expectedMessage) {
        BizException e = assertThrows(BizException.class, () -> service.submit(2L, dto));
        assertEquals(400, e.getCode());
        assertEquals(expectedMessage, e.getMessage());
    }

    @Test
    @DisplayName("submit 成功：可选字段空白转 null，查询待审为 null 视作无待审，字段 trim 后写库并清缓存")
    void submitSuccessFieldTrimAndNullPending() {
        when(tutorMapper.selectList(any())).thenReturn(List.of(tutor(3)));
        when(tutorCertMapper.selectCount(any())).thenReturn(null);
        when(tutorCertMapper.insert(any(TutorCertEntity.class))).thenAnswer(inv -> {
            TutorCertEntity e = inv.getArgument(0);
            e.setId(77L);
            return 1;
        });
        CertSubmitDTO d = validDto();
        d.setCertType(2);
        d.setCertNo("  XUE-123  ");
        d.setCertUrl(" /api/tutor-cert/file/2/abcd1234.png ");
        d.setNote(" 请审核 ");

        assertEquals(77L, service.submit(2L, d));
        ArgumentCaptor<TutorCertEntity> captor = ArgumentCaptor.forClass(TutorCertEntity.class);
        verify(tutorCertMapper).insert(captor.capture());
        TutorCertEntity saved = captor.getValue();
        assertEquals(2L, saved.getTutorId());
        assertEquals("苏州大学", saved.getSchool());
        assertEquals("软件工程", saved.getMajor());
        assertEquals("大二", saved.getGradeLevel());
        assertEquals(2, saved.getCertType());
        assertEquals("XUE-123", saved.getCertNo());
        assertEquals("/api/tutor-cert/file/2/abcd1234.png", saved.getCertUrl());
        assertEquals("请审核", saved.getNote());
        assertEquals(0, saved.getStatus());
        assertNotNull(saved.getCreateTime());
        verify(tutorMapper).update(isNull(), any());
        verify(cacheEvictor).evictTutorList();

        doAnswer(inv -> {
            TutorCertEntity e = inv.getArgument(0);
            e.setId(78L);
            return 1;
        }).when(tutorCertMapper).insert(any(TutorCertEntity.class));
        CertSubmitDTO minimal = validDto();
        minimal.setCertNo("  ");
        minimal.setNote("");
        minimal.setCertUrl("   ");
        service.submit(2L, minimal);
        ArgumentCaptor<TutorCertEntity> captor2 = ArgumentCaptor.forClass(TutorCertEntity.class);
        verify(tutorCertMapper, org.mockito.Mockito.times(2)).insert(captor2.capture());
        TutorCertEntity saved2 = captor2.getAllValues().get(1);
        assertNull(saved2.getCertNo());
        assertNull(saved2.getNote());
        assertNull(saved2.getCertUrl());
    }
}