import { del, get, post } from '../utils/request'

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