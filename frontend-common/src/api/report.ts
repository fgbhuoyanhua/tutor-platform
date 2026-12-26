import { get } from './request';
import type { PageResult, StudyReportSummaryVO } from '../models';

/** 我的学习报告汇总（学生本人，按更新时间倒序分页） */
export function listMyStudyReports(
  page = 1,
  size = 10
): Promise<PageResult<StudyReportSummaryVO>> {
  return get<PageResult<StudyReportSummaryVO>>('/reports/mine', { page, size });
}
