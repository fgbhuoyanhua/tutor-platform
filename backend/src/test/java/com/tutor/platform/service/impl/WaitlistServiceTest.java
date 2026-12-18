package com.tutor.platform.service.impl;

import com.tutor.platform.common.BizException;
import com.tutor.platform.config.WaitlistProperties;
import com.tutor.platform.dto.WaitlistCreateDTO;
import com.tutor.platform.entity.TutorEntity;
import com.tutor.platform.entity.UserEntity;
import com.tutor.platform.entity.WaitlistEntity;
import com.tutor.platform.mapper.AppointmentMapper;
import com.tutor.platform.mapper.SubjectMapper;
import com.tutor.platform.mapper.TutorMapper;
import com.tutor.platform.mapper.UserMapper;
import com.tutor.platform.mapper.WaitlistMapper;
import com.tutor.platform.service.MessageService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * 候补队列单测：加入校验、取消权限与状态、队首通知（条件更新防重复）、过期顺延。
 */
class WaitlistServiceTest {

    private WaitlistMapper waitlistMapper;
    private AppointmentMapper appointmentMapper;
    private TutorMapper tutorMapper;
    private UserMapper userMapper;
    private SubjectMapper subjectMapper;
    private MessageService messageService;
    private WaitlistServiceImpl service;

    private static final Long STUDENT_ID = 4L;
    private static final Long TUTOR_USER_ID = 2L;
    private static final Long TUTOR_ID = 1L;

    @BeforeEach
    void setUp() {
        waitlistMapper = mock(WaitlistMapper.class);
        appointmentMapper = mock(AppointmentMapper.class);
        tutorMapper = mock(TutorMapper.class);
        userMapper = mock(UserMapper.class);
        subjectMapper = mock(SubjectMapper.class);
        messageService = mock(MessageService.class);
        WaitlistProperties props = new WaitlistProperties();
        service = new WaitlistServiceImpl(waitlistMapper, appointmentMapper, tutorMapper,
                userMapper, subjectMapper, messageService, props);
    }

    private TutorEntity tutor(int status) {
        TutorEntity t = new TutorEntity();
        t.setId(TUTOR_ID);
        t.setUserId(TUTOR_USER_ID);
        t.setStatus(status);
        return t;
    }

    private WaitlistCreateDTO dto() {
        WaitlistCreateDTO d = new WaitlistCreateDTO();
        d.setTutorId(TUTOR_ID);
        d.setAppointDate(LocalDate.now().plusDays(2));
        d.setTimeSlot("09:00-11:00");
        return d;
    }

    @Test
    @DisplayName("空闲时段不允许候补：400 提示直接下单")
    void joinRejectsFreeSlot() {
        when(tutorMapper.selectById(TUTOR_ID)).thenReturn(tutor(1));
        when(appointmentMapper.countConflict(eq(TUTOR_USER_ID), any(LocalDate.class), eq("09:00-11:00"))).thenReturn(0L);
        BizException e = assertThrows(BizException.class, () -> service.join(STUDENT_ID, dto()));
        assertEquals(400, e.getCode());
        assertTrue(e.getMessage().contains("无需候补"));
        verify(waitlistMapper, never()).insert(any(WaitlistEntity.class));
    }

    @Test
    @DisplayName("重复候补：409")
    void joinRejectsDuplicate() {
        when(tutorMapper.selectById(TUTOR_ID)).thenReturn(tutor(1));
        when(appointmentMapper.countConflict(eq(TUTOR_USER_ID), any(LocalDate.class), anyString())).thenReturn(1L);
        when(appointmentMapper.countStudentConflict(eq(STUDENT_ID), any(LocalDate.class), anyString(), isNull()))
                .thenReturn(0L);
        when(waitlistMapper.countActive(eq(STUDENT_ID), eq(TUTOR_USER_ID), any(LocalDate.class), eq("09:00-11:00")))
                .thenReturn(1L);
        BizException e = assertThrows(BizException.class, () -> service.join(STUDENT_ID, dto()));
        assertEquals(409, e.getCode());
    }

    @Test
    @DisplayName("占用时段候补成功：初始状态 0 等待中")
    void joinSuccess() {
        when(tutorMapper.selectById(TUTOR_ID)).thenReturn(tutor(1));
        when(appointmentMapper.countConflict(eq(TUTOR_USER_ID), any(LocalDate.class), anyString())).thenReturn(1L);
        when(appointmentMapper.countStudentConflict(eq(STUDENT_ID), any(LocalDate.class), anyString(), isNull()))
                .thenReturn(0L);
        when(waitlistMapper.countActive(eq(STUDENT_ID), eq(TUTOR_USER_ID), any(LocalDate.class), anyString()))
                .thenReturn(0L);
        when(waitlistMapper.insert(any(WaitlistEntity.class))).thenAnswer(inv -> {
            WaitlistEntity w = inv.getArgument(0);
            w.setId(1001L);
            assertEquals(0, w.getStatus());
            assertEquals(TUTOR_USER_ID, w.getTutorId());
            return 1;
        });
        assertEquals(1001L, service.join(STUDENT_ID, dto()));
    }

    @Test
    @DisplayName("取消他人候补：403")
    void cancelOthers() {
        WaitlistEntity w = new WaitlistEntity();
        w.setId(5L);
        w.setStudentId(99L);
        w.setStatus(0);
        when(waitlistMapper.selectById(5L)).thenReturn(w);
        BizException e = assertThrows(BizException.class, () -> service.cancel(STUDENT_ID, 5L));
        assertEquals(403, e.getCode());
    }

    @Test
    @DisplayName("已转化/已取消状态不可再取消：400")
    void cancelInvalidStatus() {
        WaitlistEntity w = new WaitlistEntity();
        w.setId(5L);
        w.setStudentId(STUDENT_ID);
        w.setStatus(2);
        when(waitlistMapper.selectById(5L)).thenReturn(w);
        BizException e = assertThrows(BizException.class, () -> service.cancel(STUDENT_ID, 5L));
        assertEquals(400, e.getCode());
    }

    @Test
    @DisplayName("释放时段：只通知第一个成功从等待推进为已通知的候补")
    void onSlotReleasedNotifiesOnlyHead() {
        WaitlistEntity w1 = new WaitlistEntity();
        w1.setId(1L);
        w1.setStudentId(10L);
        WaitlistEntity w2 = new WaitlistEntity();
        w2.setId(2L);
        w2.setStudentId(11L);
        when(appointmentMapper.countConflict(eq(TUTOR_USER_ID), any(LocalDate.class), anyString())).thenReturn(0L);
        when(waitlistMapper.selectWaiting(eq(TUTOR_USER_ID), any(LocalDate.class), eq("09:00-11:00")))
                .thenReturn(List.of(w1, w2));
        UserEntity u = new UserEntity();
        u.setId(TUTOR_USER_ID);
        u.setRealName("王老师");
        when(userMapper.selectById(TUTOR_USER_ID)).thenReturn(u);
        // 第一个被其他线程抢先处理（影响行数 0），第二个成功
        when(waitlistMapper.markNotifiedIfWaiting(eq(1L), any(LocalDateTime.class), any(LocalDateTime.class)))
                .thenReturn(0);
        when(waitlistMapper.markNotifiedIfWaiting(eq(2L), any(LocalDateTime.class), any(LocalDateTime.class)))
                .thenReturn(1);

        service.onSlotReleased(TUTOR_USER_ID, LocalDate.now().plusDays(1), "09:00-11:00");

        verify(messageService, times(1)).send(eq(0L), eq(11L), eq(3), contains("王老师"));
        verify(messageService, never()).send(eq(0L), eq(10L), eq(3), anyString());
    }

    @Test
    @DisplayName("过期扫描：已通知候补置为已过期并尝试顺延下一位")
    void expireOnceMarksExpiredAndCascades() {
        WaitlistEntity w = new WaitlistEntity();
        w.setId(7L);
        w.setStudentId(10L);
        w.setTutorId(TUTOR_USER_ID);
        w.setAppointDate(LocalDate.now());
        w.setTimeSlot("09:00-11:00");
        when(waitlistMapper.selectExpired(any(LocalDateTime.class))).thenReturn(List.of(w));
        when(waitlistMapper.markExpiredIfNotified(7L)).thenReturn(1);
        when(appointmentMapper.countConflict(eq(TUTOR_USER_ID), any(LocalDate.class), anyString())).thenReturn(0L);
        when(waitlistMapper.selectWaiting(eq(TUTOR_USER_ID), any(LocalDate.class), anyString()))
                .thenReturn(List.of());

        assertEquals(1, service.expireOnce(LocalDateTime.now()));
        verify(waitlistMapper).markExpiredIfNotified(7L);
        verify(waitlistMapper).selectWaiting(eq(TUTOR_USER_ID), any(LocalDate.class), eq("09:00-11:00"));
    }
}