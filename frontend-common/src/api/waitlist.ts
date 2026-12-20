import { del, get, post, put } from './request';
import type { PageResult, WaitlistCreateDTO, WaitlistSlotVO, WaitlistVO } from '../models';

/** 加入候补（仅学生；时段已被占用时才允许） */
export function joinWaitlist(data: WaitlistCreateDTO): Promise<number> {
  return post<number>('/waitlist', data);
}

/** 我的候补列表（仅学生） */
export function myWaitlist(): Promise<WaitlistVO[]> {
  return get<WaitlistVO[]>('/waitlist/my');
}

/** 取消我的候补 */
export function cancelWaitlist(id: number): Promise<void> {
  return del<void>(`/waitlist/${id}`);
}

/** 当前学生可候补的已占用时段 */
export function availableWaitlistSlots(tutorId: number): Promise<WaitlistSlotVO[]> {
  return get<WaitlistSlotVO[]>('/waitlist/available-slots', { tutorId });
}

/** 老师端/管理员候补队列 */
export function tutorWaitlist(tutorUserId?: number): Promise<WaitlistVO[]> {
  return get<WaitlistVO[]>('/waitlist/tutor-list', { tutorUserId });
}

/** 已发布公告分页（公开，带登录态返回 isRead） */
export function pageAnnouncements(
  params: { page?: number; size?: number } = {}
): Promise<PageResult<import('../models').AnnouncementEntity>> {
  return get<PageResult<import('../models').AnnouncementEntity>>(
    '/announcements',
    params as Record<string, unknown>
  );
}

/** 公告详情（公开，仅已发布） */
export function getAnnouncement(id: number): Promise<import('../models').AnnouncementEntity> {
  return get<import('../models').AnnouncementEntity>(`/announcements/${id}`);
}

/** 当前用户未读公告数 */
export function announcementUnreadCount(): Promise<number> {
  return get<number>('/announcements/unread-count');
}

/** 标记单条公告已读 */
export function markAnnouncementRead(id: number): Promise<void> {
  return put<void>(`/announcements/${id}/read`);
}

/** 全部公告标记已读 */
export function markAllAnnouncementsRead(): Promise<void> {
  return put<void>('/announcements/read-all');
}