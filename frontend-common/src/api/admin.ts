import { get, post, put, del } from './request';
import type {
  AdminLogEntity,
  AdminTutorAuditVO,
  ComplaintVO,
  OrderVO,
  PageResult,
  StatsVO,
  SubjectEntity,
  TutorOptionVO,
  TutorViolationVO,
  TutorAvailabilityVO,
  TutorAvailabilityRuleVO,
  TutorAvailabilityBatchExceptionDTO,
  UserEntity,
} from '../models';

/** 平台数据统计 */
export function getStats(): Promise<StatsVO> {
  return get<StatsVO>('/admin/stats');
}

/** 管理员操作日志（支持操作人/动作/关键词/起止日期筛选） */
export function pageAdminLogs(
  params: {
    page?: number;
    size?: number;
    operator?: string;
    action?: string;
    keyword?: string;
    startDate?: string;
    endDate?: string;
  } = {}
): Promise<PageResult<AdminLogEntity>> {
  return get<PageResult<AdminLogEntity>>('/admin/logs', params as Record<string, unknown>);
}

/** 待审核家教信息列表（含完整信息） */
export function pendingTutors(): Promise<AdminTutorAuditVO[]> {
  return get<AdminTutorAuditVO[]>('/admin/tutors/pending');
}

/** 违规筛选下拉：全部老师账号去重 */
export function tutorOptions(): Promise<TutorOptionVO[]> {
  return get<TutorOptionVO[]>('/admin/tutor-options');
}

/** 管理员查看指定老师可授课排班（tutorUserId 为老师 user.id） */
export function getTutorAvailabilityForAdmin(tutorUserId: number): Promise<TutorAvailabilityVO> {
  return get<TutorAvailabilityVO>(`/admin/tutors/${tutorUserId}/availability`);
}

/** 管理员干预：保存指定老师周可授课模板（恰好28条完整矩阵） */
export function adminSaveTutorAvailability(
  tutorUserId: number,
  rules: TutorAvailabilityRuleVO[]
): Promise<TutorAvailabilityVO> {
  return put<TutorAvailabilityVO>(`/admin/tutors/${tutorUserId}/availability`, { rules });
}

/** 管理员干预：设置指定老师日期例外（停课/加开） */
export function adminSaveTutorAvailabilityException(
  tutorUserId: number,
  data: { date: string; timeSlot: string; available: boolean; note?: string }
): Promise<TutorAvailabilityVO> {
  return put<TutorAvailabilityVO>(`/admin/tutors/${tutorUserId}/availability/exceptions`, data);
}

/** 管理员干预：批量设置指定老师日期例外（批量节假日/连续停课） */
export function adminSaveTutorAvailabilityExceptionBatch(
  tutorUserId: number,
  data: TutorAvailabilityBatchExceptionDTO
): Promise<TutorAvailabilityVO> {
  return put<TutorAvailabilityVO>(`/admin/tutors/${tutorUserId}/availability/exceptions/batch`, data);
}

/** 管理员干预：删除指定老师日期例外 */
export function adminDeleteTutorAvailabilityException(
  tutorUserId: number,
  date: string,
  timeSlot: string
): Promise<TutorAvailabilityVO> {
  return del<TutorAvailabilityVO>(`/admin/tutors/${tutorUserId}/availability/exceptions`, { date, timeSlot });
}

/** 管理员：清理全部老师过期日期例外，返回删除条数 */
export function adminCleanupExpiredAvailabilityExceptions(): Promise<number> {
  return del<number>('/admin/availability/exceptions/expired');
}

/** 管理端订单列表（状态/关键词/日期） */
export function adminOrders(params: {
  page?: number;
  size?: number;
  status?: number;
  keyword?: string;
  startDate?: string;
  endDate?: string;
} = {}): Promise<PageResult<OrderVO>> {
  return get<PageResult<OrderVO>>('/admin/orders', params as Record<string, unknown>);
}

/** 管理端订单详情 */
export function adminOrderDetail(id: number): Promise<OrderVO> {
  return get<OrderVO>(`/admin/orders/${id}`);
}

/** 用户管理：解冻/解封 */
export function unfreezeUser(id: number, reason?: string): Promise<void> {
  return put<void>(`/admin/users/${id}/unfreeze`, undefined, reason ? { reason } : undefined);
}

/** 用户管理：解除老师接单限制 */
export function clearUserRestriction(id: number, reason?: string): Promise<void> {
  return put<void>(`/admin/users/${id}/restriction/clear`, undefined, reason ? { reason } : undefined);
}

/** 调整老师信用分 */
export function adjustUserCredit(id: number, delta: number, reason: string): Promise<void> {
  return put<void>(`/admin/users/${id}/credit`, undefined, { delta, reason });
}

/** 撤销违规记录 */
export function revokeViolation(id: number, reason: string): Promise<void> {
  return put<void>(`/admin/violations/${id}/revoke`, undefined, { reason });
}

/** 审核家教信息（通过/驳回） */
export function auditTutor(id: number, pass: boolean, reason?: string): Promise<void> {
  return put<void>(`/admin/tutors/${id}/audit`, undefined, {
    pass,
    reason,
  });
}

/** 用户管理：禁用/启用 */
export function changeUserStatus(id: number, status: number, reason?: string): Promise<void> {
  return put<void>(`/admin/users/${id}/status`, undefined, reason ? { status, reason } : { status });
}

/** 用户管理：管理员重置密码，返回一次性临时密码 */
export function resetUserPassword(id: number, reason?: string): Promise<string> {
  return put<string>(`/admin/users/${id}/reset-password`, undefined, reason ? { reason } : undefined);
}

/** 用户列表（管理员） */
export function pageUsers(params: { page?: number; size?: number } = {}): Promise<
  PageResult<UserEntity>
> {
  return get<PageResult<UserEntity>>('/admin/users', params as Record<string, unknown>);
}

/** 投诉列表（status 为空查全部：0待处理 1成立 2驳回） */
export function adminComplaints(status?: number): Promise<ComplaintVO[]> {
  return get<ComplaintVO[]>('/admin/complaints', { status });
}

/** 处理投诉：accept=true 成立（deduct 扣信用分），false 驳回（note 必填） */
export function handleComplaint(
  id: number,
  accept: boolean,
  deduct?: number,
  note?: string
): Promise<void> {
  return put<void>(`/admin/complaints/${id}/handle`, undefined, { accept, deduct, note });
}

/** 老师违规记录列表（tutorId 为空查全部） */
export function adminViolations(tutorId?: number, limit = 100): Promise<TutorViolationVO[]> {
  return get<TutorViolationVO[]>('/admin/violations', { tutorId, limit });
}

/** 待介入订单：老师超过 T3 仍未确认 */
export function pendingInterventionOrders(limit = 200): Promise<OrderVO[]> {
  return get<OrderVO[]>('/admin/orders/pending-intervention', { limit });
}

/** 再催一次：给老师发站内提醒 */
export function remindPendingOrder(id: number): Promise<void> {
  return put<void>(`/admin/orders/${id}/remind`);
}

/** 代取消：必须填写理由 */
export function cancelPendingOrder(id: number, reason: string): Promise<void> {
  return put<void>(`/admin/orders/${id}/cancel`, undefined, { reason });
}

/** 记一次违规警告（不扣分） */
export function recordPendingViolation(id: number): Promise<void> {
  return put<void>(`/admin/orders/${id}/violation`);
}

/** 管理端全部科目（含子分类，按 sort、id 升序） */
export function adminSubjects(): Promise<SubjectEntity[]> {
  return get<SubjectEntity[]>('/admin/subjects');
}

/** 新增科目：后端 @RequestParam 要求参数走 query，不放 JSON body */
export function addSubject(name: string, parentId = 0, sort = 0): Promise<number> {
  return post<number>('/admin/subjects', undefined, { name, parentId, sort });
}

/** 修改科目名称/排序（不支持改 parentId，未传字段不改） */
export function updateSubject(
  id: number,
  data: { name?: string; sort?: number }
): Promise<void> {
  const params: Record<string, unknown> = {};
  if (data.name !== undefined) params.name = data.name;
  if (data.sort !== undefined) params.sort = data.sort;
  return put<void>(`/admin/subjects/${id}`, undefined, params);
}

/** 删除科目（存在子分类或被家教信息引用时后端返回 400 拒绝） */
export function deleteSubject(id: number): Promise<void> {
  return del<void>(`/admin/subjects/${id}`);
}

/** 授课超时待确认列表：status=2 且开始授课已满 intervention-after（默认 7 天） */
export function teachingPendingOrders(limit = 200): Promise<OrderVO[]> {
  return get<OrderVO[]>('/admin/orders/teaching-pending', { limit });
}

/** 管理员代确认完成授课：CAS 2→3、finish_source=admin、计收入与信用并通知双方 */
export function finishTeachingOrderByAdmin(id: number): Promise<void> {
  return put<void>(`/admin/orders/${id}/teaching-finish`);
}

