package com.tutor.platform.controller;

import com.tutor.platform.common.BizException;
import com.tutor.platform.common.RateLimitService;
import com.tutor.platform.common.UserContext;
import com.tutor.platform.dto.SendMessageDTO;
import com.tutor.platform.service.MessageService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mock.web.MockHttpServletRequest;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/**
 * 私信接口回归：向自己发私信必须是 4xx 业务异常，
 * 由全局异常处理统一写成 HTTP 400 + body.code=400，不能是 HTTP 200 + body.code=500。
 */
@ExtendWith(MockitoExtension.class)
class MessageControllerTest {

    private static final Long UID = 4L;

    @Mock
    private MessageService messageService;

    @Mock
    private RateLimitService rateLimitService;

    @InjectMocks
    private MessageController controller;

    @BeforeEach
    void setUp() {
        UserContext.set(UID, UserContext.ROLE_STUDENT);
    }

    @AfterEach
    void tearDown() {
        UserContext.clear();
    }

    @Test
    @DisplayName("向自己发私信：抛 400 业务异常，不落库")
    void sendingToSelfIsRejected() {
        SendMessageDTO dto = new SendMessageDTO();
        dto.setToId(UID);
        dto.setContent("hello");

        BizException e = assertThrows(BizException.class,
                () -> controller.send(dto, new MockHttpServletRequest()));

        assertEquals(400, e.getCode());
        assertEquals("不能给自己发消息", e.getMessage());
        verify(messageService, never()).send(anyLong(), anyLong(), anyInt(), anyString());
    }
}