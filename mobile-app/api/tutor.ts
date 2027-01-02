import { get, post, put, del, uploadFile } from '../utils/request'

export function pageTutors(params: Map<string, any>): Promise<UTSJSONObject> {
  return get('/tutors', params)
}

/** 已上架家教城市联想（公开）：按关键词模糊匹配，最多 10 个城市 */
export function tutorCitySuggestions(keyword: string): Promise<UTSJSONObject> {
  const params = new Map<string, any>()
  if (keyword != '') params.set('keyword', keyword)
  return get('/tutors/cities', params)
}

export function getTutor(id: number): Promise<UTSJSONObject> {
  return get('/tutors/' + id, null)
}

export function getTutorIncome(month: string): Promise<UTSJSONObject> {
  return get('/tutors/income?month=' + month, null)
}

/** 老师端数据看板：params 可放 startDate/endDate/range */
export function getTutorDashboard(params: Map<string, any> | null): Promise<UTSJSONObject> {
  return get('/tutors/dashboard', params)
}

export function getMyStudents(): Promise<UTSJSONObject> {
  return get('/tutors/my-students', new Map<string, any>())
}

/** 我的学生：单个学生聚合统计（与列表同口径，不含已取消/已拒绝） */
export function getMyStudentSummary(studentId: number): Promise<UTSJSONObject> {
  return get('/tutors/my-students/' + studentId, null)
}

/** 我的学生：学习档案 / 成长汇总（概览、完成课时金额、学科学时、近6个月趋势、报告、评价） */
export function getStudentArchive(studentId: number): Promise<UTSJSONObject> {
  return get('/tutors/my-students/' + studentId + '/archive', null)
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

/** 老师端：我的学生详情订单列表（复用订单分页 studentId 过滤） */
export function getStudentOrders(studentId: number, page: number, size: number): Promise<UTSJSONObject> {
  const params = new Map<string, any>()
  params.set('page', page)
  params.set('size', size)
  params.set('studentId', studentId)
  return get('/appointments', params)
}

/** 老师端：我的家教信息 */
export function getMyTutor(): Promise<UTSJSONObject> {
  return get('/tutors/mine', null)
}

export function publishTutor(body: Map<string, any>): Promise<UTSJSONObject> {
  return post('/tutors', body)
}

export function updateTutor(id: number, body: Map<string, any>): Promise<UTSJSONObject> {
  return put('/tutors/' + id, body)
}

export function offlineTutor(id: number): Promise<UTSJSONObject> {
  return put('/tutors/' + id + '/offline', new Map<string, any>())
}

export function onlineTutor(id: number): Promise<UTSJSONObject> {
  return put('/tutors/' + id + '/online', new Map<string, any>())
}

/** 资格认证：我的认证信息 */
export function getMyCert(): Promise<UTSJSONObject> {
  return get('/tutor-cert/my', null)
}

/** 资格认证：上传证明材料（字段名 file），返回 data 为 certUrl */
export function uploadCertFile(filePath: string): Promise<UTSJSONObject> {
  return uploadFile('/tutor-cert/upload', filePath, 'file')
}

/** 资格认证：提交/重新提交 */
export function submitCert(body: Map<string, any>): Promise<UTSJSONObject> {
  return post('/tutor-cert', body)
}

/** 教师可授课时间（二期）：公开查询老师指定区间每日可约时段（tutorUserId 为老师用户ID，不是 tutor 表主键） */
export function getTutorAvailableSlots(
  tutorUserId: number,
  startDate: string,
  endDate: string
): Promise<UTSJSONObject> {
  const params = new Map<string, any>()
  params.set('startDate', startDate)
  params.set('endDate', endDate)
  return get('/tutors/' + tutorUserId + '/available-slots', params)
}

/** 教师可授课时间（一期）：获取自己的周模板 + 日期例外 + 未来30天未完成订单计数 */
export function getMyAvailability(): Promise<UTSJSONObject> {
  return get('/tutors/availability', null)
}

/** 教师可授课时间（一期）：保存周模板（恰好28条完整矩阵） */
export function saveMyAvailability(rules: UTSJSONObject[]): Promise<UTSJSONObject> {
  const body = new Map<string, any>()
  body.set('rules', rules)
  return put('/tutors/availability', body)
}

/** 教师可授课时间（一期）：新增/更新日期例外（同日期时段覆盖更新） */
export function saveAvailabilityException(
  date: string,
  timeSlot: string,
  available: boolean,
  note: string
): Promise<UTSJSONObject> {
  const body = new Map<string, any>()
  body.set('date', date)
  body.set('timeSlot', timeSlot)
  body.set('available', available)
  if (note != '') body.set('note', note)
  return put('/tutors/availability/exceptions', body)
}

/** 教师可授课时间（二期扩展）：批量设置日期例外（批量节假日/连续停课；timeSlots 为空=四档全部） */
export function saveAvailabilityExceptionBatch(
  startDate: string,
  endDate: string,
  timeSlots: string[],
  available: boolean,
  note: string
): Promise<UTSJSONObject> {
  const body = new Map<string, any>()
  body.set('startDate', startDate)
  body.set('endDate', endDate)
  if (timeSlots.length > 0) body.set('timeSlots', timeSlots)
  body.set('available', available)
  if (note != '') body.set('note', note)
  return put('/tutors/availability/exceptions/batch', body)
}

/** 教师可授课时间（二期扩展）：清理自己的过期日期例外，返回 data 为删除条数 */
export function cleanupExpiredAvailabilityExceptions(): Promise<UTSJSONObject> {
  return del('/tutors/availability/exceptions/expired')
}

/** 教师可授课时间（一期）：删除日期例外（不存在后端返回404） */
export function deleteAvailabilityException(date: string, timeSlot: string): Promise<UTSJSONObject> {
  return del(
    '/tutors/availability/exceptions?date=' +
      encodeURIComponent(date) +
      '&timeSlot=' +
      encodeURIComponent(timeSlot)
  )
}