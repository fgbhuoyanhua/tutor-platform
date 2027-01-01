package com.tutor.platform.controller;

import com.tutor.platform.common.ApiResponse;
import com.tutor.platform.common.UserContext;
import com.tutor.platform.realtime.RealtimeTicketService;
import com.tutor.platform.vo.RealtimeTicketVO;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class RealtimeControllerTest {

    @Mock
    private RealtimeTicketService realtimeTicketService;

    @InjectMocks
    private RealtimeController controller;

    @BeforeEach
    void setUp() {
        UserContext.set(4L, UserContext.ROLE_STUDENT);
    }

    @AfterEach
    void tearDown() {
        UserContext.clear();
    }

    @Test
    @DisplayName("POST /api/realtime/ticket：按当前登录用户签发并返回 ApiResponse 包装的票据")
    void ticketIssuedForCurrentUser() {
        RealtimeTicketVO vo = new RealtimeTicketVO("random-ticket", 60L);
        when(realtimeTicketService.issue(4L)).thenReturn(vo);

        ApiResponse<RealtimeTicketVO> response = controller.ticket();

        assertEquals(200, response.getCode());
        assertEquals("success", response.getMessage());
        assertSame(vo, response.getData());
        verify(realtimeTicketService).issue(4L);
    }
}
