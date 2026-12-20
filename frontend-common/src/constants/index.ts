/**
 * 全站常量：角色、订单状态、消息类型
 */

/** 角色 */
export const ROLE_STUDENT = 1;
export const ROLE_TUTOR = 2;
export const ROLE_ADMIN = 3;

export const ROLE_LABELS: Record<number, string> = {
  [ROLE_STUDENT]: '学生',
  [ROLE_TUTOR]: '老师',
  [ROLE_ADMIN]: '管理员',
};

/** 订单状态：0待确认 1已预约 2授课中 3已完成 4已取消 5已拒绝 */
export const ORDER_STATUS_LABELS: Record<number, string> = {
  0: '待确认',
  1: '已预约',
  2: '授课中',
  3: '已完成',
  4: '已取消',
  5: '已拒绝',
};

export const ORDER_STATUS_TAG_TYPES: Record<number, string> = {
  0: 'warning',
  1: 'primary',
  2: 'info',
  3: 'success',
  4: 'info',
  5: 'danger',
};

/** 家教信息状态：0待审核 1已上架 2已下架 3未通过 */
export const TUTOR_STATUS_LABELS: Record<number, string> = {
  0: '待审核',
  1: '已上架',
  2: '已下架',
  3: '未通过',
};

/** 消息类型：1预约 2订单 3系统 4私信 */
export const MESSAGE_TYPE_LABELS: Record<number, string> = {
  1: '预约',
  2: '订单',
  3: '系统',
  4: '私信',
};

/** 固定预约时段（2 小时一档，档间留 1 小时休息/通勤，中午留午休） */
export const TIME_SLOTS: string[] = [
  '09:00-11:00',
  '13:00-15:00',
  '16:00-18:00',
  '19:00-21:00',
];

/** 预约/调课/候补日期上限：今天起 30 天内（含第 30 天，与后端 BookingRules 一致） */
export const MAX_ADVANCE_DAYS = 30;

/** 老师信用等级：A 金牌 / B 优质 / C 普通 / D 受限（阈值与后端 CreditRules 一致） */
export const CREDIT_LEVEL_LABELS: Record<string, string> = {
  A: '金牌老师',
  B: '优质老师',
  C: '普通老师',
  D: '受限老师',
};

/** 信用分 → 等级字母（与后端 CreditRules.levelIndex 阈值一致：90/75/60） */
export function creditLevelOf(score?: number | null): string {
  const s = score ?? 100;
  if (s >= 90) return 'A';
  if (s >= 75) return 'B';
  if (s >= 60) return 'C';
  return 'D';
}

/** 投诉类型：1爽约 2私改价格 3骚扰辱骂 4虚假信息 5其他 */
export const COMPLAINT_TYPE_LABELS: Record<number, string> = {
  1: '爽约',
  2: '私改价格',
  3: '骚扰辱骂',
  4: '虚假信息',
  5: '其他',
};

/** 投诉状态：0待处理 1成立 2驳回 */
export const COMPLAINT_STATUS_LABELS: Record<number, string> = {
  0: '待处理',
  1: '成立',
  2: '驳回',
};

