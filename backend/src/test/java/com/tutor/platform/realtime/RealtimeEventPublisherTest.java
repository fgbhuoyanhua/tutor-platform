package com.tutor.platform.realtime;

import com.tutor.platform.config.RealtimeProperties;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

class RealtimeEventPublisherTest {

    private RealtimeProperties properties;
    private RealtimeSessionRegistry registry;
    private RealtimeEventPublisher publisher;

    @BeforeEach
    void setUp() {
        properties = new RealtimeProperties();
        registry = mock(RealtimeSessionRegistry.class);
        publisher = new RealtimeEventPublisher(properties, registry);
    }

    @AfterEach
    void tearDown() {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.clearSynchronization();
        }
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> captureSendEvent(long uid) {
        ArgumentCaptor<Map<String, Object>> captor = ArgumentCaptor.forClass(Map.class);
        verify(registry).sendToUser(org.mockito.ArgumentMatchers.eq(uid), captor.capture());
        return captor.getValue();
    }

    @Test
    @DisplayName("publishMessage：私信(type=4) 立即推送 private 事件，接收人只取 toId")
    void publishPrivateMessageImmediately() {
        LocalDateTime at = LocalDateTime.of(2027, 1, 2, 21, 10, 0);
        publisher.publishMessage(5L, 4, 123L, 4L, at);

        Map<String, Object> event = captureSendEvent(5L);
        assertEquals("message", event.get("type"));
        assertEquals("private", event.get("category"));
        assertEquals(123L, event.get("messageId"));
        assertEquals(4L, event.get("fromId"));
        assertEquals("2027-01-02T21:10:00", event.get("occurredAt"));
    }

    @Test
    @DisplayName("publishMessage：通知(type 1/2/3) 归为 notice，fromId 为空按 0，occurredAt 为空补当前时间")
    void publishNoticeMessageCategories() {
        LocalDateTime at = LocalDateTime.of(2027, 1, 2, 21, 10, 0);
        publisher.publishMessage(5L, 1, 1L, 0L, at);
        publisher.publishMessage(5L, 2, 2L, 0L, at);
        publisher.publishMessage(5L, 3, 3L, 0L, at);
        publisher.publishMessage(5L, null, 4L, null, null);

        ArgumentCaptor<Map<String, Object>> captor = ArgumentCaptor.forClass(Map.class);
        verify(registry, times(4)).sendToUser(org.mockito.ArgumentMatchers.eq(5L), captor.capture());
        List<Map<String, Object>> events = captor.getAllValues();
        for (int i = 0; i < 3; i++) {
            assertEquals("message", events.get(i).get("type"));
            assertEquals("notice", events.get(i).get("category"));
        }
        assertEquals("notice", events.get(3).get("category"));
        assertEquals(0L, events.get(3).get("fromId"));
        assertTrue(String.valueOf(events.get(3).get("occurredAt"))
                .matches("\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}"));
    }

    @Test
    @DisplayName("publishMessage：不把自己的消息推给自己，空接收人 no-op")
    void publishMessageSkipsSelfAndNullReceiver() {
        publisher.publishMessage(5L, 4, 1L, 5L, LocalDateTime.now());
        publisher.publishMessage(null, 4, 1L, 5L, LocalDateTime.now());
        verifyNoInteractions(registry);
    }

    @Test
    @DisplayName("publishRecall：向对端推送 conversation/recall 与 peerId")
    void publishRecallEvent() {
        LocalDateTime at = LocalDateTime.of(2027, 1, 2, 21, 10, 0);
        publisher.publishRecall(5L, 4L, at);

        Map<String, Object> event = captureSendEvent(5L);
        assertEquals("conversation", event.get("type"));
        assertEquals("recall", event.get("action"));
        assertEquals(4L, event.get("peerId"));
        assertEquals("2027-01-02T21:10:00", event.get("occurredAt"));

        publisher.publishRecall(null, 4L, at);
        verify(registry, times(1)).sendToUser(anyLong(), anyMap());
    }

    @Test
    @DisplayName("publishAnnouncement：向全部在线用户广播 announcement")
    void publishAnnouncementBroadcasts() {
        LocalDateTime at = LocalDateTime.of(2027, 1, 2, 21, 10, 0);
        publisher.publishAnnouncement(3L, at);

        ArgumentCaptor<Map<String, Object>> captor = ArgumentCaptor.forClass(Map.class);
        verify(registry).broadcast(captor.capture());
        Map<String, Object> event = captor.getValue();
        assertEquals("announcement", event.get("type"));
        assertEquals(3L, event.get("announcementId"));
        assertEquals("2027-01-02T21:10:00", event.get("occurredAt"));
        verify(registry, never()).sendToUser(anyLong(), anyMap());
    }

    @Test
    @DisplayName("事务同步激活：提交前不推送，afterCommit 后才推送")
    void publishAfterCommitDefersUntilCommit() {
        TransactionSynchronizationManager.initSynchronization();
        publisher.publishMessage(5L, 4, 123L, 4L, LocalDateTime.of(2027, 1, 2, 21, 10, 0));
        verifyNoInteractions(registry);

        List<TransactionSynchronization> syncs = TransactionSynchronizationManager.getSynchronizations();
        assertEquals(1, syncs.size());
        syncs.forEach(TransactionSynchronization::afterCommit);

        Map<String, Object> event = captureSendEvent(5L);
        assertEquals("private", event.get("category"));
    }

    @Test
    @DisplayName("事务回滚：不触发 afterCommit，不推送任何事件")
    void rollbackDoesNotPublish() {
        TransactionSynchronizationManager.initSynchronization();
        publisher.publishAnnouncement(9L, LocalDateTime.now());
        verifyNoInteractions(registry);

        List<TransactionSynchronization> syncs = TransactionSynchronizationManager.getSynchronizations();
        syncs.forEach(s -> s.afterCompletion(TransactionSynchronization.STATUS_ROLLED_BACK));

        verify(registry, never()).broadcast(anyMap());
        verify(registry, never()).sendToUser(anyLong(), anyMap());
    }

    @Test
    @DisplayName("通道关闭：所有发布方法 no-op")
    void disabledPublishesNothing() {
        properties.setEnabled(false);
        publisher.publishMessage(5L, 4, 1L, 4L, LocalDateTime.now());
        publisher.publishRecall(5L, 4L, LocalDateTime.now());
        publisher.publishAnnouncement(1L, LocalDateTime.now());
        publisher.publishAfterCommit(5L, Map.of("type", "x"));
        publisher.broadcastAfterCommit(Map.of("type", "x"));
        verifyNoInteractions(registry);
    }

    @Test
    @DisplayName("空参数：publishAfterCommit/broadcastAfterCommit 安全 no-op")
    void nullArgumentsIgnored() {
        publisher.publishAfterCommit(null, Map.of("type", "x"));
        publisher.publishAfterCommit(5L, null);
        publisher.broadcastAfterCommit(null);
        verifyNoInteractions(registry);
    }

    @Test
    @DisplayName("推送异常被吞掉：不影响调用方（含事务提交回调）")
    void registryFailureIsSwallowed() {
        doThrow(new RuntimeException("send failed")).when(registry).sendToUser(anyLong(), anyMap());
        doThrow(new RuntimeException("broadcast failed")).when(registry).broadcast(anyMap());

        assertDoesNotThrow(() -> publisher.publishMessage(5L, 4, 1L, 4L, LocalDateTime.now()));
        assertDoesNotThrow(() -> publisher.publishAnnouncement(1L, LocalDateTime.now()));

        TransactionSynchronizationManager.initSynchronization();
        publisher.publishMessage(5L, 4, 2L, 4L, LocalDateTime.now());
        List<TransactionSynchronization> syncs = TransactionSynchronizationManager.getSynchronizations();
        assertDoesNotThrow(() -> syncs.forEach(TransactionSynchronization::afterCommit));
    }
}
