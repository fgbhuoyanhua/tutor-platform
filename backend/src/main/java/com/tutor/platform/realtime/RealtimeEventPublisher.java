package com.tutor.platform.realtime;

import com.tutor.platform.config.RealtimeProperties;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * 实时事件发布器：只推送「有新东西，请刷新」的轻量提示，不携带消息正文，不另建消息存储。
 *
 * <p>事务内业务通过 {@code afterCommit} 在提交成功后推送，回滚不推；推送链路任何异常都会被吞掉并记日志，
 * 绝不影响原业务落库、HTTP 返回或既有流程。
 *
 * <p>多实例部署：先投递本实例在线会话，再通过 {@link RealtimeClusterPublisher}（Redis Pub/Sub）广播给其他实例，
 * 订阅端按 origin 实例标识跳过自身消息避免重复；跨实例发布失败只影响其他实例实时刷新，不影响本地投递与业务。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class RealtimeEventPublisher {

    private static final DateTimeFormatter OCCURRED_AT = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss");
    private static final String CATEGORY_PRIVATE = "private";
    private static final String CATEGORY_NOTICE = "notice";

    private final RealtimeProperties properties;
    private final RealtimeSessionRegistry registry;
    private final RealtimeClusterPublisher clusterPublisher;

    /** 私信(type=4) / 站内通知(type=1/2/3) 推送；接收人只取 toId，不把自己的消息推给自己 */
    public void publishMessage(Long toId, Integer type, Long messageId, Long fromId, LocalDateTime occurredAt) {
        if (toId == null || Objects.equals(toId, fromId)) {
            return;
        }
        Map<String, Object> event = new LinkedHashMap<>();
        event.put("type", "message");
        event.put("category", type != null && type == 4 ? CATEGORY_PRIVATE : CATEGORY_NOTICE);
        event.put("messageId", messageId);
        event.put("fromId", fromId == null ? 0L : fromId);
        event.put("occurredAt", format(occurredAt));
        publishAfterCommit(toId, event);
    }

    /** 私信撤回：向会话对端推送 conversation/recall，peerId 为撤回方（对端视角的对方） */
    public void publishRecall(Long toId, Long peerId, LocalDateTime occurredAt) {
        if (toId == null) {
            return;
        }
        Map<String, Object> event = new LinkedHashMap<>();
        event.put("type", "conversation");
        event.put("action", "recall");
        event.put("peerId", peerId);
        event.put("occurredAt", format(occurredAt));
        publishAfterCommit(toId, event);
    }

    /** 公告发布/更新为已发布/状态改为已发布：向全部在线用户广播 */
    public void publishAnnouncement(Long announcementId, LocalDateTime occurredAt) {
        Map<String, Object> event = new LinkedHashMap<>();
        event.put("type", "announcement");
        event.put("announcementId", announcementId);
        event.put("occurredAt", format(occurredAt));
        broadcastAfterCommit(event);
    }

    /** 有事务同步时注册 afterCommit，否则立即推送；无连接/关闭/异常均安全 no-op */
    public void publishAfterCommit(Long uid, Map<String, Object> event) {
        if (!properties.isEnabled() || uid == null || event == null) {
            return;
        }
        runAfterCommit(() -> {
            safeRun(() -> registry.sendToUser(uid, event));
            safeRun(() -> clusterPublisher.publishToUser(uid, event));
        });
    }

    public void broadcastAfterCommit(Map<String, Object> event) {
        if (!properties.isEnabled() || event == null) {
            return;
        }
        runAfterCommit(() -> {
            safeRun(() -> registry.broadcast(event));
            safeRun(() -> clusterPublisher.publishBroadcast(event));
        });
    }

    private void runAfterCommit(Runnable action) {
        safeRun(() -> {
            if (TransactionSynchronizationManager.isSynchronizationActive()) {
                TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                    @Override
                    public void afterCommit() {
                        safeRun(action);
                    }
                });
            } else {
                safeRun(action);
            }
        });
    }

    private void safeRun(Runnable action) {
        try {
            action.run();
        } catch (Exception e) {
            log.warn("实时事件推送失败（已忽略，不影响业务）: {}", e.getMessage());
        }
    }

    private String format(LocalDateTime occurredAt) {
        return (occurredAt == null ? LocalDateTime.now() : occurredAt).format(OCCURRED_AT);
    }
}
