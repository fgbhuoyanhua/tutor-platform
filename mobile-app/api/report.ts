import { get } from '../utils/request'

/** 学生：我的学习报告汇总（分页，按更新时间倒序） */
export function myReports(page: number, size: number): Promise<UTSJSONObject> {
  const params = new Map<string, any>()
  params.set('page', page)
  params.set('size', size)
  return get('/reports/mine', params)
}
