import { get, post, uploadFile } from '../utils/request'

/** 老师课时账单（按月，订单快照） */
export function getTutorBill(month: string): Promise<UTSJSONObject> {
  const params = new Map<string, any>()
  params.set('month', month)
  return get('/tutor/bill', params)
}

/** 我提交的投诉 */
export function myComplaints(): Promise<UTSJSONObject> {
  return get('/complaints/my', null)
}

/** 学生提交投诉举报 */
export function submitComplaint(
  tutorId: number,
  type: number,
  content: string,
  orderId: number,
  evidenceUrl: string
): Promise<UTSJSONObject> {
  const body = new Map<string, any>()
  body.set('tutorId', tutorId)
  body.set('type', type)
  body.set('content', content)
  if (orderId > 0) body.set('orderId', orderId)
  if (evidenceUrl != '') body.set('evidenceUrl', evidenceUrl)
  return post('/complaints', body)
}

/** 上传投诉证据（字段名 file，返回 data 为 evidenceUrl） */
export function uploadComplaintEvidence(filePath: string): Promise<UTSJSONObject> {
  return uploadFile('/complaints/evidence', filePath, 'file')
}