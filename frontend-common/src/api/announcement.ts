import { del, get, post, put } from './request';
import type { AnnouncementEntity, AnnouncementSaveDTO, PageResult } from '../models';

/** 管理员：公告列表（全部状态，可按 status 筛选） */
export function adminPageAnnouncements(
  params: { status?: number; page?: number; size?: number } = {}
): Promise<PageResult<AnnouncementEntity>> {
  return get<PageResult<AnnouncementEntity>>('/admin/announcements', params as Record<string, unknown>);
}

/** 管理员：新增公告（默认草稿） */
export function createAnnouncement(data: AnnouncementSaveDTO): Promise<number> {
  return post<number>('/admin/announcements', data);
}

/** 管理员：编辑公告 */
export function updateAnnouncement(id: number, data: AnnouncementSaveDTO): Promise<void> {
  return put<void>(`/admin/announcements/${id}`, data);
}

/** 管理员：发布(1)/下线(0) */
export function changeAnnouncementStatus(id: number, status: number): Promise<void> {
  return put<void>(`/admin/announcements/${id}/status`, undefined, { status });
}

/** 管理员：删除公告 */
export function deleteAnnouncement(id: number): Promise<void> {
  return del<void>(`/admin/announcements/${id}`);
}