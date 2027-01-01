package com.tutor.platform.service.impl;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.tutor.platform.entity.MessageEntity;
import com.tutor.platform.entity.TutorEntity;
import com.tutor.platform.entity.UserEntity;
import com.tutor.platform.mapper.MessageMapper;
import com.tutor.platform.mapper.SubjectMapper;
import com.tutor.platform.mapper.TutorMapper;
import com.tutor.platform.mapper.UserMapper;
import com.tutor.platform.vo.ConversationVO;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class MessageGapTest {

    private MessageMapper messageMapper;
    private UserMapper userMapper;
    private TutorMapper tutorMapper;
    private SubjectMapper subjectMapper;
    private MessageServiceImpl service;

    @BeforeAll
    static void initTableInfo() {
        TableInfoHelper.initTableInfo(
                new MapperBuilderAssistant(new MybatisConfiguration(), ""),
                MessageEntity.class);
    }

    @BeforeEach
    void setUp() {
        messageMapper = mock(MessageMapper.class);
        userMapper = mock(UserMapper.class);
        tutorMapper = mock(TutorMapper.class);
        subjectMapper = mock(SubjectMapper.class);
        service = new MessageServiceImpl(messageMapper, userMapper, tutorMapper, subjectMapper,
                mock(com.tutor.platform.realtime.RealtimeEventPublisher.class));
    }

    @Test
    @DisplayName("conversation：recalled 为 null 的历史私信保留原文")
    void conversationKeepsContentWhenRecalledNull() {
        MessageEntity m = new MessageEntity();
        m.setId(1L);
        m.setFromId(2L);
        m.setToId(1L);
        m.setType(4);
        m.setContent("原文保留");
        m.setRecalled(null);
        when(messageMapper.selectList(any())).thenReturn(List.of(m));

        List<MessageEntity> result = service.conversation(1L, 2L);

        assertEquals(1, result.size());
        assertEquals("原文保留", result.get(0).getContent());
    }

    @Test
    @DisplayName("conversations：同对方后一条消息时间更新，recalled null 与 isRead null 分支")
    void conversationsLaterMessageUpdatesAndNullFlags() {
        LocalDateTime t1 = LocalDateTime.of(2026, 12, 1, 10, 0);
        MessageEntity first = new MessageEntity();
        first.setId(1L);
        first.setFromId(2L);
        first.setToId(1L);
        first.setType(4);
        first.setContent("first");
        first.setIsRead(0);
        first.setRecalled(null);
        first.setCreateTime(t1);

        MessageEntity later = new MessageEntity();
        later.setId(2L);
        later.setFromId(2L);
        later.setToId(1L);
        later.setType(4);
        later.setContent("later");
        later.setIsRead(null);
        later.setRecalled(null);
        later.setCreateTime(t1.plusMinutes(5));
        when(messageMapper.selectList(any())).thenReturn(List.of(first, later));
        UserEntity peer = new UserEntity();
        peer.setId(2L);
        peer.setRealName("王老师");
        when(userMapper.selectBatchIds(any())).thenReturn(List.of(peer));

        List<ConversationVO> list = service.conversations(1L);

        assertEquals(1, list.size());
        ConversationVO vo = list.get(0);
        assertEquals("later", vo.getLastContent());
        assertEquals(t1.plusMinutes(5), vo.getLastTime());
        assertEquals(1, vo.getUnread());
    }

    @Test
    @DisplayName("conversations：发出去的消息与已读回信都不计入未读数")
    void conversationsUnreadIgnoresSentAndReadMessages() {
        LocalDateTime t1 = LocalDateTime.of(2026, 12, 1, 10, 0);
        MessageEntity sent = new MessageEntity();
        sent.setId(1L);
        sent.setFromId(1L);
        sent.setToId(2L);
        sent.setType(4);
        sent.setContent("我发出的");
        sent.setIsRead(0);
        sent.setRecalled(null);
        sent.setCreateTime(t1);

        MessageEntity readReply = new MessageEntity();
        readReply.setId(2L);
        readReply.setFromId(2L);
        readReply.setToId(1L);
        readReply.setType(4);
        readReply.setContent("对方已读回复");
        readReply.setIsRead(1);
        readReply.setRecalled(null);
        readReply.setCreateTime(t1.plusMinutes(2));
        when(messageMapper.selectList(any())).thenReturn(List.of(sent, readReply));
        when(userMapper.selectBatchIds(any())).thenReturn(List.of());

        List<ConversationVO> list = service.conversations(1L);

        assertEquals(1, list.size());
        ConversationVO vo = list.get(0);
        assertEquals(2L, vo.getOtherId());
        assertEquals("对方已读回复", vo.getLastContent());
        assertEquals(0, vo.getUnread());
    }

    @Test
    @DisplayName("peerProfile：用户地区为空且老师城市也为空时地区保持 null")
    void peerProfileNullRegionAndNullCity() {
        UserEntity user = new UserEntity();
        user.setId(100L);
        user.setRole(2);
        user.setRealName("李老师");
        when(userMapper.selectById(100L)).thenReturn(user);
        TutorEntity tutor = new TutorEntity();
        tutor.setId(20L);
        tutor.setUserId(100L);
        tutor.setCity(null);
        tutor.setCertStatus(0);
        when(tutorMapper.selectOne(any())).thenReturn(tutor);

        var vo = service.peerProfile(1L, 100L);

        assertNull(vo.getRegion());
        assertEquals(20L, vo.getTutorId());
        assertEquals("李老师", vo.getName());
    }

    @Test
    @DisplayName("recall：发送时间较新且 createTime 非空时允许在 2 分钟内撤回")
    void recallFreshMessageWithinTwoMinutesSucceeds() {
        MessageEntity m = new MessageEntity();
        m.setId(6L);
        m.setFromId(1L);
        m.setToId(2L);
        m.setType(4);
        m.setContent("fresh");
        m.setRecalled(0);
        m.setCreateTime(LocalDateTime.now().minusSeconds(5));
        when(messageMapper.selectById(6L)).thenReturn(m);

        service.recall(1L, 6L);

        ArgumentCaptor<MessageEntity> captor = ArgumentCaptor.forClass(MessageEntity.class);
        verify(messageMapper).updateById(captor.capture());
        assertEquals(6L, captor.getValue().getId());
        assertEquals(1, captor.getValue().getRecalled());
        assertNotNull(captor.getValue().getRecalledTime());
    }
}