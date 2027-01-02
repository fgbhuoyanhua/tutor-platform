import { get, post, postForm, put, del } from './request';
import type {
  BillVO,
  ComplaintCreateDTO,
  ComplaintVO,
  IncomeVO,
  MyStudentVO,
  PageResult,
  StudentArchiveVO,
  RecommendWeights,
  TutorRankingVO,
  TutorDashboardVO,
  TutorVO,
  TutorDTO,
  TutorAvailabilityVO,
  TutorAvailabilityRuleVO,
  TutorAvailabilityBatchExceptionDTO,
  TutorSlotAvailabilityVO,
} from '../models';

export interface TutorQuery {
  page?: number;
  size?: number;
  subjectId?: number;
  priceMin?: number;
  priceMax?: number;
  keyword?: string;
  /** 城市（模糊匹配，空则不过滤） */
  city?: string;
}

export interface DashboardQuery {
  startDate?: string;
  endDate?: string;
  range?: '1m' | '3m' | '1y' | '';
}

/** 分页+多条件查询家教（公开） */
export function pageTutors(params: TutorQuery = {}): Promise<PageResult<TutorVO>> {
  return get<PageResult<TutorVO>>('/tutors', params as Record<string, unknown>);
}

/** 已上架家教城市联想（公开）：按关键词模糊匹配，最多返回 10 个城市 */
export function tutorCitySuggestions(keyword = ''): Promise<string[]> {
  return get<string[]>('/tutors/cities', { keyword });
}

/** 热门家教榜（公开）：sort=score/orders/favorites，limit 默认 10 上限 50 */
export function rankingTutors(
  limit = 10,
  sort: 'score' | 'orders' | 'favorites' = 'score'
): Promise<TutorRankingVO[]> {
  return get<TutorRankingVO[]>('/tutors/ranking', { limit, sort });
}

/** 家教详情（公开） */
export function getTutor(id: number): Promise<TutorVO> {
  return get<TutorVO>(`/tutors/${id}`);
}

/** 老师发布家教信息 */
export function publishTutor(data: TutorDTO): Promise<number> {
  return post<number>('/tutors', data);
}

/** 老师编辑家教信息 */
export function updateTutor(id: number, data: TutorDTO): Promise<void> {
  return put<void>(`/tutors/${id}`, data);
}

/** 当前老师自己的家教信息（不筛状态，下架后仍能读） */
export function getMyTutor(): Promise<TutorVO | null> {
  return get<TutorVO | null>('/tutors/mine');
}

/** 老师主动下架 */
export function offlineTutor(id: number): Promise<void> {
  return put<void>(`/tutors/${id}/offline`);
}

/** 老师重新上架 */
export function onlineTutor(id: number): Promise<void> {
  return put<void>(`/tutors/${id}/online`);
}

/** 老师收入趋势（默认近6个月，可传 startDate/endDate 或 range） */
export function getIncomeTrend(params: DashboardQuery = {}): Promise<IncomeVO[]> {
  return get<IncomeVO[]>('/tutors/income/trend', params as Record<string, unknown>);
}

/** 老师端数据看板（默认近6个月，可传 startDate/endDate 或 range） */
export function getTutorDashboard(params: DashboardQuery = {}): Promise<TutorDashboardVO> {
  return get<TutorDashboardVO>('/tutors/dashboard', params as Record<string, unknown>);
}

/** 老师的我的学生列表 */
export function getMyStudents(): Promise<MyStudentVO[]> {
  return get<MyStudentVO[]>('/tutors/my-students');
}

/** 我的学生：单个学生聚合统计（总预约/已完成/待上/最近上课） */
export function getMyStudentSummary(studentId: number): Promise<MyStudentVO> {
  return get<MyStudentVO>(`/tutors/my-students/${studentId}`);
}

/** 我的学生：学习档案 / 成长汇总（概览、完成课时金额、学科学时、近6个月趋势、报告、评价） */
export function getStudentArchive(studentId: number): Promise<StudentArchiveVO> {
  return get<StudentArchiveVO>(`/tutors/my-students/${studentId}/archive`);
}

/** 智能推荐老师 */
export function recommendTutors(subjectId?: number, priceMax?: number, limit = 3): Promise<TutorVO[]> {
  return get<TutorVO[]>('/tutors/recommend', { subjectId, priceMax, limit });
}

/** 推荐排序版：认证/评分/完课/信用 四维加权，返回带推荐分与推荐理由 */
export function recommendRanked(subjectId?: number, limit = 5): Promise<TutorVO[]> {
  return get<TutorVO[]>('/tutors/recommend-ranked', { subjectId, limit });
}

/** 推荐排序权重（公开） */
export function getRecommendWeights(): Promise<RecommendWeights> {
  return get<RecommendWeights>('/tutors/recommend-weights');
}

/** 老师课时账单（按月，订单快照） */
export function getTutorBill(month: string): Promise<BillVO> {
  return get<BillVO>('/tutor/bill', { month });
}

/** 学生提交投诉举报 */
export function submitComplaint(data: ComplaintCreateDTO): Promise<number> {
  return post<number>('/complaints', data);
}

/** 我提交的投诉 */
export function myComplaints(): Promise<ComplaintVO[]> {
  return get<ComplaintVO[]>('/complaints/my');
}

/** 上传投诉证据（jpg/png/pdf，≤5MB），返回 /api/complaints/evidence/{userId}/{name} */
export function uploadComplaintEvidence(file: File): Promise<string> {
  const form = new FormData();
  form.append('file', file);
  return postForm<string>('/complaints/evidence', form);
}

/** 老师回复评价 */
export function replyEvaluation(id: number, reply: string): Promise<void> {
  return put<void>(`/evaluations/${id}/reply`, { reply });
}

/** 老师提交课后学习报告 */
export function submitReport(orderId: number, content: string): Promise<void> {
  return post<void>('/reports', { orderId, content });
}

/** 学习报告（订单学生/订单老师/管理员可看；未写返回 null） */
export function getReport(
  orderId: number
): Promise<{ id: number; content: string; createTime: string; updateTime?: string | null } | null> {
  return get(`/reports/${orderId}`);
}

/** 教师可授课时间（一期）：老师获取自己的周模板 + 日期例外 + 未来30天未完成订单计数 */
export function getMyAvailability(): Promise<TutorAvailabilityVO> {
  return get<TutorAvailabilityVO>('/tutors/availability');
}

/** 教师可授课时间（一期）：保存周模板（必须恰好28条完整矩阵） */
export function saveMyAvailability(rules: TutorAvailabilityRuleVO[]): Promise<TutorAvailabilityVO> {
  return put<TutorAvailabilityVO>('/tutors/availability', { rules });
}

/** 教师可授课时间（一期）：新增/更新日期例外（同日期时段覆盖更新） */
export function saveAvailabilityException(data: {
  date: string;
  timeSlot: string;
  available: boolean;
  note?: string;
}): Promise<TutorAvailabilityVO> {
  return put<TutorAvailabilityVO>('/tutors/availability/exceptions', data);
}

/** 教师可授课时间（二期扩展）：批量设置日期例外（批量节假日/连续停课；timeSlots 为空=四档全部） */
export function saveAvailabilityExceptionBatch(
  data: TutorAvailabilityBatchExceptionDTO
): Promise<TutorAvailabilityVO> {
  return put<TutorAvailabilityVO>('/tutors/availability/exceptions/batch', data);
}

/** 教师可授课时间（一期）：删除日期例外（不存在后端返回404） */
export function deleteAvailabilityException(
  date: string,
  timeSlot: string
): Promise<TutorAvailabilityVO> {
  return del<TutorAvailabilityVO>('/tutors/availability/exceptions', { date, timeSlot });
}

/** 教师可授课时间（二期扩展）：清理自己的过期日期例外（仅删除今天之前的例外），返回删除条数 */
export function cleanupExpiredAvailabilityExceptions(): Promise<number> {
  return del<number>('/tutors/availability/exceptions/expired');
}

/** 教师可授课时间（一期）：公开查询老师指定区间每日可约时段 */
export function getTutorAvailableSlots(
  tutorUserId: number,
  startDate: string,
  endDate: string
): Promise<TutorSlotAvailabilityVO[]> {
  return get<TutorSlotAvailabilityVO[]>(`/tutors/${tutorUserId}/available-slots`, {
    startDate,
    endDate,
  });
}
