import axios from 'axios';
import { get, post, put } from './request';
import { getToken } from '../utils/token';
import type { PageResult, OrderVO, AppointmentCreateDTO } from '../models';

export interface OrderQuery {
  page?: number;
  size?: number;
  status?: number;
  startDate?: string;
  endDate?: string;
  studentId?: number;
  /** 关键词：订单号 / 对方姓名 / 科目 */
  keyword?: string;
}

/** 我的订单列表（学生看发出的，老师看收到的） */
export function pageOrders(params: OrderQuery = {}): Promise<PageResult<OrderVO>> {
  return get<PageResult<OrderVO>>('/appointments', params as Record<string, unknown>);
}

/** 学生提交预约 */
export function createOrder(data: AppointmentCreateDTO): Promise<number> {
  return post<number>('/appointments', data);
}

/** 老师接单确认 */
export function confirmOrder(id: number): Promise<void> {
  return put<void>(`/appointments/${id}/confirm`);
}

/** 老师拒绝预约 */
export function rejectOrder(id: number, reason?: string): Promise<void> {
  return put<void>(`/appointments/${id}/reject`, undefined, reason ? { reason } : undefined);
}

/** 学生取消预约（仅待确认） */
export function cancelOrder(id: number): Promise<void> {
  return put<void>(`/appointments/${id}/cancel`);
}

/** 老师开始授课（已预约 → 授课中） */
export function startOrder(id: number): Promise<void> {
  return put<void>(`/appointments/${id}/start`);
}

/** 学生确认完成授课 */
export function finishOrder(id: number): Promise<void> {
  return put<void>(`/appointments/${id}/finish`);
}

/** 学生申请调课 */
export function rescheduleRequest(id: number, newDate: string, newSlot: string): Promise<void> {
  return post<void>(`/appointments/${id}/reschedule`, { newDate, newSlot });
}

/** 老师同意调课 */
export function rescheduleAccept(id: number): Promise<void> {
  return put<void>(`/appointments/${id}/reschedule/accept`);
}

/** 老师拒绝调课 */
export function rescheduleReject(id: number, reason?: string): Promise<void> {
  return put<void>(`/appointments/${id}/reschedule/reject`, undefined, reason ? { reason } : undefined);
}

export interface CalendarExportResult {
  blob: Blob;
  filename: string;
}

/**
 * 导出 .ics 日历附件公共实现：
 * 后端返回 text/calendar 附件；错误响应体是 JSON（responseType=blob 时需读文本再解析 message）。
 */
async function downloadCalendarIcs(
  url: string,
  month: string,
  fallbackFilename: string
): Promise<CalendarExportResult> {
  const token = getToken();
  try {
    const res = await axios.get<Blob>(url, {
      params: { month },
      responseType: 'blob',
      timeout: 15000,
      headers: token ? { Authorization: `Bearer ${token}` } : undefined,
    });
    const headers = res.headers as Record<string, unknown>;
    const disposition = String(headers['content-disposition'] ?? '');
    const match = /filename="?([^";]+)"?/.exec(disposition);
    return {
      blob: res.data,
      filename: match ? match[1] : fallbackFilename,
    };
  } catch (err) {
    const e = err as { message?: string; response?: { data?: unknown; status?: number } };
    let message = '';
    const data = e.response?.data;
    if (data instanceof Blob) {
      try {
        const text = await data.text();
        const parsed = JSON.parse(text) as { message?: string };
        if (parsed && typeof parsed.message === 'string' && parsed.message) {
          message = parsed.message;
        }
      } catch {
        // 非 JSON 错误体，走兜底文案
      }
    }
    if (!message) {
      message = e.response?.status
        ? `导出失败（HTTP ${e.response.status}）`
        : e.message || '导出失败，请稍后再试';
    }
    throw new Error(message);
  }
}

/** 学生导出指定月份（YYYY-MM）课程表 .ics */
export function exportCalendarIcs(month: string): Promise<CalendarExportResult> {
  return downloadCalendarIcs('/api/appointments/calendar/export', month, `courses-${month}.ics`);
}

/** 老师导出指定月份（YYYY-MM）授课日历 .ics */
export function exportTeachingCalendarIcs(month: string): Promise<CalendarExportResult> {
  return downloadCalendarIcs(
    '/api/appointments/teaching-calendar/export',
    month,
    `teaching-courses-${month}.ics`
  );
}
