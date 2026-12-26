import { get, post } from '../utils/request'

export function submitEvaluation(body: UTSJSONObject): Promise<UTSJSONObject> {
  return post('/evaluations', body)
}

export function myEvaluatedOrderIds(): Promise<UTSJSONObject> {
  return get('/evaluations/my/order-ids')
}

/** 学生：我写过的评价（含老师回复） */
export function myEvaluations(page: number, size: number): Promise<UTSJSONObject> {
  const params = new Map<string, any>()
  params.set('page', page)
  params.set('size', size)
  return get('/evaluations/mine', params)
}

export function tutorEvaluations(tutorId: number, page: number, size: number): Promise<UTSJSONObject> {
  const params = new Map<string, any>()
  params.set('page', page)
  params.set('size', size)
  return get('/evaluations/tutor/' + tutorId, params)
}
