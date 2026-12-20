import { get, post, put, del } from '../utils/request'

export function listMessages(): Promise<UTSJSONObject> {
  return get('/messages', null)
}

export function listConversations(): Promise<UTSJSONObject> {
  return get('/messages/conversations', null)
}

export function getConversation(otherId: number): Promise<UTSJSONObject> {
  return get('/messages/conversation/' + otherId, null)
}

export function getPeerProfile(userId: number): Promise<UTSJSONObject> {
  return get('/messages/peer/' + userId, null)
}

export function sendMessage(otherId: number, content: string): Promise<UTSJSONObject> {
  const body = new Map<string, any>()
  body.set('toId', otherId)
  body.set('content', content)
  return post('/messages', body)
}

export function markRead(): Promise<UTSJSONObject> {
  return put('/messages/read', new Map<string, any>())
}

export function markOneRead(id: number): Promise<UTSJSONObject> {
  return put('/messages/' + id + '/read', new Map<string, any>())
}

export function deleteRead(): Promise<UTSJSONObject> {
  return del('/messages/read')
}

/** 未读数分开：noticeUnread / privateUnread / total */
export function unreadCounts(): Promise<UTSJSONObject> {
  return get('/messages/unread-counts', null)
}

/** 撤回自己的私信（2 分钟内） */
export function recallMessage(id: number): Promise<UTSJSONObject> {
  return post('/messages/' + id + '/recall', new Map<string, any>())
}

/** 单条删除（双方各自逻辑删除） */
export function deleteMessage(id: number): Promise<UTSJSONObject> {
  return del('/messages/' + id)
}