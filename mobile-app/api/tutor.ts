import { get, post, put } from '../utils/request'

export function pageTutors(params: Map<string, any>): Promise<UTSJSONObject> {
  return get('/tutors', params)
}

export function getTutor(id: number): Promise<UTSJSONObject> {
  return get('/tutors/' + id, null)
}

export function getTutorIncome(month: string): Promise<UTSJSONObject> {
  return get('/tutors/income?month=' + month, null)
}

export function getTutorDashboard(): Promise<UTSJSONObject> {
  return get('/tutors/dashboard', null)
}

export function getMyStudents(): Promise<UTSJSONObject> {
  return get('/tutors/my-students', new Map<string, any>())
}

export function recommendTutors(subjectId: number, limit: number): Promise<UTSJSONObject> {
  const params = new Map<string, any>()
  if (subjectId != 0) params.set('subjectId', subjectId)
  params.set('limit', limit)
  return get('/tutors/recommend', params)
}

export function submitReport(orderId: number, content: string): Promise<UTSJSONObject> {
  const body = new Map<string, any>()
  body.set('orderId', orderId)
  body.set('content', content)
  return post('/reports', body)
}

export function getReport(orderId: number): Promise<UTSJSONObject> {
  return get('/reports/' + orderId, null)
}

export function replyEvaluation(id: number, reply: string): Promise<UTSJSONObject> {
  const body = new Map<string, any>()
  body.set('reply', reply)
  return put('/evaluations/' + id + '/reply', body)
}

/** 推荐排序版：认证/评分/完课/信用 四维加权，返回带推荐分与推荐理由 */
export function recommendRanked(subjectId: number, limit: number): Promise<UTSJSONObject> {
  const params = new Map<string, any>()
  if (subjectId != 0) params.set('subjectId', subjectId)
  params.set('limit', limit)
  return get('/tutors/recommend-ranked', params)
}

/** 热门家教榜：sort=score/orders/favorites */
export function rankingTutors(limit: number, sort: string): Promise<UTSJSONObject> {
  const params = new Map<string, any>()
  params.set('limit', limit)
  params.set('sort', sort)
  return get('/tutors/ranking', params)
}