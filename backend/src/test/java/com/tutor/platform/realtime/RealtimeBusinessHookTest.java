package com.tutor.platform.realtime;

import com.tutor.platform.common.BizException;
import com.tutor.platform.dto.AnnouncementSaveDTO;
import com.tutor.platform.entity.AnnouncementEntity;
import com.tutor.platform.entity.MessageEntity;
import com.tutor.platform.mapper.AnnouncementMapper;
import com.tutor.platform.mapper.AnnouncementReadMapper;
import com.tutor.platform.mapper.MessageMapper;
import com.tutor.platform.mapper.SubjectMapper;
import com.tutor.platform.mapper.TutorMapper;
import com.tutor.platform.mapper.UserMapper;
import com.tutor.platform.service.impl.AnnouncementServiceImpl;
import com.tutor.platform.service.impl.MessageServiceImpl;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * 业务接入点：MessageServiceImpl.send / recall 与 AnnouncementServiceImpl 的实时事件触发。
 */
class RealtimeBusinessHookTest {

    private MessageMapper messageMapper;
    private RealtimeEventPublisher publisher;
    private MessageServiceImpl messageService;
    private AnnouncementMapper announcementMapper;
    private AnnouncementReadMapper announcementReadMapper;
    private AnnouncementServiceImpl announcementService;

    @BeforeEach
    void setUp() {
        messageMapper = mock(MessageMapper.class);
        publisher = mock(RealtimeEventPublisher.class);
        messageService = new MessageServiceImpl(messageMapper, mock(UserMapper.class),
                mock(TutorMapper.class), mock(SubjectMapper.class), publisher);
        announcementMapper = mock(AnnouncementMapper.class);
        announcementReadMapper = mock(AnnouncementReadMapper.class);
        announcementService = new AnnouncementServiceImpl(announcementMapper, announcementReadMapper, publisher);
    }

    private AnnouncementSaveDTO announcementDto() {
        AnnouncementSaveDTO dto = new AnnouncementSaveDTO();
        dto.setTitle("标题");
        dto.setContent("内容");
        dto.setPinned(0);
        return dto;
    }

    @Test
    @DisplayName("send：私信落库后按 toId 推送 private 事件，携带消息 ID 与发送者")
    void sendPrivatePublishesMessageEvent() {
        when(messageMapper.insert(any(MessageEntity.class))).thenAnswer(inv -> {
            ((MessageEntity) inv.getArgument(0)).setId(123L);
            return 1;
        });

        messageService.send(4L, 5L, 4, "hello");

        ArgumentCaptor<LocalDateTime> timeCaptor = ArgumentCaptor.forClass(LocalDateTime.class);
        verify(publisher).publishMessage(eq(5L), eq(4), eq(123L), eq(4L), timeCaptor.capture());
        assertNotNull(timeCaptor.getValue());
    }

    @Test
    @DisplayName("send：通知 type 1/2/3 同样触发推送（category 由发布器按 type 映射）")
    void sendNoticePublishesMessageEvent() {
        when(messageMapper.insert(any(MessageEntity.class))).thenAnswer(inv -> {
            ((MessageEntity) inv.getArgument(0)).setId(456L);
            return 1;
        });

        messageService.send(0L, 5L, 1, "新预约");
        messageService.send(0L, 5L, 2, "订单状态");
        messageService.send(0L, 5L, 3, "系统通知");

        verify(publisher).publishMessage(eq(5L), eq(1), eq(456L), eq(0L), any(LocalDateTime.class));
        verify(publisher).publishMessage(eq(5L), eq(2), eq(456L), eq(0L), any(LocalDateTime.class));
        verify(publisher).publishMessage(eq(5L), eq(3), eq(456L), eq(0L), any(LocalDateTime.class));
    }

    @Test
    @DisplayName("send：落库失败时异常向上抛出，不推送事件")
    void sendFailureDoesNotPublish() {
        when(messageMapper.insert(any(MessageEntity.class))).thenThrow(new RuntimeException("db down"));
        assertThrows(RuntimeException.class, () -> messageService.send(4L, 5L, 4, "hello"));
        verifyNoInteractions(publisher);
    }

    @Test
    @DisplayName("recall：撤回成功后向对端推送 conversation/recall，peerId 为撤回方")
    void recallPublishesRecallEvent() {
        MessageEntity m = new MessageEntity();
        m.setId(9L);
        m.setFromId(4L);
        m.setToId(5L);
        m.setType(4);
        m.setCreateTime(LocalDateTime.now().minusSeconds(10));
        when(messageMapper.selectById(9L)).thenReturn(m);

        messageService.recall(4L, 9L);

        verify(messageMapper).updateById(any(MessageEntity.class));
        ArgumentCaptor<LocalDateTime> timeCaptor = ArgumentCaptor.forClass(LocalDateTime.class);
        verify(publisher).publishRecall(eq(5L), eq(4L), timeCaptor.capture());
        assertNotNull(timeCaptor.getValue());
    }

    @Test
    @DisplayName("recall：已撤回/超时/越权/非私信均不推送")
    void recallRejectedOrNoopDoesNotPublish() {
        MessageEntity already = new MessageEntity();
        already.setId(1L);
        already.setFromId(4L);
        already.setToId(5L);
        already.setType(4);
        already.setRecalled(1);
        when(messageMapper.selectById(1L)).thenReturn(already);
        messageService.recall(4L, 1L);

        MessageEntity old = new MessageEntity();
        old.setId(2L);
        old.setFromId(4L);
        old.setToId(5L);
        old.setType(4);
        old.setRecalled(0);
        old.setCreateTime(LocalDateTime.now().minusMinutes(3));
        when(messageMapper.selectById(2L)).thenReturn(old);
        assertThrows(BizException.class, () -> messageService.recall(4L, 2L));

        MessageEntity others = new MessageEntity();
        others.setId(3L);
        others.setFromId(6L);
        others.setToId(5L);
        others.setType(4);
        when(messageMapper.selectById(3L)).thenReturn(others);
        assertThrows(BizException.class, () -> messageService.recall(4L, 3L));

        verifyNoInteractions(publisher);
    }

    @Test
    @DisplayName("公告更新：已发布公告更新后广播；草稿更新不广播")
    void announcementUpdateBroadcastsOnlyWhenPublished() {
        AnnouncementEntity published = new AnnouncementEntity();
        published.setId(10L);
        published.setStatus(1);
        when(announcementMapper.selectById(10L)).thenReturn(published);

        announcementService.update(10L, announcementDto());

        ArgumentCaptor<LocalDateTime> timeCaptor = ArgumentCaptor.forClass(LocalDateTime.class);
        verify(publisher).publishAnnouncement(eq(10L), timeCaptor.capture());
        assertNotNull(timeCaptor.getValue());

        AnnouncementEntity draft = new AnnouncementEntity();
        draft.setId(11L);
        draft.setStatus(0);
        when(announcementMapper.selectById(11L)).thenReturn(draft);
        announcementService.update(11L, announcementDto());

        AnnouncementEntity nullStatus = new AnnouncementEntity();
        nullStatus.setId(12L);
        nullStatus.setStatus(null);
        when(announcementMapper.selectById(12L)).thenReturn(nullStatus);
        announcementService.update(12L, announcementDto());

        verify(publisher, never()).publishAnnouncement(eq(11L), any());
        verify(publisher, never()).publishAnnouncement(eq(12L), any());
    }

    @Test
    @DisplayName("公告状态变更：改为已发布广播；下线不广播；新建草稿不广播")
    void announcementStatusChangeBroadcastsOnlyWhenPublished() {
        AnnouncementEntity draft = new AnnouncementEntity();
        draft.setId(20L);
        draft.setStatus(0);
        when(announcementMapper.selectById(20L)).thenReturn(draft);

        announcementService.changeStatus(20L, 1);
        verify(publisher).publishAnnouncement(eq(20L), any(LocalDateTime.class));

        AnnouncementEntity published = new AnnouncementEntity();
        published.setId(21L);
        published.setStatus(1);
        when(announcementMapper.selectById(21L)).thenReturn(published);
        announcementService.changeStatus(21L, 0);
        verify(publisher, never()).publishAnnouncement(eq(21L), any());

        when(announcementMapper.insert(any(AnnouncementEntity.class))).thenAnswer(inv -> {
            ((AnnouncementEntity) inv.getArgument(0)).setId(22L);
            return 1;
        });
        announcementService.create(1L, announcementDto());
        verify(publisher, never()).publishAnnouncement(eq(22L), any());
    }

    @Test
    @DisplayName("公告只读/已读/删除操作不广播")
    void announcementReadAndDeleteDoNotBroadcast() {
        AnnouncementEntity published = new AnnouncementEntity();
        published.setId(30L);
        published.setStatus(1);
        when(announcementMapper.selectById(30L)).thenReturn(published);
        announcementService.markRead(4L, 30L);

        AnnouncementEntity toDelete = new AnnouncementEntity();
        toDelete.setId(31L);
        toDelete.setStatus(1);
        when(announcementMapper.selectById(31L)).thenReturn(toDelete);
        announcementService.delete(31L);

        verifyNoInteractions(publisher);
    }

    @Test
    @DisplayName("公告更新落库失败时不广播")
    void announcementUpdateFailureDoesNotBroadcast() {
        AnnouncementEntity published = new AnnouncementEntity();
        published.setId(40L);
        published.setStatus(1);
        when(announcementMapper.selectById(40L)).thenReturn(published);
        doThrow(new RuntimeException("db down")).when(announcementMapper).updateById(any(AnnouncementEntity.class));

        assertThrows(RuntimeException.class, () -> announcementService.update(40L, announcementDto()));
        verify(publisher, never()).publishAnnouncement(anyLong(), any());
        assertEquals(1, published.getStatus());
    }
}
