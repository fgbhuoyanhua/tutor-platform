# 2026-12-20 复核补漏 · 验证命令与实际结果

> 项目：`E:\毕业设计\project`（main，起点提交 `95ce36f`，代码提交 `6ada41d`，本轮全部验证完成后已提交并 push 至 origin/main）
> 证据目录：本文件所在目录；Web 证据在 `web\`，移动端证据在 `mobile\`。
> 所有验证日期：2026-12-20；运行中后端为本轮最新 `backend\target\tutor-platform-backend-1.0.0.jar`（8080）。

## 1. 后端单测

```powershell
$env:JAVA_HOME='D:\JavaWeb\jdk-17.0.18'; $env:Path="D:\JavaWeb\jdk-17.0.18\bin;$env:Path"
Set-Location 'E:\毕业设计\project\backend'
& 'E:\毕业设计\project\.tools\apache-maven-3.9.16\bin\mvn.cmd' -o test
```

- 最终结果（`.tmp_compile\mvn_test_final.log`）：**Tests run: 280, Failures: 0, Errors: 0, Skipped: 0；BUILD SUCCESS**；surefire 报告 **38 个测试类**。
- 新增/修改关键测试：
  - `BookingRulesFollowupTest`：四档时段、非法时段、今天/+30 天允许、-1/+31 拒绝。
  - `AdminControllerFollowupTest`：clearRestriction 正常用户走 `restoreAfterPenalty`+`clearRestriction`+缓存清理，禁用用户不走恢复；stats 口径。
  - `ConcurrencyConstraintTest`（`@SpringBootTest`+`@Transactional` 真实库）：`lockById`、候补同老师同时只允许一个 status=1 通知、调课同一订单只允许一条 pending。
  - `OrderServiceCreateTest`：InOrder 断言先锁学生再锁老师。
  - `OrderServiceRescheduleTest`：申请/同意调课锁顺序、拒绝带原因落库并通知。
  - `TutorServicePublishTest`：publish/update 忽略敏感字段。
  - `WaitlistServiceTest`：队首 CAS 失败直接返回，不顺延通知下一位。
- 过程中失败与修复（留档）：
  - `mvn_test_1.log`：`TutorServiceOnlineOfflineTest` NPE，原因为 `TutorServiceImpl.update` 的 patch 未 set userId；补 `patch.setUserId(old.getUserId())` 后通过。
  - `mvn_test_2.log`：`WaitlistServiceTest.onSlotReleasedNotifiesOnlyHead` 旧断言期望队首 CAS 失败后通知第二位（正是被修 bug）；改为断言直接返回且不再调用第二位后全绿。

## 2. 数据库迁移与 init.sql

- 正式迁移：`backend\sql\migration_20261220_acceptance_followup.sql`（幂等，可重复执行；已实际执行）。
- `backend\sql\init.sql` 临时库验证：

```powershell
# 将 init.sql 中 tutor_platform 替换为 tutor_init_check，避免 DROP 真实库；执行后核对再 DROP 临时库
& 'D:\Program Files\MySQL\MySQL Server 8.0\bin\mysql.exe' -uroot -proot < E:\tmp_init_check.sql
```

- 结果：退出码 0；临时库 **16 张表**、`subject` 种子 **6 条**；核对后 DROP 临时库并删除 `E:\tmp_init_check.sql`。**严禁直接对 tutor_platform 执行 init.sql（含 DROP TABLE）。**
- 数据清理验证（真实库）：

```sql
SELECT COUNT(*) future_done FROM appointment WHERE status=3 AND appoint_date > '2026-12-20'; -- 0
SELECT COUNT(*) bad_slot_active FROM appointment WHERE status IN (0,1,2)
  AND time_slot NOT IN ('09:00-11:00','13:00-15:00','16:00-18:00','19:00-21:00'); -- 0
SELECT id,student_id,tutor_id,appoint_date,time_slot,status FROM appointment WHERE id=1464;
-- 1464 / 156 / 2 / 2026-12-18 / 19:00-21:00 / 3
```

- 当前数据基线（测后核对恢复）：`appointment=22（status 1=4、3=7、4=10、5=1） / message=186 / admin_log=60 / user=5 / tutor=2 / tutor_violation=3 / tutor_cert=5 / slot_waitlist=4 / evaluation=6 / study_report=6`。

## 3. 后端运行与真实 HTTP/接口

- 打包（先停 8080 再打）：`mvn -o -q package -DskipTests` 退出码 0；jar 约 45–50MB。后台启动 java，日志 `.tmp_compile\backend_run.out|err`，健康 `GET /actuator/health` 正常。
- admin `GET /api/admin/stats`：`onlineTutorCount=1, pendingTutorCount=1, pendingOrderCount=0, pendingInterventionCount=0, orderCount=22, totalIncome=1220`。
- tutor01 `GET /api/tutors/my-students`：2 人；student156 `orderCount4/finished1/waiting3/lastDate=2026-12-18`，student4 `7/6/1/2026-10-31`；`GET /api/tutors/my-students/4` 同口径。
- 上传超限真实 HTTP：>5MB 头像返回 `{"code":400,"message":"头像不能超过 5MB"}`；7MB 返回 `{"code":400,"message":"上传文件不能超过 5MB"}`（multipart 6MB/8MB 留余量）。
- 管理日志带原因：真实调用 `PUT /api/admin/users/156/status?status=0&reason=复核测试停用` / 启用；`GET /api/admin/logs` 详情为「禁用用户，原因：复核测试停用」「启用用户，原因：复核测试恢复」，证明 `@AdminLog` SpEL `#reason` 生效。测后 student02 状态恢复 `status=1`。
- 消息未读：tutor01 `GET /api/messages/unread-counts` 返回 `{"noticeUnread":0,"privateUnread":1,"total":1}`（私信测试后已单条已读恢复）。

## 4. Web 构建与真实浏览器（Playwright）

```powershell
$env:TEMP='E:\毕业设计\project\.tmp_compile'; $env:TMP='E:\毕业设计\project\.tmp_compile'
Set-Location 'E:\毕业设计\project\web-app'
& 'D:\npm.cmd' run build
```

- 结果（`.tmp_compile\web_build.log`）：**EXIT=0，built in ~21.7s**（仅 chunk>500kB 提示）。此前首轮 TS 报错已修：`StatsVO.pendingInterventionCount` 缺失、`OrderList.vue` 动态状态标签 TS7015。
- Playwright 脚本在 `.tmp_compile\pw\web_smoke.cjs`（chromium 1248），**25/25 PASS**，结果 `web\web-smoke-result.json`，截图 `01`~`11`：
  - 登录页页脚+隐私政策弹窗；老师侧栏；我的学生 2 卡片→抽屉统计/发消息/8 笔订单；授课日历月份切到 2026-10（周 09-28~10-04，加载范围 2026-10-01~10-31）+日期跳 2026-12-18；累计收入下钻 `/orders?startDate=2026-07-01&endDate=2026-12-20` 并显示筛选标签；消息中心联系管理员→出现“返回老师列表”；订单筛选标签“状态：已预约”可关闭清除；学生订单/日历月份选择器/投诉页；候补跳转 `/tutors?tutorId=1&date=2026-12-26&slot=09:00-11:00` 自动开“预约家教”弹窗且预填 09:00-11:00；管理统计文案「待介入订单（超过 T3 时限）/待确认订单（全部待老师接单）」；重置密码必填原因（空提交提示“请填写操作原因”，取消不落库）；家教审核驳回必填理由（空提交提示“驳回理由不能为空”，取消不落库）。
  - 首轮失败记录：新公告弹窗遮挡（测试辅助关闭后通过）；`MessageCenter` 返回按钮仅在已有活跃会话渲染，测试按“先点管理员会话→出现按钮”顺序通过。
- 补充专项 `.tmp_compile\pw\web_extra.cjs`，**6/6 PASS**，结果 `web\web-extra-result.json`，截图 `12`~`16`：
  1. 临时给 tutor2 造 `penalty_offline=1/penalty_level=1/restrict_until=+1天` → 李老师行显示「解除接单限制」。
  2. 点击弹出必填原因框（`12-clear-restriction-reason.png`）→ 填「复核测试解除限制」确认 → 提示「已解除接单限制」、按钮消失（`13`）。测后恢复 tutor2 原值 `status=0/penalty_* =0/restrict_until=NULL`。
  3. 临时置 tutor1 `cert_status=2` 且最新 `tutor_cert id=10` 填回真实证明材料 URL → 显示「查看已上传材料」。
  4. 点击页内预览，`/api/tutor-cert/file/...png` 返回 **200**（带 Bearer 拉 Blob，无 401），弹窗内 `<img>=1`（`14-cert-preview.png`）。测后恢复 `cert_status=0`、`id=10.cert_url=NULL`。
  5. 临时发一条 student01→tutor01 私信：未读数 `{"noticeUnread":0,"privateUnread":1,"total":1}`；侧栏「我的消息」角标=1，顶部铃铛无角标（`15-bell-vs-private-unread.png`）→ 顶部铃铛不混私信未读。测后消息回已读。
  6. 学生订单 `?status=3`：已完成 6、已评价 5、期望可评价按钮 1、实际「评价老师」按钮 1（已评价订单不再出现按钮），`16-evaluated-orders.png`。
- 认证状态专项 `.tmp_compile\pw\web_cert_states.cjs`，**4/4 PASS**，结果 `web\web-cert-states-result.json`，截图 `17`/`18`：
  - 待审核（`cert_status=1`）：显示「等待管理员审核」+「查看已提交材料」入口，点击页内预览 200 无 401（`17-cert-pending-preview.png`）。
  - 已驳回（`cert_status=3`）：显示「上次认证未通过」+「查看已上传材料」入口，点击页内预览 200 无 401（`18-cert-rejected-preview.png`）。
  - 说明：`MyTutor.vue` 初次实现仅在已认证展示材料，复核提示词要求待审核/已驳回也能看，本轮已补齐模板并重跑 build 与上述用例。测后 tutor1 `cert_status=0`、`id=10.cert_url=NULL` 已恢复。

## 5. 移动端（uni-app x → 微信小程序）

```powershell
& 'E:\HBuilderX\cli.exe' launch mp-weixin --project 'E:\毕业设计\project\mobile-app' --compile true --continue-on-error true *> .tmp_compile\mp_compile.log
# 必须清微信开发者工具编译缓存，否则沿用旧 JS 缓存导致误判
& 'D:\微信web开发者工具\cli.bat' close --project 'E:\毕业设计\project\mobile-app\unpackage\dist\dev\mp-weixin'
& 'D:\微信web开发者工具\cli.bat' cache --clean compile --project 'E:\毕业设计\project\mobile-app\unpackage\dist\dev\mp-weixin'
& 'D:\微信web开发者工具\cli.bat' open --project 'E:\毕业设计\project\mobile-app\unpackage\dist\dev\mp-weixin'
& 'D:\微信web开发者工具\cli.bat' auto --project 'E:\毕业设计\project\mobile-app\unpackage\dist\dev\mp-weixin' --auto-port 9420
```

- 编译（`.tmp_compile\mp_compile.log`）：EXIT=0，**25 个页面全部编译成功**，产物 `mobile-app\unpackage\dist\dev\mp-weixin`。
- 踩坑留档：首次“仅编译”后微信开发者工具仍运行旧 JS 缓存（新 WXML+旧统计值），表现为学生详情 8/1/3/2026-12-29、日历 0 条；清 compile cache 重开后正常，**无需改业务代码**。miniprogram-automator `.data()` 在 uni-app x 编译后字段名被压缩，改用真实 DOM `<text>` 全文+真实 tap+`mp.screenshot`。
- 主回归 `.tmp_compile\mp\mobile_smoke.cjs`：**17/17 PASS**，结果 `mobile\mobile-smoke-result.json`，截图 `01`~`10`：学生首页含王老师、订单 14 条含已预约/已取消、消息 Tab 通知12/私信1/公告3、公告 Tab 3 条、投诉页；老师工作台/订单/我的学生 2 人（测试学生 4/1/3 最近 2026-12-18；张同学 7/6/1 最近 2026-10-31）、学生详情「全部订单记录 8 条 / 4 总预约 / 1 已完成 / 3 待上 / 最近上课日期 2026-12-18」与列表一致、授课日历「2026-12-18 19:00-21:00 测试学生 · 数学 已完成」、收入页 9/7/0、累计收入下钻订单带筛选、认证未认证表单、老师详情王老师、首页正常。
- 专项：
  - `msg_test.cjs`（`mobile\message-unread-test.log`）：初始 `通知 12 | 私信 1 | 公告 3`；点「全部已读」后顶部通知红点消失（`通知 | 私信 1 | 公告 3`），切公告 Tab 仍 3 条且显示未读（`ANN_STILL_UNREAD true`）。通知标题总数 12 是总条数非未读数。
  - `cert_test.cjs`（`mobile\cert-pending-test.log`）：临时 `tutor1.cert_status=1` → 显示「当前状态 待审核 / 材料已提交，等待管理员审核…审核期间暂不能重复提交」，无提交/更新按钮（`HAS_SUBMIT_BUTTON false`）；测后恢复 `cert_status=0` 并确认。
  - `order_action_test.cjs`（`mobile\order-action-page1-test.log/.json`）：tutor01 订单第一页 10 条，首单 `20261220102047160406`、第三条 `20261220102029351306` 即 1464；点「查看/编辑报告」→「保存报告」→ `saved=true`；保存后仍 `ORDER_CARD_COUNT 10`、`RESULT true`，未跳第 2 页。`PANEL_OPEN` 文本匹配 false 仅因标签文案匹配方式，面板实际已打开并保存；报告内容仍为 `老师修改后的报告第一行\n第二行内容`，仅 update_time 变化。

## 6. 测试副作用与恢复

- `student02(id156)` 曾停用后启用，已恢复 `status=1`；admin_log 新增 2 条带原因启停日志。
- `student01` 移动端「通知全部已读」清掉通知未读，公告未读保持 3。
- `order1464` 报告通过小程序保存原内容（仅 update_time 变）。
- tutor1 `cert_status` 临时置 2/1/3 后恢复 **0**；tutor2 处罚字段临时造 `penalty_offline=1/penalty_level=1/restrict_until=+1天` 并真实解除后恢复 **status=0、penalty_offline=0、penalty_level=0、restrict_until=NULL、penalty_period=NULL**；`tutor_cert id=10.cert_url` 临时填 URL 后恢复 **NULL**；临时私信 2697/2698 已置 `is_read=1`。
- 管理员日志新增若干测试操作记录（含解除限制「复核测试解除限制」）属于审计留痕，未删除。最终核对 `admin_log=60`（权限扫描临时审计行已清理）。

## 7. 2026-12-20 收尾补测（权限矩阵全量重跑 + Web/移动端剩余实机项）

> 用户追加“该做的都做完”后，对上一轮留的“待重测/未逐项实机”全部补齐；补测中发现 Web 投诉页缺状态概览，已补代码并重新构建、实机验证后再提交。

### 7.1 接口总数/Controller 数/权限矩阵全量重跑

- 脚本：`.tmp_compile\permission_scan_v3.py`（由 `.tools\permission_scan_v2.py` 复制并补齐本轮新增 18 个接口的期望规则、更新证据输出目录）；原脚本未改动。
- 运行命令（Python 3.8，后端 8080 运行中）：

```powershell
& 'E:\Users\33846\AppData\Local\Programs\Python\Python38\python.exe' 'E:\毕业设计\project\.tmp_compile\permission_scan_v3.py' *> 'E:\毕业设计\project\.tmp_compile\permission_scan_v3.out'
```

- 结果（`permission\permission-matrix.json`、`permission\permission-scan.log`）：
  - **接口 107 个 / Controller 18 个**（角色限制 69、公开 15、登录即可 23）。
  - 4 身份（student / tutor / admin / anonymous）共 **428 个组合，executed=428，skipped=0，pass=428，fail=0**。
  - 未登录 **401=92**；角色不匹配 **403=137**；HTTP **500=0**；应拦未拦 `role_bypass=0`/`anon_bypass=0`；额外横向越权探针（学习报告/资格证明/投诉证据非本人读取）均 403。
  - 临时账号 3 个清理；`admin_log` 中 3 条测试审计行清理；扫描前后 DB 基线一致，**database_baseline_restored=True**（`user=5/tutor=2/appointment=22/message=186/admin_log=60/evaluation=6/tutor_violation=3/subject=6`）。
- 页面数核定：Web 路由组件 **28 个页面**（登录/注册 2 + 登录后业务页 26）；移动端 `pages.json` **25 个页面**。

### 7.2 Web 端补充修复与 Playwright 实机（11/11 PASS）

- 补测发现并修复：`web-app/src/views/student/Complaint.vue` 先前未真正加入“我的投诉”状态概览/筛选/空状态说明；本次补 `overviewCards`（全部/待处理/已成立/已驳回）、`mineFilter/filteredMine`、可点击概览卡与说明文字、对应 CSS。改后 `npm run build` **EXIT=0**（~21.27s，仅 chunk 警告）。
- 测试环境：后端 jar（`http://127.0.0.1:8080`）、Vite（`http://127.0.0.1:5173`）；临时造数：22 条测试公告（总 25 条）+ 1 条 PDF 证据投诉（id=47，内容 `【复核测试】PDF证据投诉`）；测后全部清理恢复。
- 脚本 `.tmp_compile\pw\web_remaining.cjs`（Playwright chromium 1248），结果 `web\web-remaining-result.json`，截图 `19`~`26`，**11/11 PASS**：
  1. 注册页页脚含 © 2026/仅供学习与演示，点击“隐私政策”弹窗正文可见（`19-register-privacy.png`）。
  2. 学生找家教 760×900 半屏：卡片宽 492 ≤ 760、头像 48×48 未压缩、页面 `scrollWidth=760` 无横向溢出（`20-tutorlist-halfscreen.png`）。
  3. 智能推荐/热门家教榜弹窗 `.el-dialog__body` 计算样式 `overflow-y=auto; max-height=540px`，内容多时弹窗内滚动（`21`/`22`）。
  4. 王老师详情抽屉点“发消息”跳 `/messages?uid=2&name=王老师&from=tutors`，消息页出现“返回老师列表”，点击可回 `/tutors`。
  5. 投诉页概览 4 张卡数字为 **全部4 / 待处理1 / 已成立2 / 已驳回1**；点“待处理”只剩 1 条测试投诉、点“已成立”为 2 条（`23-complaint-overview-filter.png`）。
  6. 投诉证据“查看”走页内“证据材料预览”弹窗，`<img>=1`，证据接口返回 200/无 401、未新开标签页（`24-complaint-evidence-preview.png`）。
  7. 消息中心公告 Tab：首屏 20 条、按钮“加载更多公告（已显示 20 / 25）”，点击后 25 条且按钮消失（`25-announcement-load-more.png`）。
  8. 老师端订单列表显示“申请时间：2026-12-20 …/处理时间：2026-12-20 …”（订单 1463 调课记录，`26-reschedule-apply-time.png`）。

### 7.3 移动端实机专项（7/7 PASS）

- 微信开发者工具清 compile 缓存后重开，automator ws 9420；脚本 `.tmp_compile\mp\mobile_remaining.cjs`，结果 `mobile\mobile-remaining-result.json`，截图 `11`~`16`，**7/7 PASS**：
  1. 学生账号登录成功进入首页。
  2. 消息公告 Tab：初始 20 条、按钮“加载更多公告（已加载 20 / 25）”，点击后 25 条且无加载更多（`11-mobile-ann-loadmore.png`）。
  3. 投诉页概览数字 **4/1/2/1**、4 条投诉、1 张 PDF 提示卡（“PDF 证据请在电脑端查看/下载”）且不渲染裂图 `<image>`（`12-mobile-complaint-pdf.png`）；点“待处理”筛出 1 条测试投诉（`13-mobile-complaint-filter.png`）。
  4. 学生课程表 `picker` 触发 `change value=2026-10-29`：范围刷新为 **2026-10-26 ~ 2026-11-01**，加载出 10-29 08:00-10:00 王老师·数学等课程（`14-mobile-calendar-picker.png`）。
  5. 王老师详情点“查看可候补时段”出 3 个时段；选第一个后 active=1；去候补列表再返回，详情页重新拉取仍 3 个时段且 active=0（旧选中清空、`已排`文案正常）（`15-mobile-wait-refresh.png`）。
  6. “我的”页地区改为“无锡”保存→切首页，`.city-input` 值为“无锡”（`16-mobile-home-region.png`）。
- 测后数据恢复：临时 22 条公告及关联已读删除、PDF 投诉 id=47 删除、`student01(id=4).region=NULL`；核对 `announcement=3 / announcement_read=4 / complaint=3 / appointment=22 / user=5 / admin_log=60 / slot_waitlist=4`，无残留测试订单/候补。