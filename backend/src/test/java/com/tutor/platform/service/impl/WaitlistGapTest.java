package com.tutor.platform.service.impl;

import com.tutor.platform.common.CacheEvictor;
import com.tutor.platform.entity.UserEntity;
import com.tutor.platform.entity.WaitlistEntity;
import com.tutor.platform.mapper.AppointmentMapper;
import com.tutor.platform.mapper.SubjectMapper;
import com.tutor.platform.mapper.TutorMapper;
import com.tutor.platform.mapper.UserMapper;
import com.tutor.platform.mapper.WaitlistMapper;
import com.tutor.platform.service.MessageService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class WaitlistGapTest {

    @Test
    @DisplayName("cancel：已通知候补取消后时段空闲，顺延通知队首并记录已通知")
    void cancelNotifiedWaitlistReleasesSlotAndNotifiesNext() {
        WaitlistMapper waitlistMapper = mock(WaitlistMapper.class);
        AppointmentMapper appointmentMapper = mock(AppointmentMapper.class);
        UserMapper userMapper = mock(UserMapper.class);
        MessageService messageService = mock(MessageService.class);
        com.tutor.platform.service.TutorAvailabilityService tutorAvailabilityService =
                mock(com.tutor.platform.service.TutorAvailabilityService.class);
        org.mockito.Mockito.lenient().when(tutorAvailabilityService.isAvailable(
                org.mockito.ArgumentMatchers.anyLong(), any(LocalDate.class),
                org.mockito.ArgumentMatchers.anyString())).thenReturn(true);
        WaitlistServiceImpl service = new WaitlistServiceImpl(waitlistMapper, appointmentMapper,
                mock(TutorMapper.class), userMapper, mock(SubjectMapper.class), messageService,
                new com.tutor.platform.config.WaitlistProperties(), tutorAvailabilityService);

        LocalDate date = LocalDate.now().plusDays(1);
        WaitlistEntity notified = new WaitlistEntity();
        notified.setId(5L);
        notified.setStudentId(4L);
        notified.setTutorId(2L);
        notified.setAppointDate(date);
        notified.setTimeSlot("09:00-11:00");
        notified.setStatus(1);
        when(waitlistMapper.selectById(5L)).thenReturn(notified);
        when(waitlistMapper.cancelOwn(5L, 4L)).thenReturn(1);
        when(appointmentMapper.countConflict(2L, date, "09:00-11:00")).thenReturn(0L);

        WaitlistEntity next = new WaitlistEntity();
        next.setId(6L);
        next.setStudentId(9L);
        next.setTutorId(2L);
        next.setAppointDate(date);
        next.setTimeSlot("09:00-11:00");
        next.setStatus(0);
        next.setCreateTime(LocalDateTime.now());
        when(waitlistMapper.selectWaiting(2L, date, "09:00-11:00")).thenReturn(List.of(next));
        UserEntity tutor = new UserEntity();
        tutor.setId(2L);
        tutor.setRealName("张老师");
        when(userMapper.selectById(2L)).thenReturn(tutor);
        when(waitlistMapper.markNotifiedIfWaiting(eq(6L), any(LocalDateTime.class), any(LocalDateTime.class)))
                .thenReturn(1);

        service.cancel(4L, 5L);

        verify(waitlistMapper).markNotifiedIfWaiting(eq(6L), any(LocalDateTime.class), any(LocalDateTime.class));
        verify(messageService).send(eq(0L), eq(9L), eq(3), contains("张老师"));
        verify(messageService).send(eq(0L), eq(9L), eq(3), contains("09:00-11:00"));
    }
}