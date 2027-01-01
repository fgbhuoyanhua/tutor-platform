import { post } from './request';
import type { RealtimeTicketVO } from '../models';

/**
 * 获取 WebSocket 一次性连接票据（需登录；复用现有 axios 封装与 Authorization 头）。
 * 票据默认 60 秒内有效且仅可使用一次，禁止复用旧票或把 JWT 放进 URL。
 */
export function getRealtimeTicket(): Promise<RealtimeTicketVO> {
  return post<RealtimeTicketVO>('/realtime/ticket');
}
