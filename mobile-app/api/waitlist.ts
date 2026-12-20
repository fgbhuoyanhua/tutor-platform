import { del, get, post, put } from '../utils/request'

/** 加入候补（仅学生；时段已被占用才允许） */
export function joinWaitlist(tutorId: number, appointDate: string, timeSlot: string): Promise<UTSJSONObject> {
  const body = new Map<string, any>()
  body.set('tutorId', tutorId)
  body.set('appointDate', appointDate)
  body.set('timeSlot', timeSlot)
  return post('/waitlist', body)
}

/** 我的候补列表 */
export function myWaitlist(): Promise<UTSJSONObject> {
  return get('/waitlist/my', null)
}

/** 取消候补 */
export function cancelWaitlist(id: number): Promise<UTSJSONObject> {
  return del('/waitlist/' + id)
}

/** 当前学生可候补的已占用时段（未来30天） */
export function availableWaitlistSlots(tutorId: number): Promise<UTSJSONObject> {
  const params = new Map<string, any>()
  params.set('tutorId', tutorId)
  return get('/waitlist/available-slots', params)
}

/** 老师端/管理员候补队列 */
export function tutorWaitlist(): Promise<UTSJSONObject> {
  return get('/waitlist/tutor-list', null)
}

/** 已发布公告分页 */
export function pageAnnouncements(page: number, size: number): Promise<UTSJSONObject> {
  const params = new Map<string, any>()
  params.set('page', page)
  params.set('size', size)
  return get('/announcements', params)
}

/** 公告详情（仅已发布） */
export function getAnnouncement(id: number): Promise<UTSJSONObject> {
  return get('/announcements/' + id, null)
}

/** 当前用户未读公告数 */
export function announcementUnreadCount(): Promise<UTSJSONObject> {
  return get('/announcements/unread-count', null)
}

/** 标记单条公告已读 */
export function markAnnouncementRead(id: number): Promise<UTSJSONObject> {
  return put('/announcements/' + id + '/read', new Map<string, any>())
}

/** 全部公告标已读 */
export function markAllAnnouncementsRead(): Promise<UTSJSONObject> {
  return put('/announcements/read-all', new Map<string, any>())
}