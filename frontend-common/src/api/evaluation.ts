import { get, post } from './request';
import type { PageResult, EvaluationVO } from '../models';

/** 老师历史评价列表（公开） */
export function listTutorEvaluations(tutorUserId: number, page = 1, size = 10): Promise<PageResult<EvaluationVO>> {
  return get<PageResult<EvaluationVO>>(`/evaluations/tutor/${tutorUserId}`, { page, size });
}

/** 当前学生已评价过的订单 ID 列表 */
export function getMyEvaluatedOrderIds(): Promise<number[]> {
  return get<number[]>('/evaluations/my/order-ids');
}

/** 当前学生写过的评价列表（含老师回复） */
export function listMyEvaluations(page = 1, size = 10): Promise<PageResult<EvaluationVO>> {
  return get<PageResult<EvaluationVO>>('/evaluations/mine', { page, size });
}

/** 学生提交评价（仅已完成订单） */
export function createEvaluation(orderId: number, score: number, content?: string): Promise<void> {
  return post<void>('/evaluations', { orderId, score, content });
}
