package com.tutor.platform.service;

import com.tutor.platform.entity.MessageEntity;
import com.tutor.platform.vo.ConversationVO;
import com.tutor.platform.vo.PeerProfileVO;

import java.util.List;

/**
 * 消息服务：预约、订单、审核等节点的站内消息
 */
public interface MessageService {

    void send(Long fromId, Long toId, Integer type, String content);

    /** 与某用户的双向私信记录（升序，进入对话时自动已读对方消息） */
    List<MessageEntity> conversation(Long uid, Long otherId);

    /** 我的私信会话列表（按最近消息排序） */
    List<ConversationVO> conversations(Long uid);

    /** 私聊头像资料卡（公开展示字段） */
    PeerProfileVO peerProfile(Long uid, Long otherId);

    List<MessageEntity> listByUser(Long uid);

    int unreadCount(Long uid);

    /** 分开统计未读数：noticeUnread(通知 type1/2/3)、privateUnread(私信 type4)、total */
    java.util.Map<String, Integer> unreadCounts(Long uid);

    /** 撤回自己的私信（2 分钟内） */
    void recall(Long uid, Long msgId);

    /** 删除自己可见的单条消息（只对自己隐藏，不影响对方） */
    void deleteMessage(Long uid, Long msgId);

    void markRead(Long uid);

    void markOneRead(Long uid, Long msgId);

    void deleteRead(Long uid);
}
