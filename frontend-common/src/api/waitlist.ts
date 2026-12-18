import { del, get, post } from './request';
import type { PageResult, WaitlistCreateDTO, WaitlistVO } from '../models';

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

/** 已发布公告分页（公开） */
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