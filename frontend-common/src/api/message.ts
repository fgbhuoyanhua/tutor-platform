import { get, post, put, del } from './request';
import type { MessageEntity, ConversationVO, UnreadCountsVO, PeerProfileVO } from '../models';

/** 我的消息列表（通知+私信） */
export function listMessages(): Promise<MessageEntity[]> {
  return get<MessageEntity[]>('/messages');
}

/** 未读消息数（通知+私信总数，兼容旧调用） */
export function unreadCount(): Promise<number> {
  return get<number>('/messages/unread');
}

/** 未读数分开统计：通知 / 私信 / 总数 */
export function unreadCounts(): Promise<UnreadCountsVO> {
  return get<UnreadCountsVO>('/messages/unread-counts');
}

/** 撤回自己的私信（2 分钟内） */
export function recallMessage(id: number): Promise<void> {
  return post<void>(`/messages/${id}/recall`);
}

/** 删除单条消息（只对自己隐藏） */
export function deleteMessage(id: number): Promise<void> {
  return del<void>(`/messages/${id}`);
}

/** 全部标记已读 */
export function markAllRead(): Promise<void> {
  return put<void>('/messages/read');
}

/** 单条消息标记已读 */
export function markOneRead(id: number): Promise<void> {
  return put<void>(`/messages/${id}/read`);
}

/** 删除所有已读消息（只删通知，不删私信） */
export function deleteReadMessages(): Promise<void> {
  return del<void>('/messages/read');
}

/** 给某人发私信 */
export function sendMessage(toId: number, content: string): Promise<void> {
  return post<void>('/messages', { toId, content });
}

/** 与某人的对话记录（进入时自动已读） */
export function listConversation(otherId: number): Promise<MessageEntity[]> {
  return get<MessageEntity[]>(`/messages/conversation/${otherId}`);
}

/** 我的私信会话列表 */
export function listConversations(): Promise<ConversationVO[]> {
  return get<ConversationVO[]>('/messages/conversations');
}

/** 私聊头像资料卡（公开展示字段） */
export function getPeerProfile(userId: number): Promise<PeerProfileVO> {
  return get<PeerProfileVO>(`/messages/peer/${userId}`);
}
