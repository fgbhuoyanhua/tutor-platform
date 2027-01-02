/**
 * 全站统一接口类型：与后端 common 包一一对应
 */

/** 后端统一响应体 */
export interface ApiResponse<T = unknown> {
  code: number;
  message: string;
  data: T;
}

/** 分页结果 */
export interface PageResult<T> {
  total: number;
  page: number;
  size: number;
  records: T[];
}

/** 登录返回 */
export interface LoginVO {
  token: string;
  userId: number;
  username: string;
  realName: string;
  role: number;
  avatar: string | null;
  region?: string | null;
}

/** 注册参数（账号密码 + 密保 + 角色资料，无手机号/验证码） */
export interface RegisterDTO {
  username: string;
  password: string;
  realName: string;
  /** 所在城市（必填） */
  region: string;
  role: number;
  /** 密保问题（忘记密码时用于找回） */
  securityQuestion: string;
  /** 密保答案（服务端加密存储） */
  securityAnswer: string;
  /** 学生资料：当前年级 */
  gradeStage?: string;
  /** 学生资料：辅导科目 */
  learningSubject?: string;
  /** 学生资料：学习需求/目标（选填） */
  learningGoal?: string;
  /** 老师资料：就读/毕业院校 */
  school?: string;
  /** 老师资料：专业 */
  major?: string;
  /** 老师资料：当前年级（大一~研三） */
  gradeLevel?: string;
  /** 老师资料：可教学段 */
  teachGrade?: string;
  /** 老师资料：可教学科 subject.id */
  subjectId?: number;
  /** 老师资料：期望时薪（元/小时） */
  price?: number;
  /** 老师资料：教学经验/个人简介 */
  introduce?: string;
}

/** 家教信息（展示用） */
export interface TutorVO {
  id: number;
  userId: number;
  tutorName: string;
  avatar: string | null;
  subjectId: number;
  subjectName: string;
  grade: string | null;
  price: number;
  rating: number;
  introduce: string | null;
  status: number;
  createTime: string;
  /** 历史评价数 */
  evaluateCount?: number;
  /** 已完成订单数（授课经验） */
  finishedOrderCount?: number;
  /** 就读院校（认证通过后展示） */
  school?: string | null;
  /** 专业 */
  major?: string | null;
  /** 年级 */
  gradeLevel?: string | null;
  /** 认证状态：0未提交 1待审 2已认证 3驳回 */
  certStatus?: number;
  /** 认证通过时间 */
  certTime?: string | null;
  /** 信用分 0-100 */
  creditScore?: number;
  /** 等级：A 金牌 / B 优质 / C 普通 / D 受限 */
  creditLevel?: string;
  /** 等级中文名 */
  creditLevelLabel?: string;
  /** 违规累计次数 */
  violationCount?: number;
  /** 推荐分 0~1（仅推荐排序接口返回） */
  recommendScore?: number;
  /** 推荐理由文案（仅推荐排序接口返回） */
  recommendReason?: string;
  /** 所在城市（默认空字符串） */
  city?: string;
  /** 是否处于违规限制接单期 */
  restricted?: boolean;
  /** 当前进行中订单数（仅老师 mine 接口返回，用于下架确认） */
  ongoingCount?: number;
}

/** 老师资格认证记录（老师端"我的认证"与管理员待审列表共用） */
export interface TutorCertVO {
  id: number;
  tutorId: number;
  tutorName: string | null;
  phone?: string | null;
  school: string | null;
  major: string | null;
  gradeLevel: string | null;
  certType: number | null;
  certTypeLabel?: string | null;
  certNo: string | null;
  certUrl: string | null;
  note: string | null;
  /** 本条记录状态：0待审 1通过 2驳回 */
  status: number;
  reviewNote: string | null;
  reviewTime: string | null;
  createTime: string;
  /** 该老师整体认证状态：0未提交 1待审 2已认证 3驳回 */
  certStatus?: number;
}

/** 提交资格认证的请求体 */
export interface CertSubmitDTO {
  school: string;
  major: string;
  gradeLevel: string;
  /** 证明类型：1学生证 2学信网报告 3校园卡 4校园邮箱 5其他 */
  certType: number;
  certNo?: string;
  certUrl?: string;
  note?: string;
}

/** 学生对老师的评价（详情抽屉展示用） */
export interface EvaluationVO {
  id: number;
  orderId: number;
  studentId: number;
  studentName: string;
  /** 被评价老师姓名（学生「我的评价」列表） */
  tutorName?: string;
  score: number;
  content: string;
  reply?: string;
  createTime: string;
}

/** 家教信息（发布/编辑用，与后端 TutorEntity 对应） */
export interface TutorDTO {
  id?: number;
  userId?: number;
  subjectId: number;
  grade: string;
  price: number;
  introduce: string;
  /** 所在城市（选填，最多 50 字） */
  city?: string;
  rating?: number;
  status?: number;
}

/** 家教信息（后端实体映射，管理员审核用） */
export interface TutorEntity {
  id: number;
  userId: number;
  subjectId: number;
  grade: string | null;
  price: number;
  introduce: string | null;
  rating: number;
  status: number;
  createTime: string;
}

/** 订单（列表/详情） */
export interface OrderVO {
  id: number;
  orderNo: string;
  studentId: number;
  studentName: string;
  tutorId: number;
  tutorName: string;
  /** 家教信息表主键（tutor.id），「再次预约」跳转下单用 */
  tutorInfoId?: number | null;
  subjectId: number;
  subjectName: string;
  appointDate: string;
  timeSlot: string;
  totalPrice: number;
  status: number;
  /** 状态中文名（后端统一给出） */
  statusName?: string;
  createTime: string;
  /** 超时提醒次数（0未提醒 1T1 2T2 3T3，管理员再催继续累加） */
  remindCount?: number;
  lastRemindTime?: string | null;
  /** 老师实际开始授课时间 */
  startTime?: string | null;
  /** 确认完成/自动完成时间（历史已完成单可能为空） */
  finishTime?: string | null;
  /** 完成来源：student 学生确认 / timeout 系统超时自动确认 / admin 管理员代确认 */
  finishSource?: string | null;
  /** 完成来源中文标签（后端给出） */
  finishSourceLabel?: string | null;
  /** 授课超时提醒阶段计数：0未提醒 1已提醒学生 2已转管理员 3系统自动完成 */
  finishRemindCount?: number;
  /** 最近一次授课超时提醒时间 */
  finishLastRemindTime?: string | null;
  /** 取消来源：student / timeout / admin */
  cancelReason?: string | null;
  /** 取消来源中文：学生取消 / 系统超时自动关闭 / 管理员代取消 */
  cancelReasonLabel?: string | null;
  cancelNote?: string | null;
  rejectReason?: string | null;
  rescheduleId?: number | null;
  rescheduleStatus?: number | null;
  rescheduleStatusLabel?: string | null;
  rescheduleOldDate?: string | null;
  rescheduleOldSlot?: string | null;
  rescheduleNewDate?: string | null;
  rescheduleNewSlot?: string | null;
  rescheduleApplyTime?: string | null;
  rescheduleHandleTime?: string | null;
  rescheduleRejectReason?: string | null;
}

/** 下单参数 */
export interface AppointmentCreateDTO {
  tutorId: number;
  subjectId: number;
  appointDate: string;
  timeSlot: string;
}

/** 科目分类 */
export interface SubjectEntity {
  id: number;
  name: string;
  parentId: number;
  sort: number;
}

/** 站内消息 */
export interface MessageEntity {
  id: number;
  fromId: number | null;
  toId: number;
  type: number;
  content: string;
  isRead: number;
  createTime: string;
  recalled?: number;
  recalledTime?: string | null;
  deletedFrom?: number;
  deletedTo?: number;
  /** 从通知正文解析出的关联订单号（非持久化，供通知详情展示） */
  relatedOrderNo?: string | null;
}

/** 私信会话（与某用户最近一条消息） */
export interface ConversationVO {
  otherId: number;
  otherName: string;
  otherAvatar?: string | null;
  lastContent: string | null;
  lastTime: string | null;
  unread: number;
}

/** 私聊头像资料卡（公开展示字段） */
export interface PeerProfileVO {
  userId: number;
  tutorId?: number | null;
  name: string;
  role: number;
  roleLabel: string;
  avatar?: string | null;
  region?: string | null;
  subjectName?: string | null;
  grade?: string | null;
  price?: number | null;
  rating?: number | null;
  city?: string | null;
  school?: string | null;
  major?: string | null;
  gradeLevel?: string | null;
  introduce?: string | null;
  certStatus?: number | null;
}

/** 平台统计（管理员） */
export interface StatsVO {
  userCount: number;
  tutorCount: number;
  orderCount: number;
  finishedOrderCount: number;
  studentCount?: number;
  teacherCount?: number;
  adminCount?: number;
  todayNewUsers?: number;
  onlineTutorCount?: number;
  pendingTutorCount?: number;
  pendingOrderCount?: number;
  pendingInterventionCount?: number;
  cancelledOrderCount?: number;
  totalIncome?: number;
  pendingComplaints?: number;
  violationCount?: number;
  statusDistribution?: { status: number; name: string; count: number }[];
  trend?: { date: string; orders: number; users: number }[];
  /** 学科分布：按订单 subjectId 分组；科目缺失归为「未知科目」（subjectId 为 null 表示订单未填科目） */
  subjectDistribution?: {
    subjectId: number | null;
    subjectName: string;
    orderCount: number;
    finishedCount: number;
  }[];
  /** 老师完课排行 Top5（仅统计已完成订单，tutorId 为老师用户ID） */
  topTutorsByFinished?: {
    tutorId: number | null;
    tutorName: string;
    finishedCount: number;
    totalIncome: number;
  }[];
}

/** 学生学习报告汇总（我的学习报告列表项） */
export interface StudyReportSummaryVO {
  id: number;
  orderId: number | null;
  orderNo: string | null;
  tutorId: number | null;
  tutorName: string;
  subjectId: number | null;
  subjectName: string;
  appointDate: string | null;
  timeSlot: string | null;
  status: number | null;
  content: string;
  createTime: string | null;
  updateTime: string | null;
}

/** 老师月度收入 */
export interface IncomeVO {
  month: string;
  orderCount: number;
  totalIncome: number;
}

/** 老师端数据看板 */
export interface TutorDashboardVO {
  totalIncome: number;
  totalOrders: number;
  completedOrders: number;
  pendingOrders: number;
  incomeTrend: IncomeVO[];
  subjectIncome: { subjectId: number; subjectName: string; income: number; orderCount: number }[];
  statusDistribution: { status: number; statusName: string; count: number }[];
  startDate?: string;
  endDate?: string;
  range?: string | null;
}

/** 老师视角"我的学生" */
export interface MyStudentVO {
  studentId: number;
  studentName: string;
  orderCount: number;
  finishedCount: number;
  waitingCount?: number;
  lastDate: string | null;
}

/** 学习档案：学科学时（仅已完成订单） */
export interface StudentArchiveSubjectHoursVO {
  subjectId: number | null;
  subjectName: string;
  finishedCount: number;
  /** 课时数 = 完成次数 × 2 */
  hours: number;
  amount: number;
}

/** 学习档案：近 6 个月每月趋势（无课月份补 0） */
export interface StudentArchiveMonthlyTrendVO {
  /** YYYY-MM */
  month: string;
  finishedCount: number;
  hours: number;
}

/** 学习档案：学习报告条目（原样返回，不重新生成） */
export interface StudentArchiveReportVO {
  id: number;
  orderId: number;
  orderNo: string | null;
  subjectName: string;
  appointDate: string;
  timeSlot: string;
  content: string;
  createTime: string | null;
  updateTime?: string | null;
}

/** 学习档案：学生给本老师的评价条目 */
export interface StudentArchiveEvaluationVO {
  id: number;
  orderId: number;
  orderNo: string | null;
  subjectName: string;
  score: number;
  content: string | null;
  reply: string | null;
  createTime: string | null;
}

/** 老师视角：单个学生学习档案 / 成长汇总 */
export interface StudentArchiveVO {
  studentId: number;
  studentName: string;
  orderCount: number;
  finishedCount: number;
  waitingCount: number;
  lastDate: string | null;
  /** 完成课时（小时）= 已完成订单数 × 2 */
  finishedHours: number;
  /** 累计完成金额（订单快照求和，仅展示） */
  totalAmount: number;
  subjectHours: StudentArchiveSubjectHoursVO[];
  monthlyTrend: StudentArchiveMonthlyTrendVO[];
  reportCount: number;
  reports: StudentArchiveReportVO[];
  evaluationCount: number;
  /** 评价均分（2 位小数；无评价为 null） */
  averageScore: number | null;
  evaluations: StudentArchiveEvaluationVO[];
}

/** 用户信息（管理员用户管理用） */
export interface UserEntity {
  id: number;
  username: string;
  realName: string;
  phone?: string | null;
  role: number;
  status: number;
  createTime: string;
  /** 本自然月有效违规次数（管理员用户列表返回） */
  monthlyViolationCount?: number;
  /** 违规限制接单截止时间 */
  restrictUntil?: string | null;
  /** 账号冻结截止时间 */
  freezeUntil?: string | null;
  /** 是否永久封禁 */
  banned?: boolean;
  creditScore?: number | null;
  violationCount?: number | null;
  penaltyOffline?: number | null;
  /** 家教信息状态：0待审核 1已上架 2已下架（非老师为空） */
  tutorStatus?: number | null;
  /** 密保问题（未设置时为空；密保答案不返回） */
  securityQuestion?: string | null;
  /** 学生注册资料：当前年级 */
  gradeStage?: string | null;
  /** 学生注册资料：辅导科目 */
  learningSubject?: string | null;
  /** 学生注册资料：学习需求/目标 */
  learningGoal?: string | null;
}

/** 课时账单逐笔明细（订单快照） */
export interface BillItemVO {
  orderId: number;
  orderNo: string;
  studentName: string;
  subjectName: string;
  appointDate: string;
  timeSlot: string;
  durationMinutes: number;
  unitPrice: number;
  amount: number;
  status: number;
  statusName: string;
}

/** 老师月度课时账单 */
export interface BillVO {
  month: string;
  finishedCount: number;
  finishedMinutes: number;
  totalAmount: number;
  pendingCount: number;
  items: BillItemVO[];
}

/** 投诉举报（学生端/管理端共用） */
export interface ComplaintVO {
  id: number;
  complainantId: number;
  complainantName: string;
  tutorId: number;
  tutorName: string;
  orderId: number | null;
  orderNo: string | null;
  type: number;
  typeLabel: string;
  content: string;
  evidenceUrl: string | null;
  /** 0待处理 1成立 2驳回 */
  status: number;
  statusLabel: string;
  handlerId: number | null;
  handleNote: string | null;
  handlerTime: string | null;
  deductScore: number;
  createTime: string;
}

/** 提交投诉请求体 */
export interface ComplaintCreateDTO {
  tutorId: number;
  orderId?: number | null;
  /** 1爽约 2私改价格 3骚扰辱骂 4虚假信息 5其他 */
  type: number;
  content: string;
  evidenceUrl?: string | null;
}

/** 推荐排序权重（后端配置项映射） */
export interface RecommendWeights {
  cert: number;
  rating: number;
  finish: number;
  credit: number;
}

/** 老师违规记录（管理端「违规记录」页） */
export interface TutorViolationVO {
  id: number;
  tutorId: number;
  tutorName: string;
  /** 1投诉成立 2超时未确认 3频繁拒绝 4低分评价 */
  type: number;
  typeLabel: string;
  /** 关联单据类型：complaint / appointment */
  refType: string | null;
  refId: number | null;
  /** 本次扣减信用分（正数） */
  deduct: number;
  reason: string | null;
  operatorId: number | null;
  operatorName: string;
  /** 1有效 0已撤销 */
  status: number;
  createTime: string;
}

/** 热门家教榜条目 */
export interface TutorRankingVO {
  tutorId: number;
  name: string;
  subjectName: string | null;
  price: number;
  rating: number;
  completedOrders: number;
  favoriteCount: number;
  creditScore: number;
  school?: string | null;
  certStatus?: number;
  gradeLevel?: string | null;
}

/** 候补记录 */
export interface WaitlistVO {
  id: number;
  /** 家教信息 tutor.id */
  tutorId: number;
  /** 老师 user.id */
  tutorUserId: number;
  tutorName: string | null;
  subjectName: string | null;
  appointDate: string;
  timeSlot: string;
  /** 0等待中 1已通知 2已转化 3已取消 4已过期 */
  status: number;
  statusLabel: string;
  createTime: string;
  notifiedAt?: string | null;
  expireTime?: string | null;
  studentId?: number;
  studentName?: string | null;
  queuePosition?: number | null;
}

/** 加入候补参数 */
export interface WaitlistCreateDTO {
  tutorId: number;
  appointDate: string;
  timeSlot: string;
}

/** 系统公告 */
export interface AnnouncementEntity {
  id: number;
  title: string;
  content: string;
  /** 0草稿 1已发布 */
  status: number;
  /** 1置顶 */
  pinned: number;
  createBy?: number | null;
  createTime: string;
  updateTime?: string | null;
  /** 当前登录用户是否已读 */
  isRead?: boolean;
}

/** 新增/编辑公告参数 */
export interface AnnouncementSaveDTO {
  title: string;
  content: string;
  pinned?: number;
}

/** 管理员操作日志 */
export interface AdminLogEntity {
  id: number;
  adminId: number;
  adminName: string | null;
  action: string;
  targetType: string | null;
  targetId: number | null;
  detail: string | null;
  createTime: string;
}

/** 管理端家教审核详情 */
export interface AdminTutorAuditVO {
  id: number;
  userId: number;
  tutorName: string;
  username?: string | null;
  avatar?: string | null;
  phone?: string | null;
  subjectId: number;
  subjectName?: string | null;
  grade?: string | null;
  gradeLevel?: string | null;
  price: number;
  introduce?: string | null;
  city?: string | null;
  school?: string | null;
  major?: string | null;
  status: number;
  certStatus?: number | null;
  certTime?: string | null;
  /** 最新一条资格认证申请明细 */
  certType?: number | null;
  certNo?: string | null;
  certUrl?: string | null;
  certNote?: string | null;
  certCreateTime?: string | null;
  creditScore?: number | null;
  createTime?: string | null;
}

export interface TutorOptionVO {
  tutorId: number;
  tutorName: string;
  subjectName?: string | null;
  tutorStatus?: number | null;
}

/** 学生可候补时段 */
export interface WaitlistSlotVO {
  tutorId: number;
  appointDate: string;
  timeSlot: string;
  waitCount: number;
  queueLength: number;
}

export interface UnreadCountsVO {
  noticeUnread: number;
  privateUnread: number;
  total: number;
}

export interface AdminContactVO {
  adminId: number | null;
  adminName: string;
  email: string;
  phone: string;
  qq: string;
  wechat: string;
  tip: string;
}

/** WebSocket 一次性连接票据（POST /api/realtime/ticket，需登录） */
export interface RealtimeTicketVO {
  /** 一次性随机票据，仅用于 WebSocket 握手 query 参数 */
  ticket: string;
  /** 有效期（秒），默认 60 */
  expiresIn: number;
}

/** WebSocket 服务端推送的轻量事件（不含消息正文，仅提示刷新 REST 数据） */
export type RealtimeEvent =
  | { type: 'ready' }
  | {
      type: 'message';
      category: 'private' | 'notice';
      messageId: number | null;
      fromId: number;
      occurredAt: string;
    }
  | { type: 'announcement'; announcementId: number | null; occurredAt: string }
  | { type: 'conversation'; action: 'recall'; peerId: number | null; occurredAt: string }
  | { type: 'pong'; ts: number };

/** 教师可授课时间（一期）：周模板单格 */
export interface TutorAvailabilityRuleVO {
  weekday: number;
  timeSlot: string;
  enabled: boolean;
}

/** 教师可授课时间（一期）：日期例外（老师本人可见 note） */
export interface TutorAvailabilityExceptionVO {
  id: number;
  date: string;
  timeSlot: string;
  available: boolean;
  note: string | null;
}

/** 教师可授课时间（一期）：未来30天未完成订单计数 */
export interface TutorUpcomingActiveOrderVO {
  date: string;
  timeSlot: string;
  count: number;
}

/** 教师可授课时间（一期）：老师自己的排班总览 */
export interface TutorAvailabilityVO {
  templateConfigured: boolean;
  rules: TutorAvailabilityRuleVO[];
  exceptions: TutorAvailabilityExceptionVO[];
  upcomingActiveOrders: TutorUpcomingActiveOrderVO[];
}

/** 教师可授课时间（一期）：公开可约时段（只读，不含备注/模板细节） */
export interface TutorSlotAvailabilityVO {
  date: string;
  timeSlot: string;
  available: boolean;
}

/** 教师可授课时间（二期扩展）：批量日期例外（批量节假日/连续停课）请求 */
export interface TutorAvailabilityBatchExceptionDTO {
  startDate: string;
  endDate: string;
  /** 为空/不传表示四档全部 */
  timeSlots?: string[];
  available: boolean;
  note?: string;
}
