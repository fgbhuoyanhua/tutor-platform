# 2026-12-20 第三次逐条复核（对照《修复提示词-2026-12-20-复核补漏》全文）

> 起因：用户表示“感觉你改的那些错误还是有没有改的，再全部检查一遍。对着那个新发的那份提示词”。
> 本目录记录本次逐条复核的结论、补修代码与验证结果。复核基线：本地 main `af46b1f`（领先 origin/main 3 个提交：50073da / 668c37d / af46b1f，未 push）。

## 一、逐条复核结论（提示词 一～四）

| 提示词条目 | 复核方式 | 结论 |
|---|---|---|
| 一.1 两日历选月/跨月/快捷 | 读 `StudentCalendar.vue` / `TutorCalendar.vue`：`el-date-picker type=month`、上一周/本周/下一周、`loadRange` 整月+两端跨月周 | 已实现 |
| 一.2 Web 我的学生 | `MyStudents.vue` 卡片可点、抽屉统计/订单/报告/发消息；`myStudents/myStudentSummary` 同口径 | 已实现 |
| 一.3 找家教卡片半屏+弹窗滚动 | 读 CSS：无固定 `height:245px`、`flex-wrap`、`@media`、`scroll-dialog`；对齐既有截图 20/21/22 | 已实现 |
| 一.4 MyTutor 认证材料预览 | `getBlob`→Blob URL→页内 dialog，revoke 清理；待审/驳回/重新认证三分支齐全 | 已实现 |
| 一.5 已评价订单刷新丢失 | `loadEvaluatedIds()` 每次 load 调用 `getMyEvaluatedOrderIds` | 已实现 |
| 一.6 解除限制接单 | `clearRestriction` / `clearRestrictionKeepOffline` / `restoreAfterPenalty` + 缓存失效 + `@AdminLog` 带原因 | 已实现（日志长度边界见问题 1） |
| 一.7 管理员统计口径 | `onlineTutorCount`=tutor.status=1；`pendingInterventionCount` 与待介入列表同口径 | 已实现 |
| 一.8 铃铛不混私信未读 | `noticeUnread+annUnread`、`readAll` 只清通知+公告、菜单角标单独显示私信 | 已实现 |
| 一.9 联系管理员入口 | `MessageCenter.vue` contactAdmin → `getAdminContact()` → 会话 | 已实现 |
| 一.10 其余半成品 | from 返回、调课申请时间/筛选标签/reset 清 query、投诉页内预览+概览筛选、三处页脚、公告加载更多、敏感操作必填原因、TutorAudit 必填、账单去重、候补去下单带参 | 已实现（原因长度边界见问题 1/2） |
| 二.1 移动端订单操作后错页 | `resetAndLoad()` 三处调用 | 已实现 |
| 二.2 私信未读字段 | 读 `c['unread']` | 已实现 |
| 二.3 认证待审隐藏入口 | `certStatus==1` 隐藏按钮并提示等待审核 | 已实现 |
| 二.4 学生详情统计 | 顶部统计改走 `getMyStudentSummary`，与卡片同口径 | 已实现 |
| 二.5 移动端 8 项 | 日历状态文字、PDF 卡片、候补 onShow 刷新、首页地区 onShow、公告/通知已读隔离、累计收入下钻 status=3、报告错误区分、通知死字段删除、通知/公告加载更多 | 已实现 |
| 三.1 学生并发双订 | 代码已有 `userMapper.lockById` + `rescheduleAccept` 学生锁；**但缺少真实多线程并发测试** | 补测试（见问题 3） |
| 三.2 调课并发 pending | 订单行 `lockById` + `uk_reschedule_pending`；**缺真实并发测试** | 补测试（见问题 3） |
| 三.3 候补并发通知 | 队首 CAS 失败直接返回 + `uk_waitlist_notified` + `supersedeOtherNotified`；**缺真实并发测试** | 补测试（见问题 3） |
| 三.4 拒绝原因 | Controller 已有可选 `reason`，落 `cancel_note` / `reschedule.reject_reason`；**截断 300 与列宽 255 不符（真 bug）** | 已修（见问题 1） |
| 三.5~三.8、三.10、三.11 | 统计口径 / clearRestriction / 去掉日志角色 / 白名单 DTO / 最近 200 条 / 编译通过 | 已实现 |
| 三.9 头像 5MB | multipart 6MB/8MB + 业务 5MB | 已实现 |
| 四.1 迁移入库与文档 | 迁移+init.sql 已入库；**README 未写增量顺序、交接单第五节漏了 20261218 两个迁移脚本** | 已补文档（见问题 4） |
| 四.2 脏样例 | 只读 SQL 核对：未来已完成=0、活动状态旧时段=0、id=1464 已迁 2026-12-18 | 已清理 |
| 四.3 交接单顶部/速查 | 顶部已更新；**答辩速查与“下次第一步”仍有 212/28、89/356、265 旧数字** | 已修（见问题 4） |
| 四.4 证据 / 四.5 报告 | 证据目录与前两轮证据齐全 | 本目录 = 第三轮证据 |

## 二、本次发现并已修复的问题

### 问题 1：拒绝原因截断 300 字 > 数据库列 varchar(255)，256~300 字直接写库失败（P1）
- `appointment.cancel_note`、`reschedule.reject_reason`、`tutor_cert.review_note`、`admin_log.detail` 实际列宽均为 `varchar(255)`（`message.content` 为 `varchar(500)`）。
- 原代码 `OrderServiceImpl` 两处按 300 截断；`TutorCertServiceImpl.audit` 对 reviewNote 完全不截断；`AdminLogAspect` 对 detail 不截断（`@AdminLog` 的「解除接单限制」固定文案约 41 字 + 长原因会超 255，插入失败被 catch 吞掉 → 敏感操作无日志）。
- 修复：
  - `OrderServiceImpl` 拒绝预约 / 拒绝调课原因截断改为 **255**；
  - `TutorCertServiceImpl.audit` reviewNote 截断为 **255**；
  - `TutorServiceImpl.audit` 驳回通知原因截断为 **200**；
  - `AdminLogAspect` detail 截断为 **255**；
  - `MessageServiceImpl.send` 统一兜底：content 超过 **500** 截断（所有调用方受益）。
- 单测（+3）：`OrderServiceFinishTest.rejectWithOverlongReasonTruncatedTo255`、`OrderServiceRescheduleTest.rejectWithOverlongReasonTruncatedTo255`、`TutorCertServiceTest.auditRejectOverlongReasonTruncatedTo255`。

### 问题 2：敏感操作/驳回/拒绝原因输入框没有长度上限（P2）
- `UserManage.vue` 4 个原因弹窗、`TutorAudit.vue` 2 个驳回弹窗、`OrderList.vue` 2 个拒绝原因弹窗只有非空校验。
- 修复：分别加 `reasonValidator`（必填且 ≤100 字）、`rejectReasonValidator`（必填且 ≤100 字）、`optionalReasonValidator`（选填且 ≤200 字）；后端同时按列宽截断兜底。

### 问题 3：缺少提示词明确要求的“真实多线程并发测试”（P1 验证缺口）
- 此前只有 `ConcurrencyConstraintTest`（唯一索引/行锁 SQL 静态验证）、`OrderServiceCreateTest`（Mockito 断言 lock 调用顺序）、`WaitlistServiceTest`（CAS 返回 0 分支），没有真正让两个线程并发进入 `@Transactional` 服务方法。
- 新增 `backend/src/test/java/com/tutor/platform/service/ConcurrencyIntegrationTest.java`（`@SpringBootTest`，非事务回滚、测试后精确清理，消息只删测试期间新增行）：
  1. `concurrentCreateSameStudentOnlyOneSucceeds`：学生 4 同时向王老师(1)+临时上架的李老师(2) 并发下单同一时段 → 1 成功 1 笔 `BizException("你在这个时段已有其他课程，请选择其他时间")`，库中有效订单=1；
  2. `concurrentRescheduleRequestsOnlyOnePending`：同一已预约订单两线程并发 `rescheduleRequest` → 1 成功 1 笔 `BizException(409,"已有待处理的调课申请，请等待老师回复")`，库中 pending=1；
  3. `concurrentSlotReleasedNotifiesOnlyOneAndSupersededByOtherOrder`：同一时段两名候补、两线程并发 `onSlotReleased` → 仅 1 条 `status=1`、另 1 条仍 `status=0`；再由另一学生 `onOrderCreated` → 已通知记录转为 2/4、不再有 `status=1`。

### 问题 4：文档口径与迁移顺序（P2）
- 交接单第五节迁移顺序漏了 `migration_20261218_waitlist_announcement_city_penalty.sql`、`migration_20261218_penalty_idempotent.sql`（20261220 依赖它们建的 `slot_waitlist` 与处罚列，按旧清单跑存量库会失败）。
- 交接单第十节答辩速查仍是 `89 接口 / 356 组合 / 212 用例 / 28 测试类`，第十一节“下次第一步”仍是 `265`；README 第 96 行仍是 `261/35` 且未写存量库增量迁移顺序。
- 已同步更新两份交接单（内容保持一致）+ README。

## 三、验证命令与实际结果（2026-12-20 第三轮）

```powershell
# 后端全量单测（先删 target/classes、target/maven-status 防增量编译漏测）
cd E:\毕业设计\project\backend
$env:JAVA_HOME='D:\JavaWeb\jdk-17.0.18'; $env:Path="D:\JavaWeb\jdk-17.0.18\bin;$env:Path"
& 'E:\毕业设计\project\.tools\apache-maven-3.9.16\bin\mvn.cmd' -o test
```
- 结果：**EXIT=0，Tests run: 286, Failures: 0, Errors: 0, Skipped: 0，BUILD SUCCESS**；surefire 报告 **39 个测试类**（较上一轮 +6 用例、+1 测试类）。
- `ConcurrencyIntegrationTest`：Tests run: 3, Failures: 0, Errors: 0，耗时 3.944s。

```powershell
# Web 构建
cd E:\毕业设计\project\web-app
$env:TEMP='E:\毕业设计\project\.tmp_compile'; $env:TMP=$env:TEMP; $env:Path='D:\;' + $env:Path
& 'D:\node.exe' 'D:\node_modules\npm\bin\npm-cli.js' run build
```
- 结果：**EXIT=0，✓ built in 20.07s**（仅既有 chunk>500kB 提示）。

```sql
-- 测试后数据库基线核对（实际查询输出）
appointment=22, message=186, admin_log=60, user=5, tutor=2, slot_waitlist=4, reschedule=2
tutor.id=1 status=1；tutor.id=2 status=0（测后恢复）
order_no LIKE 'IT-CC-%' 残留 = 0；未来候补残留 = 0；message id>2700 残留 = 0
```

- 说明：本轮未改移动端代码，未重跑 HBuilderX/微信开发者工具；Web 仅改 3 个弹窗校验函数并重新构建通过。