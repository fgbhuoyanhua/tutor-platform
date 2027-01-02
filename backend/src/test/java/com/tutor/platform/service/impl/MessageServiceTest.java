package com.tutor.platform.service.impl;

import com.tutor.platform.entity.MessageEntity;
import com.tutor.platform.service.MessageService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 消息服务真实数据库测试：通知（type≠4）与私信（type=4）的边界。
 *
 * <p>用真实 MySQL + {@link Transactional} 回滚，直接查 message 表确认落库结果；
 * 不用 Mockito 只看调用次数，避免“条件写错但 mock 仍通过”。
 */
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.NONE,
        properties = {
                "order.timeout.enabled=false",
                "order.teach-timeout.enabled=false",
                "spring.task.scheduling.enabled=false",
                "app.realtime.enabled=false"
        })
@Transactional
class MessageServiceTest {

    private static final Long STUDENT_ID = 4L;
    private static final Long TUTOR_ID = 2L;
    private static final String MARKER_PREFIX = "IT-MSG-";

    @Autowired
    private MessageService messageService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    @DisplayName("删除已读：只删 type≠4 的通知，type=4 的已读私信必须保留")
    void deleteReadKeepsReadPrivateMessage() {
        String notice1 = marker("del-notice-1");
        String notice2 = marker("del-notice-2");
        String privateMsg = marker("del-private");
        String unreadNotice = marker("del-unread-notice");
        String unreadPrivate = marker("del-unread-private");

        messageService.send(TUTOR_ID, STUDENT_ID, 1, notice1);
        messageService.send(TUTOR_ID, STUDENT_ID, 2, notice2);
        messageService.send(TUTOR_ID, STUDENT_ID, 4, privateMsg);
        messageService.send(TUTOR_ID, STUDENT_ID, 1, unreadNotice);
        messageService.send(TUTOR_ID, STUDENT_ID, 4, unreadPrivate);

        markReadInDb(notice1, notice2, privateMsg);

        messageService.deleteRead(STUDENT_ID);

        assertEquals(1, getDeletedTo(notice1), "已读预约通知对接收方应逻辑删除");
        assertEquals(1, getDeletedTo(notice2), "已读订单通知对接收方应逻辑删除");
        assertEquals(0, getDeletedTo(privateMsg), "type=4 的已读私信不能被全部已读删除");
        assertEquals(0, getDeletedTo(unreadNotice), "未读通知不应被删除");
        assertEquals(0, getDeletedTo(unreadPrivate), "未读私信不应被删除");
        assertFalse(messageService.listByUser(STUDENT_ID).stream()
                .anyMatch(m -> notice1.equals(m.getContent())), "通知列表不再显示已删除通知");
    }

    @Test
    @DisplayName("全部已读：只处理通知 type1/2/3，type=4 私信保持未读")
    void markReadOnlyMarksNotifications() {
        String notice = marker("mark-all-notice");
        String privateMsg = marker("mark-all-private");

        int basePrivateUnread = messageService.unreadCounts(STUDENT_ID).get("privateUnread");
        messageService.send(TUTOR_ID, STUDENT_ID, 1, notice);
        messageService.send(TUTOR_ID, STUDENT_ID, 4, privateMsg);
        assertEquals(0, isReadInDb(notice), "通知初始应为未读");
        assertEquals(0, isReadInDb(privateMsg), "私信初始应为未读");

        messageService.markRead(STUDENT_ID);

        assertEquals(1, isReadInDb(notice), "通知应被全部已读");
        assertEquals(0, isReadInDb(privateMsg), "markRead 不处理私信，私信保持未读");
        Map<String, Integer> counts = messageService.unreadCounts(STUDENT_ID);
        assertEquals(basePrivateUnread + 1, counts.get("privateUnread"), "私信未读单独统计且不被全部已读清掉");
        assertEquals(0, counts.get("noticeUnread"), "通知未读为 0");
    }

    @Test
    @DisplayName("未读数：统计口径包含私信，不是只统计通知")
    void unreadCountIncludesPrivateMessages() {
        int before = messageService.unreadCount(STUDENT_ID);
        String notice = marker("unread-count-notice");
        String privateMsg = marker("unread-count-private");

        messageService.send(TUTOR_ID, STUDENT_ID, 1, notice);
        messageService.send(TUTOR_ID, STUDENT_ID, 4, privateMsg);

        assertEquals(before + 2, messageService.unreadCount(STUDENT_ID),
                "通知和私信都应计入接收方未读数");
        assertEquals(0, isReadInDb(notice));
        assertEquals(0, isReadInDb(privateMsg));
    }

    @ParameterizedTest(name = "type={0}")
    @ValueSource(ints = {1, 2, 3, 4})
    @DisplayName("发消息：type 1预约/2订单/3系统/4私信 均原样落库且初始未读")
    void sendPersistsType(int type) {
        String content = marker("send-type-" + type);

        messageService.send(TUTOR_ID, STUDENT_ID, type, content);

        Map<String, Object> row = jdbcTemplate.queryForMap(
                "SELECT from_id, to_id, type, content, is_read FROM message WHERE content = ?", content);
        assertEquals(TUTOR_ID.longValue(), ((Number) row.get("from_id")).longValue());
        assertEquals(STUDENT_ID.longValue(), ((Number) row.get("to_id")).longValue());
        assertEquals(type, ((Number) row.get("type")).intValue(), "type 必须按传入值落库");
        assertEquals(content, row.get("content"));
        assertEquals(0, ((Number) row.get("is_read")).intValue(), "新消息初始必须是未读");
    }

    @Test
    @DisplayName("越权：不能把别人的消息标记为已读")
    void cannotMarkOthersMessageRead() {
        String content = marker("auth-mark");
        // 发送者是 tutor01，接收者是 student01；tutor01 不是接收方
        messageService.send(TUTOR_ID, STUDENT_ID, 1, content);
        Long messageId = idByContent(content);

        messageService.markOneRead(TUTOR_ID, messageId);
        assertEquals(0, isReadInDb(content), "非接收方标记后仍应保持未读");

        messageService.markOneRead(STUDENT_ID, messageId);
        assertEquals(1, isReadInDb(content), "接收方本人可以标记已读");
    }

    @Test
    @DisplayName("越权：不能删除别人的已读通知")
    void cannotDeleteOthersReadNotification() {
        String content = marker("auth-delete");
        messageService.send(TUTOR_ID, STUDENT_ID, 1, content);
        markReadInDb(content);

        messageService.deleteRead(TUTOR_ID);
        assertEquals(0, getDeletedTo(content), "非接收方删除时不能动别人的通知");

        messageService.deleteRead(STUDENT_ID);
        assertEquals(1, getDeletedTo(content), "接收方本人可以逻辑删除自己的已读通知");
    }

    @Test
    @DisplayName("私信会话：只返回 type=4，不夹带通知；进入对话只把对方私信标已读")
    void conversationOnlyReturnsPrivateAndMarksOnlyPrivate() {
        String privateMsg = marker("conv-private");
        String notice = marker("conv-notice");

        // 学生发给老师：一条私信、一条订单通知
        messageService.send(STUDENT_ID, TUTOR_ID, 4, privateMsg);
        messageService.send(STUDENT_ID, TUTOR_ID, 1, notice);

        List<MessageEntity> conversation = messageService.conversation(TUTOR_ID, STUDENT_ID);

        assertTrue(conversation.stream().anyMatch(m -> privateMsg.equals(m.getContent())),
                "私信应出现在会话记录中");
        assertTrue(conversation.stream().allMatch(m -> Integer.valueOf(4).equals(m.getType())),
                "会话记录只能包含 type=4 私信");
        assertFalse(conversation.stream().anyMatch(m -> notice.equals(m.getContent())),
                "type=1 通知不能夹带进私信会话");
        assertEquals(1, isReadInDb(privateMsg), "进入对话应把对方发来的私信标记已读");
        assertEquals(0, isReadInDb(notice), "通知不能被私信会话的已读逻辑顺带改掉");
    }

    private String marker(String name) {
        return MARKER_PREFIX + name + "-" + System.nanoTime();
    }

    private Long idByContent(String content) {
        return jdbcTemplate.queryForObject(
                "SELECT id FROM message WHERE content = ?", Long.class, content);
    }

    private int isReadInDb(String content) {
        Number value = jdbcTemplate.queryForObject(
                "SELECT is_read FROM message WHERE content = ?", Number.class, content);
        return value == null ? -1 : value.intValue();
    }

    private int getDeletedTo(String content) {
        Number value = jdbcTemplate.queryForObject(
                "SELECT deleted_to FROM message WHERE content = ?", Number.class, content);
        return value == null ? -1 : value.intValue();
    }

    private long countByContent(String content) {
        Long count = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM message WHERE content = ?", Long.class, content);
        return count == null ? 0 : count;
    }

    private void markReadInDb(String... contents) {
        for (String content : contents) {
            jdbcTemplate.update("UPDATE message SET is_read = 1 WHERE content = ?", content);
        }
    }
}
