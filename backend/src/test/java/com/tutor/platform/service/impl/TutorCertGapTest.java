package com.tutor.platform.service.impl;

import com.tutor.platform.common.BizException;
import com.tutor.platform.common.CacheEvictor;
import com.tutor.platform.mapper.TutorCertMapper;
import com.tutor.platform.mapper.TutorMapper;
import com.tutor.platform.mapper.UserMapper;
import com.tutor.platform.service.MessageService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.web.multipart.MultipartFile;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class TutorCertGapTest {

    @Test
    @DisplayName("upload：file.isEmpty 为 false 但 size=0 仍按空文件拒绝，不落盘")
    void uploadRejectsZeroSizeNonEmptyFlag() {
        TutorCertServiceImpl service = new TutorCertServiceImpl(mock(TutorCertMapper.class),
                mock(TutorMapper.class), mock(UserMapper.class), mock(MessageService.class),
                mock(CacheEvictor.class));
        MultipartFile zero = mock(MultipartFile.class);
        when(zero.isEmpty()).thenReturn(false);
        when(zero.getSize()).thenReturn(0L);

        BizException e = assertThrows(BizException.class, () -> service.upload(2L, zero));

        assertEquals(400, e.getCode());
        assertEquals("请选择要上传的证明文件", e.getMessage());
    }
}