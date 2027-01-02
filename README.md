# 大学生家教服务预约平台

基于 Spring Boot 3 + Vue 3 + uni-app x（UTS）的全栈项目：学生找家教/预约/评价/候补，老师接单/授课/学习报告/账单，管理员审核/治理/统计；**Web 端（学生/老师/管理员共用）与微信小程序双端**。

## 项目结构

```
project/
├── backend/                 # 后端：Spring Boot 3.2 + MyBatis-Plus + JWT + Redis(可选降级) + Springdoc
│   ├── sql/                 # init.sql（最终全量建表，含 DROP TABLE）+ 增量迁移 + 扩展演示账号种子
│   └── src/main/java/com/tutor/platform/
│       ├── controller/      # 认证/用户/家教/订单/评价/学习报告/消息/收藏/候补/治理/公告/管理端
│       ├── service/         # 业务层（订单状态机、授课超时、候补、处罚、投诉、统计等）
│       ├── entity/ mapper/ dto/ vo/ security/ config/ common/ domain/
├── frontend-common/         # 共享层：TypeScript 模型 + 常量 + API 封装 + 工具（Web 端直接引用）
├── web-app/                 # Web 端：Vue3 + Vite + Pinia + Element Plus + ECharts（学生/老师/管理员共用）
│   └── src/views/           # 登录注册 / 工作台 / 找家教 / 订单 / 消息 / 学生端 / 老师端 / 管理后台
├── mobile-app/              # 移动端：uni-app x（.uvue + UTS），交付/验证平台为微信小程序
│   ├── pages/               # 31 个页面（登录注册 / 首页 / 家教详情 / 订单 / 消息 / 我的 / 学生端 / 老师端）
│   ├── api/                 # uni.request 封装（Token 注入、code 校验）
│   └── utils/               # 请求（BASE_URL 支持环境变量覆盖）、存储、本地偏好、角标等
└── scripts/                 # 工具脚本
    ├── demo_reset.py        # 答辩演示数据安全重置脚本（本地演示库专用）
    └── demo_snapshot/       # 演示基线快照 baseline.sql + manifest.json + 整理说明 CURATION.md
```

## 快速启动

### 1. 后端（JDK 17 / Maven 3.9 / MySQL 8.0 / Redis 可选）

1. 准备 MySQL 8.0（默认 `localhost:3306`，库名 `tutor_platform`）：
   - **全新空库**：执行 `mysql -uroot -p < backend/sql/init.sql`。`init.sql` 已同步当前最终表结构（**18 张业务表**，含生成列、唯一索引、2026-12-26 新增的 `start_time`/`finish_time`/`finish_source`/`finish_remind_count`/`finish_last_remind_time`/`token_version` 等列，以及 2027-01-01 教师可授课时间新增的 `tutor_availability_rule`、`tutor_schedule_exception`），脚本内含 `DROP TABLE`，**严禁对已有业务数据的库执行**。
   - **存量库升级**：按顺序执行 `backend/sql/` 下的增量迁移（均为幂等脚本，末尾带校验 SELECT）：`migrate-2026-10-26.sql` → `migration_20261125_tutor_cert.sql` → `migration_20261201_feature_pack.sql` → `migration_20261125_complaint_unique_fix.sql` → `migration_20261205_order_timeout.sql` → `migration_20261218_waitlist_announcement_city_penalty.sql` → `migration_20261218_penalty_idempotent.sql` → `migration_20261220_acceptance_followup.sql` → `migration_20261220_cleanup_old_slots.sql` → `migration_20261226_register_profile.sql` → `migration_20261226_security_question.sql` → `migration_20261226_token_version.sql` → `migration_20261226_teaching_timeout.sql` → `migration_20270101_tutor_availability.sql`。
2. 连接配置在 `backend/src/main/resources/application-dev.yml`（默认 `root/root`，可用环境变量 `MYSQL_HOST`/`MYSQL_PORT`/`MYSQL_USER`/`MYSQL_PASSWORD` 覆盖）；Redis 配置支持 `REDIS_HOST`/`REDIS_PORT`/`REDIS_PASSWORD`。
3. Redis 启动为可选：用于缓存、登录/接口限流、密保找回失败计数、用户状态缓存等，**Redis 不可用时自动降级**（读缓存降级查库、限流降级为进程内/放行），不影响主流程。
4. 启动方式（任选其一）：
   - IDEA 运行 `TutorPlatformApplication`（默认端口 8080）；
   - 或命令行：
     ```bash
     set JAVA_HOME=D:\JavaWeb\jdk-17.0.18
     .tools\apache-maven-3.9.16\bin\mvn.cmd -o -f backend\pom.xml -DskipTests package
     "D:\JavaWeb\jdk-17.0.18\bin\java.exe" -jar backend\target\tutor-platform-backend-1.0.0.jar --spring.profiles.active=dev
     ```
5. 接口文档（仅 dev 开启）：http://localhost:8080/swagger-ui.html ，OpenAPI JSON：http://localhost:8080/v3/api-docs （当前实测 **119 paths / 134 operations**）。

首次启动时 `DataInitializer` 会自动补齐演示账号（密码均 `123456`）：`student01` / `tutor01` / `tutor02` / `admin` 及示例家教信息；已存在则跳过。

### 2. Web 端（学生 / 老师 / 管理员共用）

```bash
cd web-app
npm install
npm run dev        # http://localhost:5173，/api 与 /ws（ws:true）代理到 http://localhost:8080
npm run build      # vue-tsc --noEmit && vite build
```

> 实时通道 Web 端使用浏览器原生 WebSocket、小程序端使用 `uni.connectSocket`，均不新增前端运行时依赖；开发环境 Vite 已为 `/ws` 开启 `ws: true` 代理，**生产环境若使用反向代理，需支持 WebSocket Upgrade（`/ws/realtime`）**；`app.realtime.enabled=false` 可整体关闭实时通道，此时 Web 与小程序均自动回退原有轮询。

登录后按角色展示不同菜单与页面，路由 `meta.roles` 做角色守卫（未授权重定向 `/home`）。当前共 **3 个公开页（登录/注册/找回密码）+ 31 个业务页面**：工作台、找家教、我的收藏、我的候补、我的课程表、我的评价、学习报告、投诉举报、我的订单、我的消息、系统公告、我的家教信息、授课日历、授课时间、我的学生、学生评价、收入统计、课时账单、候补队列、管理后台（订单管理、数据统计、家教审核、老师排班、科目管理、用户管理、投诉处理、待介入订单、违规记录、公告管理、操作日志）等。

### 3. 移动端（uni-app x）

- **交付/验证路线为微信小程序（mp-weixin）**：用 HBuilderX（实测 5.34）打开 `mobile-app` 目录，菜单「运行 → 运行到小程序模拟器 → 微信开发者工具」；或命令行编译：`HBuilderX\cli.exe launch mp-weixin --project mobile-app --compile true`。当前 **31 个页面**全部编译通过（含老师端「授课时间」）。
- **微信开发者工具真实点击验证（2027-01-02 完成）**：HBuilderX 5.34 编译 mp-weixin（`VITE_API_BASE_URL=http://127.0.0.1:8080/api`，31 页，`urlCheck:false`）+ 微信开发者工具（appid `wx31c2fb6a716e4907`，自动化端口 9420）真实运行与点击：实时消息与通知 9 项（含与无头 Edge 真实 Web 端双端互发/撤回/未读/通知/公告/退出重登/切页不重复建连）、轮询回退与重连、教师可授课（28 格模板/单条例外/批量节假日/清理过期例外）、学生预约页不可授课置灰与切换日期清空无效已选/加载失败重试/正常下单、通知直达关联订单、搜索历史/最近浏览、快捷回复、课程表 ICS 导出与复制、学习报告展开收起、订单筛选/候补/评价/课时账单 CSV 导出均通过（明细与证据见 `docs/测试证据-2027-01-02-小程序真实点击验收/`）。说明：原生 `picker` 按项目既有方式由页面方法驱动，原生 `showModal` 由自动化在 app service 层拦截并自动确认（记录弹窗标题/正文断言），预约页加载中/失败由仅拦截 `/available-slots` 请求模拟；其余均为真实页面点击。**真机（非开发者工具）与生产 `wss://` 域名白名单未验证**。
- H5 / 手机 App 模拟器不是本项目已验证路线，不保证运行效果。
- 请求地址：`mobile-app/utils/request.uts` 中 `DEFAULT_BASE_URL` 默认是局域网地址（会随 DHCP 变化，仅微信开发者工具本机调试通常走 `127.0.0.1`）。**推荐编译时通过环境变量 `VITE_API_BASE_URL` 覆盖**（如 `VITE_API_BASE_URL=http://127.0.0.1:8080/api` 或电脑局域网 IP），无需改源码；真机预览需填电脑局域网 IP。
- 注册与找回密码**均不需要短信验证码**；`/api/auth/code` 只是历史兼容保留接口、前端不调用；`app.sms-mock` 仅与遗留短信接口兼容有关。

## 演示账号与注册/找回密码

| 账号 | 密码 | 角色 | 说明 |
|------|------|------|------|
| student01 | 123456 | 学生 | 核心演示账号（订单/报告/消息/候补数据齐全） |
| tutor01 | 123456 | 老师 | 王老师，已认证/已上架，含待确认/已预约/授课中/已完成订单 |
| tutor02 | 123456 | 老师 | 李老师，家教信息待审核（管理端「家教审核」演示） |
| admin | 123456 | 管理员 | 管理后台全部功能 |

扩展演示账号（当前演示库/演示基线中）：`student02`、`tutor_t01`~`tutor_t10`、`student_t01`~`student_t05`、`admin_t01`，密码同为 `123456`（用于老师列表分页/排行榜/用户管理/权限扫描等演示）。

- **注册**：账号密码 + 密保问题/答案 + 学生/老师资料两步向导，无手机号/验证码；学生年级与辅导科目有白名单校验；老师注册会生成待审核的家教信息；禁止注册管理员。
- **找回密码**：支持密保问题两步自助重置（先查问题再校验答案，答案不区分英文大小写；连续答错 5 次锁定 15 分钟）；管理员重置密码为兜底手段。
- 演示基线核心账号（`admin`/`tutor01`/`student01`）额外配置了统一虚构密保：问题「你就读的小学名称」、答案「实验小学」（仅演示数据，详见 `scripts/demo_snapshot/CURATION.md`）。

## 核心业务与安全规则

- **订单状态机**：`0待确认 →(老师接单) 1已预约 →(老师开始授课) 2授课中 →(学生确认完成) 3已完成`；`4已取消`（学生/系统超时/管理员代取消）、`5已拒绝`（老师）。完成来源 `finish_source` 区分 `student`（学生确认）/`timeout`（系统超时自动确认）/`admin`（管理员代确认），前端展示对应标签。
- **超时兜底**：待确认订单按 T1/T2/T3/T4（默认 30m/2h/6h/24h）分级提醒老师/学生、进入管理员待介入列表、超时自动关闭释放时段；授课中订单按 3/7/14 天三阶段提醒学生 → 转管理员「授课超时待确认」→ 超时自动确认完成；管理端可代取消/再催/记违规/代确认完成（写管理员日志并通知双方）。
- **并发与冲突**：同一老师同一日期同一时段仅允许一个有效订单（状态 0/1/2），由条件更新 + 生成列唯一索引 `uk_slot_active` 兜底；同一学生同一时段也不可重复预约（学生行锁 + 业务校验）；订单号时间戳+6 位随机，唯一键冲突自动换号重试。
- **评价/信用/处罚**：仅已完成订单可评价（1-5 分），提交后重算老师评分；投诉成立扣信用分并记录违规，按自然月累计违规次数执行限制接单/冻结/封禁（可配置），老师信用分低于阈值不可接新单。
- **学习报告**：老师为已完成订单填写/更新报告（≤2000 字），学生可按订单查看并在「学习报告」汇总页分页浏览（含展开全文）；课程表支持按月导出标准 iCalendar（`.ics`）：学生导出本人课程表（`GET /api/appointments/calendar/export`，文件名 `courses-{uid}-{month}.ics`），老师导出本人授课日历（`GET /api/appointments/teaching-calendar/export`，文件名 `teaching-courses-{uid}-{month}.ics`，事件标题「家教授课：{科目} · 学生{姓名}」、描述含订单号/状态/时间/金额/学生姓名、UID `tutor-teaching-{id}@tutor-platform`）；两者均仅本人、仅 `appoint_date` 在指定自然月、状态 1/2/3，空月份返回合法空日历，月份非法 400。
- **学生学习档案 / 成长汇总（老师端，2027-01-02）**：在「我的学生 / 学生详情」（Web 抽屉 + 小程序学生详情页）聚合展示单个学生的学习档案：基础概览（与 `myStudents` 同口径：有效订单数、已完成、待上、最近完成日期）、完成课时（已完成订单数 × 2 小时）与累计完成金额（已完成订单 `total_price` 快照求和，仅展示不涉及支付/结算）、学科学时（按科目聚合完成次数/课时/金额，按次数降序）、近 6 个月学习趋势（含当月往前连续 6 个自然月，无课补 0，按 `appoint_date` 月份归属）、学习报告（本老师为该学生已完成订单填写的报告，原样返回，按上课日期倒序）、评价记录（该学生给本老师已完成订单的评价，含评分/内容/回复与均分，不混用老师全站评价）；仅统计 `tutor_id=当前老师 user.id` 且 `student_id=该学生`、完成类仅 `status=3`；非本人学生/不存在学生返回 404「学生不存在或不是您的学生」且不查询任何明细；只用现有表聚合，不加新表/字段/状态、不新建页面（Web 34 页、小程序 31 页）。
- **消息**：通知（预约/订单/系统）与私信（type=4）分离；支持未读数、会话列表、撤回、删除已读通知、通知详情关联订单直达订单列表；小程序私信页提供按角色区分的快捷回复。
- **实时消息与通知（WebSocket，Web 端 + 小程序端均已接入）**：Web 与小程序登录后均通过 `POST /api/realtime/ticket` 取一次性随机票据（SecureRandom 256 bit、Redis TTL 60 秒、绑定 uid 与签发时 tokenVersion，需 JWT，不在公开白名单），再连接同源 `ws(s)://<host>/ws/realtime?ticket=...`；握手由 `RealtimeHandshakeInterceptor` 校验票据一次性消费（Lua GET+DEL 原子，兼容本机 Redis 3.0）、Origin 白名单、账号状态与 tokenVersion，失败拒绝升级（401/403/503），**禁止把 JWT 放进 URL**。握手成功下发 `{"type":"ready"}`；服务端只推轻量事件（不含消息正文）：`message`（`category=private/notice`，只推接收人 `toId`）、`announcement`（公告发布/更新为已发布/状态改为已发布时广播全部在线用户）、`conversation`/`action=recall`（撤回时推对端）；客户端每 25 秒 `{"type":"ping"}`，服务端复核 `UserStatusCache` 与 tokenVersion 后回 `pong`，失效以 close code 4001 主动关闭。事务内业务（如订单通知、评价通知）通过 `publishAfterCommit` 在提交成功后推送、回滚不推，推送失败吞掉记日志不影响原业务。Web 端 `MainLayout` 收到事件合并刷新未读（连接时 90 秒安全补偿、断线恢复原 30 秒轮询）；`MessageCenter` 当前会话 2 秒内刷新并已读、非当前会话只刷新列表/未读不调用会自动已读的 conversation 接口、连接时降为 60 秒补偿轮询、断线恢复原 5 秒轮询，重连退避 1s→2s→…最大 30s 并每次重新取票，头部显示克制的连接状态；公告页也监听公告事件刷新。配置项 `app.realtime.enabled` / `ticket-ttl-seconds` / `allowed-origins` / `cluster-channel`（环境变量 `REALTIME_ENABLED` / `REALTIME_ALLOWED_ORIGINS` / `REALTIME_CLUSTER_CHANNEL`）。**多实例部署**：各实例会话表仍在本地内存，事件通过 Redis Pub/Sub 跨实例广播——发布时先投递本实例在线会话，再向 `app.realtime.cluster-channel`（默认 `realtime:events`）发布轻量信封（origin 实例标识 + target=user/broadcast + uid + 事件），各实例订阅后投递本地会话并按 origin 跳过自身消息避免重复；Redis Pub/Sub 为全局通道、不按 db 隔离，隔离测试需显式指定独立通道；Redis 发布失败只记日志吞掉（本地投递与业务不受影响）；`app.realtime.enabled=false` 时不启动订阅容器。**小程序真机与生产 `wss://` 域名白名单未验证。**
  - **小程序端（`mobile-app`，2027-01-02 二期接入）**：`api/realtime.ts` 复用既有 `POST /api/realtime/ticket`；`utils/realtime.uts` 模块级单例用 `uni.connectSocket`（带 `complete` 回调取得原生 `SocketTask`）连接由 `getBaseUrl()` 派生的 `/ws/realtime?ticket=...`，以 `ready` 为连接成功、25 秒 ping/75 秒无 pong 视为半开断开、退避重连 1s→2s→…最大 30s 且每次重新取票，票据 401/403 或 close code 4001 停止重试回退轮询；`App.onLaunch`/登录页 `startRealtime()`（幂等，切页不重复建连）、退出登录 `stopRealtime()` 关闭连接并清理重连/心跳/徽标定时器；收到事件后 300ms 去抖刷新 TabBar 消息角标。`pages/message/list`、`pages/message/chat`、`pages/announcement/list` 订阅事件与状态：已连接时降为 60 秒安全补偿轮询、断线/重连恢复 5 秒轮询；聊天页当前会话 2 秒内刷新、非当前会话只刷新列表/未读不调用会自动已读的 conversation 接口、撤回显示“消息已撤回”；连接状态显示“实时通知已连接 / 实时连接已断开，自动重试中（当前使用轮询）”。**Origin 兼容**：微信开发者工具 `wx.connectSocket` 实测可能携带 `Origin: http://127.0.0.1:8080` 或无 Origin；`RealtimeHandshakeInterceptor` 支持逗号拼接 Origin（忽略空段/`undefined`/`null`）并按白名单匹配，开发默认白名单追加 `http://127.0.0.1:8080`（不使用 `*`），`RealtimeWebSocketConfig` 仅挂载自定义握手拦截器避免 Spring 内置 Origin 校验二次 403。配置项 `app.realtime.enabled` / `ticket-ttl-seconds` / `allowed-origins`（环境变量 `REALTIME_ENABLED` / `REALTIME_ALLOWED_ORIGINS`）。
- **候补队列**：时段被占用且老师可授课时可加入候补；可候补时段列表按老师排班过滤；有位置释放时按队列通知并限时确认，过期顺延下一位；老师调整排班关闭该时段时，等待中/已通知的候补自动取消（状态 3）并通知学生，释放通知前也会再次校验可授课时间。
- **教师可授课时间（二期已真正生效 + 可选扩展）**：老师可配置 7 天×4 档周模板与未来 30 天日期例外（例外优先于模板，未配置默认全部可授课）；学生下单、调课申请、老师同意调课（同意前重新校验，不可授课返回 409）、候补加入与候补可选时段均按 `isAvailable` 校验。老师保存模板/停课使某时段从可授课变为不可授课时：**不会自动取消已有订单**，对每笔未完成订单（状态 0/1/2）学生发送含 `订单号：{orderNo}` 的站内通知（通知详情可关联订单），并取消该时段活动候补（0/1→3）且通知学生；通知在事务提交后逐条 best-effort 发送，失败不影响排班保存，重复保存相同排班不重复通知，重新开放不通知。Web/小程序预约弹窗按老师用户 ID 拉取可约时段并置灰「老师不可授课」时段，已选失效时段会清空并提示。扩展能力：老师端/管理端均支持**批量节假日/连续停课**（区间 × 指定时段或四档全部，一次事务写入并只对本次新变为不可授课的时段通知/清理候补）；支持**清理过期日期例外**（仅删除今天之前的历史例外，老师清自己、管理员清全部，另有每日 03:30 定时清理）；管理员 Web 端「老师排班」页可查看任意老师的模板/例外/未来 30 天未完成订单计数，并可干预保存模板、单条/批量例外、删除例外（同样触发通知与候补清理并写入 `admin_log`）。
- **认证与安全**：
  - JWT 拦截器统一鉴权 + `@RequireRole` 方法级角色控制；`token_version` 机制保证改密/找回/管理员重置后旧 JWT 立即失效；
  - 登录失败连续 5 次锁定 15 分钟（Redis + 进程内降级）；下单/发消息接口限流；管理端敏感操作写 `admin_log` 审计日志；
  - 头像（≤5MB）与认证材料/投诉证据（jpg/png/pdf，≤5MB）上传校验，文件存放在 `app.upload.dir`（默认 `E:/毕业设计/project/uploads`，可用 `UPLOAD_DIR` 覆盖），读取需登录/token；
  - 生产自检：`prod` 环境禁止 `app.sms-mock=true`、要求 `JWT_SECRET` 至少 32 位且非默认值，否则拒绝启动；
  - 所有用户可控文本在 ICS 导出中按 RFC 5545 转义；列表/看板缓存与批量回填避免 N+1。

## 主要接口一览（代表）

统一返回 `{code, message, data}`；参数错误 400、未登录/登录过期 401、无权限 403、不存在 404、系统异常 500。完整清单以 `/v3/api-docs` 与 Swagger 页面为准（**119 paths / 134 operations**）。

| 模块 | 代表接口 | 说明 |
|------|----------|------|
| 认证 | `POST /api/auth/register`、`POST /api/auth/login`、`POST /api/auth/forgot/question`、`POST /api/auth/forgot/reset` | 注册（账号密码+密保+角色资料）、登录（JWT）、密保找回两步 |
| 用户 | `GET/PUT /api/users/profile`、`PUT /api/users/password`、`PUT /api/users/security-question`、`POST /api/users/avatar` | 个人资料、改密（旧 token 失效）、设置密保、上传头像 |
| 家教 | `GET /api/tutors`、`GET /api/tutors/{id}`、`POST/PUT /api/tutors`、`GET /api/tutors/ranking`、`GET /api/tutors/recommend-ranked`、`GET /api/tutors/income`、`GET /api/tutors/dashboard`、`GET /api/tutors/my-students`、`GET /api/tutors/my-students/{studentId}`、`GET /api/tutors/my-students/{studentId}/archive` | 检索/详情/发布编辑、热门榜、智能推荐、老师收入与看板、我的学生列表与单人汇总、学生学习档案/成长汇总（概览、课时金额、学科学时、近6个月趋势、报告、评价；仅老师本人学生，非本人学生 404） |
| 授课时间 | `GET/PUT /api/tutors/availability`、`PUT/DELETE /api/tutors/availability/exceptions`、`PUT /api/tutors/availability/exceptions/batch`、`DELETE /api/tutors/availability/exceptions/expired`、`GET /api/tutors/{tutorUserId}/available-slots` | 老师排班模板与日期例外读写、批量节假日/连续停课、清理自己的过期例外、公开可约时段查询（`tutorUserId` 为老师用户 ID） |
| 订单 | `GET/POST /api/appointments`、`PUT /api/appointments/{id}/confirm\|reject\|start\|cancel\|finish`、`POST /api/appointments/{id}/reschedule`、`GET /api/appointments/calendar/export?month=YYYY-MM`、`GET /api/appointments/teaching-calendar/export?month=YYYY-MM` | 下单与状态流转、调课、学生课程表导出 .ics（学生专用）、老师授课日历导出 .ics（老师专用，`teaching-courses-{uid}-{month}.ics`） |
| 评价 | `POST /api/evaluations`、`GET /api/evaluations/mine`、`GET /api/evaluations/tutor/{userId}` | 学生评价、我的评价（含老师回复）、老师评价列表（公开） |
| 学习报告 | `POST /api/reports`、`GET /api/reports/{orderId}`、`GET /api/reports/mine` | 老师提交/更新报告、订单报告查看、学生学习报告汇总 |
| 消息 | `GET/POST /api/messages`、`GET /api/messages/conversations`、`PUT /api/messages/read`、`POST /api/messages/{id}/recall` | 通知与私信、会话、已读、撤回 |
| 实时消息 | `POST /api/realtime/ticket`、`WS /ws/realtime?ticket=...` | 取一次性连接票据（需登录）、WebSocket 实时通道（ready/message/announcement/conversation/pong） |
| 候补 | `POST /api/waitlist`、`GET /api/waitlist/my`、`GET /api/waitlist/available-slots`、`GET /api/waitlist/tutor-list` | 加入候补、我的候补、可候补时段、老师候补队列 |
| 收藏/治理 | `POST/DELETE /api/favorites/{tutorId}`、`GET /api/favorites`、`POST /api/complaints`、`GET /api/complaints/my`、`GET /api/tutor/bill`、`GET /api/tutor/bill/export` | 收藏、投诉举报、老师课时账单与 CSV 导出 |
| 管理端 | `GET /api/admin/stats`、`GET /api/admin/orders`、`GET /api/admin/orders/pending-intervention`、`GET /api/admin/orders/teaching-pending`、`PUT /api/admin/orders/{id}/teaching-finish`、`GET /api/admin/users`、`GET /api/admin/tutors/pending`、`GET/PUT /api/admin/tutors/{tutorUserId}/availability`、`PUT/DELETE /api/admin/tutors/{tutorUserId}/availability/exceptions`、`PUT /api/admin/tutors/{tutorUserId}/availability/exceptions/batch`、`DELETE /api/admin/availability/exceptions/expired`、`GET/POST/PUT/DELETE /api/admin/subjects`、`GET /api/admin/complaints`、`GET /api/admin/violations`、`GET /api/admin/logs` | 数据统计（含学科分布、老师完课排行 Top5、30 天趋势）、订单监管、待介入两类页签（待确认/授课超时）、管理员老师排班查看/干预/批量节假日/清理过期例外（写操作记 `admin_log`）、用户/审核/科目/投诉/违规/公告/日志 |

## 测试与验证

- **后端单测（当前最终口径）**：`846 用例 / 102 测试类，0 失败 0 错误 0 跳过`；JaCoCo 全口径 **行 5349/5356 = 99.87%、分支 3288/3374 = 97.45%、指令 27118/27477 = 98.69%、方法 717/729 = 98.35%**（2027-01-02 学生学习档案/成长汇总新增 10 用例/2 测试类：`StudentArchiveServiceTest` 5、`TutorStudentArchiveControllerTest` 5；`OrderServiceImpl` 行 765/765=100%、分支 488/496，`TutorController` 行 24/24=100%；同日教师授课日历导出 10 用例/2 测试类：`OrderTeachingCalendarExportTest` 5、`OrderTeachingCalendarExportControllerTest` 5，`OrderController` 行 35/35=100%；此前实时一期 7 个测试类 74 用例 + 小程序 Origin 兼容 4 个单测 + 多实例 Redis Pub/Sub 新增 16 个用例/3 个测试类：`RedisRealtimeClusterPublisherTest` 7、`RealtimeRedisSubscriberTest` 6、`RealtimeClusterConfigTest` 2，`RealtimeEventPublisherTest` 扩为 11；`RealtimeEventPublisher` 行/分支 100%、`RedisRealtimeClusterPublisher` 行/分支 100%、`RealtimeRedisSubscriber` 行 33/33 分支 27/28；其中 `TutorAvailabilityServiceImpl` 行/分支 100%，`AdminController` 行/分支 100%，`WaitlistServiceImpl` 行/分支 100%）。以 Mockito 纯单元测试为主（Service/Controller/工具类），另有少量 `@SpringBootTest` 并发/约束/超时/消息集成测试：默认连接本机开发库 `tutor_platform`，依靠 `@Transactional` 回滚，测后无残留（建议使用独立测试库运行；测试不会修改演示账号或保留业务数据）。
  ```bash
  set JAVA_HOME=D:\JavaWeb\jdk-17.0.18
  .tools\apache-maven-3.9.16\bin\mvn.cmd -o -f backend\pom.xml verify
  ```
  报告：`backend/target/site/jacoco/index.html`（`verify` 阶段自动执行 JaCoCo）。
- **Web**：`npm run build`（`vue-tsc --noEmit` + `vite build`）通过；教师可授课二期无头 Edge 真实浏览器 E2E 全部通过（预约弹窗按老师用户 ID 拉取可约时段、不可授课置灰标注、日期切换清空无效已选并提示、接口失败禁用提交并可重试、未配置老师四档全可选、路由自动打开下单弹窗、老师端文案更新）；可选扩展功能 Web 真实浏览器 E2E **25/25** 通过（老师端批量节假日/清理过期例外 + 管理员「老师排班」查看王老师排班/模板干预/批量干预/清理全部过期例外）；实时消息与通知一期真实浏览器双用户 E2E **42/42** 通过（当前会话私信 2 秒内到达实测 221ms、非当前会话未读 280ms 且不误标已读、真实站内通知 155ms、公告广播 171ms、撤回 119ms、强制断开自动重连 1083ms、阻断 `/ws` 回退 5 秒轮询 3544ms 与 30 秒未读轮询 28.3s、恢复补拉不丢不重、同用户双标签页与刷新/退出/重登全部通过），协议级验收 **27/27** 通过（票据一次性/重放/伪造/JWT 直连/Origin/心跳/真实事件）；2027-01-02 小程序验收阶段在 Origin/握手兼容修复后重跑同一 42/42 真实浏览器 E2E 全绿（当前会话私信 273ms、非当前会话未读 278ms、通知 186ms、公告 160ms、撤回 130ms、强制断开自动重连 1197ms、阻断回退 5 秒轮询 3554ms、30 秒未读轮询 28.3s、恢复实时 236ms、双标签/刷新/退出重登全部通过），Origin 兼容修复后协议复验 **21/21** 通过（`Origin: http://127.0.0.1:8080`、逗号拼接含 `undefined`/`null`/空段、非白名单 403 且不消费票据、Web 来源不回归）；多实例 Redis Pub/Sub 改造后在隔离双实例（8080/8081 共享 Redis db15 + 独立通道）上重跑同一 42/42 真实浏览器 E2E 全绿（当前会话私信 274ms、非当前会话未读 275ms、通知 171ms、公告 137ms、撤回 145ms、强制断开自动重连 1055ms、阻断回退 5 秒轮询 3528ms、30 秒未读轮询 28.3s、恢复 241ms、双标签/刷新/退出重登全部通过）；2027-01-02 教师端授课日历导出真实浏览器 E2E **14/14** 通过（tutor01 登录 → 菜单进入「授课日历」→ 月份选择器切 2026-12/2027-01 → 导出下载 `teaching-courses-2-2026-12.ics`（1 事件）与 `teaching-courses-2-2027-01.ics`（7 事件，含边界订单、不含 0/4/5 状态与其他老师/跨月订单）→ `ElMessage.success` 显示文件名 → 阻断请求时 `ElMessage.error` 提示不吞错，页面异常 0）；2027-01-02 老师端学生学习档案真实浏览器 E2E **15/15** 通过（tutor01 登录 → 我的学生 → 张同学抽屉：完成课时 18 / ¥1250.00 / 评价均分 3.83 分（6 条）、学科学时 数学7次14课时¥920.00→英语1次2课时¥150.00→物理1次2课时¥180.00、近 6 个月趋势 6 列（11月6次12课时）、学习报告 6 份（首条物理 2026-12-10，点「查看」弹窗显示原样正文）、评价记录 6 条（新增 3 分 el-rate 3 星 + 回复，不含 1464 评价）；空档案学生显示 0 课时/¥0.00/暂无评价/暂无已完成课程/暂无学习报告；阻断请求时抽屉内错误 +「重新加载」+ `ElMessage.error` 不吞错，解除后重试恢复；页面异常 0）。
- **小程序**：HBuilderX CLI 编译 mp-weixin **31 个页面全部成功**；微信开发者工具真实点击验收（2027-01-02，隔离库 `tutor_platform_click_test` + Redis db15 + 隔离 8080 + Vite 5173）通过：A 实时消息与通知（真实点击登录/私信/角标/通知/公告/撤回/切页/退出重登 + 与无头 Edge 真实 Web 端互发）**59/59**，A7 轮询回退与重连 **7/7 + 5/5**；B 教师可授课与预约（28 格默认/关闭有订单时段确认/保存持久化/重新进入一致/不可授课下单 400 拦截/单条例外停课与加开/例外优先于模板/删除恢复/批量节假日停课与加开/受影响订单确认/清理过期例外 1 条与幂等 0 条）**50/50**，学生预约页（置灰「老师不可授课」/切换日期清空无效已选/点击置灰提示/加载失败重试/加载中提示/正常下单）**22/22**；C 通知直达关联订单、搜索历史与最近浏览、快捷回复填入与发送、课程表 ICS 导出复制、学习报告展开收起、订单状态/关键词筛选、候补/评价/课时账单 CSV 导出 **39/39**。所有原生弹窗由自动化拦截确认并记录文案，picker 由页面方法驱动，加载中/失败仅拦截 `/available-slots` 模拟；**未做真机与 WSS 域名白名单验证**。2027-01-02 另完成小程序老师端授课日历导出真实点击（隔离库 + 微信开发者工具）：登录 tutor01 → 工作台点「授课日历」→ 导出 2026-12（弹窗提示 `teaching-courses-2-2026-12.ics`、复制内容 1 个事件）→ 点「下一周」切 2027-01 导出（7 个事件、含边界订单、不含 0/4/5 状态/跨月/其他老师）**12/12**；隔离后端停止时点击导出提示「导出失败，请检查网络后重试」且不崩 **3/3**，后端恢复后再次导出成功（状态复位）**2/2**。同日完成小程序老师端学生学习档案真实点击（隔离库 + 微信开发者工具）：登录 tutor01 → 工作台点「我的学生」→ 张同学学生详情：概览 18 / ¥1250.00 / 3.83 分（6条）、学科学时 3 行、趋势 6 列（0/0/1/6/1/1 次）、报告 6 份（查看展开原样正文、收起恢复）、评价 6 条（★★★☆☆ 3 分 + 回复，不含 156 评价）、既有订单列表（20）保留 **14/14**；空档案学生 0 课时/¥0.00/暂无评价/三处空态/趋势全 0；隔离后端停止时档案区显示错误 +「重试」不崩 **2/2**，恢复后点「重试」加载成功 **2/2**。
- **验收补强（2027-01-02）**：全量接口 × 角色权限矩阵复测（脚本 `.tools/permission_scan_v3.py`，隔离库 `tutor_platform_perm_test` 只读克隆 + 隔离 18083 + Redis db15 + 独立实时通道）覆盖当前全部 **119 paths / 134 operations**（GET 63 / POST 21 / PUT 40 / DELETE 10，与 `/v3/api-docs` 逐条一致）× 4 身份（student01 / tutor01 / admin / 未登录）= **536 组合全部 PASS（失败 0）**：HTTP 200=153、400=43、401=115、403=182、404=43、500=0，未登录 401=115（恰为 134−19 个公开接口），角色不符 403=177/177，应拦未拦 0，公开只读 GET 56/56=200，敏感字段泄露 0；定向横向越权探针 7/7、匿名公开接口泄露核查 15/15 通过；测后隔离库 DROP、Redis db15 清空、隔离后端停止，真实库只读未变。依赖安全扫描：`mvn -o dependency:tree` 清点 124 个后端制品；`web-app` `npm audit` 7 项（critical 1：vite 5.4.21；high 2：brace-expansion 2.1.4、source-map-js 1.2.1；moderate 4，均为 dev/构建期，仅生产依赖 1 high），`frontend-common` `npm audit` 2 项 high（axios 1.20.0、follow-redirects 1.16.0），`mobile-app` 无 npm 清单不适用；后端 CVE 比对未完成（OWASP Dependency-Check 9.2.0 更新 NVD 返回 403/404、OSS Index 3.2.0 返回 401），未升级任何依赖；手工核查 prod 配置无硬编码密钥、Web 生产构建无 source map；详细证据见 `docs\测试证据-2027-01-02-验收补强-权限矩阵依赖扫描\`。
- **前端性能与用户手册（2027-01-02 验收补强）**：生产构建（`web-app/dist`，本机静态服务器 4173 代理隔离后端 18083）用无头 Edge 159（1440×900、loopback 无节流）原生 CDP 实测 5 个代表页面 × 3 次冷启动中位数：登录页 FCP/LCP 1168 ms（受 0.8 s 入场动画影响）、找家教冷启动 FCP 404 / LCP 516 ms（缓存命中传输由 1.53 MB 降至 13 KB）、授课日历 408/408 ms、我的学生→打开学习档案抽屉 137 ms（`/archive` 16.8 ms）、管理数据统计 448/448 ms（含 ECharts，传输 2.57 MB）；控制台错误 0；Lighthouse 13.9.1 desktop 预设登录页 Performance **88/100**（FCP/LCP 1.6 s、TBT 0 ms、CLS 0、unused JS 预估 849 KiB）；**仅本机开发/演示环境参考值，不代表生产性能**；证据见 `docs\测试证据-2027-01-02-验收补强-前端性能与用户手册\perf\`。用户手册见 `docs\用户手册.md` / `docs\用户手册.docx`（8 章、24 张真实截图，图片在 `docs\用户手册图片\`）。
- **真机与生产 `wss://` 验收补强（2027-01-02）**：小程序**真机**（非微信开发者工具/模拟器）与**生产 `wss://`**（备案域名 + 有效非自签证书 + 生产服务器反代 + 微信公众平台 `socket` 合法域名配置）本轮**均未验证（上述「未验证」结论保持不变）**——阻塞原因：未获得用户手机真机扫码配合与设备接入（本机 ADB `devices` 为空、微信开发者工具未运行），且 WLAN（SSID `ddg_5G`）为 Public 公用网络配置文件、Windows 防火墙对 `java.exe` 存在已启用的 Public TCP/UDP 入站 Block 规则（外部手机直连局域网端口会被拦截，未擅自修改防火墙）；同时无已备案生产域名、正式 CA 证书、生产服务器反代权限及微信公众平台管理员配置权限。本轮在严格隔离环境额外完成两项**仅证明局域网与自签反代链路能力、不替代真机与生产验收**的补充验证：①局域网隔离后端实时协议预检 **28/28** 通过（打 `http://192.168.30.49:18083` 与 `ws://192.168.30.49:18083`，隔离库 `tutor_iso_wss_0102` 只读克隆 + Redis db15 + 独立通道 `realtime:events:iso-wss-0102`：票据一次性/重放/JWT 直连 401、非白名单 Origin 403 且不消耗票据、未配置的 `https://servicewechat.com` 亦 403、私信 53ms/撤回 22ms/通知 36ms/公告 23ms，真实库零测试污染）；②**本机自签证书 `wss://` 实验（自签/非生产）** **26/26** 通过（Nginx 1.15.11 监听 `127.0.0.1:18443` 做 TLS 卸载反代隔离后端 18083，自签 `CN=localhost` 证书仅在测试 CDP session 忽略证书错误、未装入系统信任库，无头 Edge 独立双 BrowserContext UI 实测：`https:` 页面自动派生 `wss://localhost:18443/ws/realtime`、握手 101 与 `ready` 帧、全程 0 `http://`/`ws://` 请求且 0 混合内容报错、实时私信/通知/撤回 3 秒内到达、真实杀进程重启隔离后端后前端自动 `reconnecting`→重新 HTTPS 取票 200→新 `wss` 101→收到新 `ready`→私信恢复，Redis 业务推送 9 帧全进隔离通道而真实 `realtime:events` **0** 帧串扰，Nginx 自定义 `$uri` 日志 446 行 0 次记录 `ticket`）。上线提示：微信真机/客户端 `Origin`（如 `https://servicewechat.com`）若不在 `REALTIME_ALLOWED_ORIGINS` 白名单中会被 403，真机复验须先按实测 Origin 显式配置白名单（严禁 `*`），并在 Nginx 使用不记录 query string 的访问日志格式防止票据落盘。详见本地（不进 git）任务报告 `docs/任务报告-2027-01-02-验收补强-真机与生产wss验证.md`（含同名 `.docx`）与证据目录 `docs/测试证据-2027-01-02-验收补强-真机与生产wss/`。所有隔离资源（后端 18083、Nginx 18443、无头 Edge、隔离库 `tutor_iso_wss_0102`、Redis db15、自签证书与私钥及临时目录）均已清理，真实 8080（PID 2492）与真实库未受测试写入影响。
- **真实闭环/隔离链路**：演示重置脚本、订单状态机、授课超时、候补、消息、课程表导出、学习报告、教师可授课二期、可选扩展功能、18 表基线 reset、实时消息与通知 WebSocket 双端（隔离库真实 WS 协议 27/27 + Origin 协议复验 21/21 + 无头 Edge 双用户 42/42 + 微信开发者工具真实点击 59/59 + 回退重连 12/12 + 可授课/预约 72/72 + 其他交互 39/39 + 多实例 Redis Pub/Sub 双实例 27/27 与 Web 42/42 回归）、教师端授课日历导出（隔离库 HTTP 33/33 + Web 真实浏览器 14/14 + 微信开发者工具真实点击 12/12 + 失败 3/3 + 恢复 2/2）、老师端学生学习档案/成长汇总（隔离库 HTTP 19/19 + Web 真实浏览器 15/15 + 微信开发者工具真实点击 14/14 + 失败 2/2 + 重试 2/2）等均有隔离库/隔离端口/无头浏览器端到端验证记录（二期隔离 HTTP 端到端 107/107、可选功能隔离 HTTP 80/80、隔离库 reset 与真实库 reset 均校验通过；测后隔离库已 DROP、Redis db15 已清、隔离服务已停）；证据与逐轮记录见 `docs/测试证据-*/`、`docs/交接单-2026-12-06-收尾版.md`、`新对话速览/01-交接单-当前状态.md` 及 `docs/任务报告-*.md`（`docs/` 按项目惯例不提交 git）。
- **依赖安全修复与仓库清理（2027-01-02 收尾，当前最新 npm 口径，取代上方验收补强条中的 npm audit 数字）**：在**不跨主版本、不加 `--force`、不改 `package.json` 声明与业务源码**的前提下完成前端低风险升级与 lock 同步：`frontend-common` 的 `axios` 1.20.0 → **1.23.0**、`follow-redirects` 1.16.0 → **1.16.3**；`web-app` lockfile 的 `brace-expansion` 2.1.4 → **2.1.8**、`source-map-js` 1.2.1 → **1.3.0**（与 node_modules 实装版本对齐）。升级与 `npm install` 后，两处 `package-lock.json` 与 `node_modules` 的**版本不一致数均为 0、非 optional 包缺失均为 0**（Windows 下未安装的跨平台 optional 原生包除外，不参与安装属正常）。使用 npm 官方源（`--registry=https://registry.npmjs.org`，因默认 npmmirror 不实现 audit 端点返回 404）实测升级后 `npm audit`：`frontend-common` **0 漏洞**；`web-app` 仅生产依赖（`--omit=dev`）**0 漏洞**（source-map-js 生产 high 清零）；`web-app` 全量从 7 项（1 critical / 2 high / 4 moderate）降为 **5 项（1 critical / 0 high / 4 moderate）**，剩余 5 项全部需要跨主版本或 `--force` 修复，按约束保留为**已知遗留**：`vite` 5.4.21（critical，仅 dev 构建工具，官方修复指向 `vite@8.4.6`，跨主版本 5→8）、`esbuild` 0.21.5（moderate，dev 传递依赖，`fixAvailable` 同样绑定 `vite@8.4.6`，vite 5 依赖区间锁在 `^0.21.3`）、`@vue/language-core` / `minimatch` / `vue-tsc` 2.2.12（moderate，dev 类型检查链，修复指向 `vue-tsc@3.4.5`，跨主版本 2→3）。非 force `npm audit fix` 实测不产生自动修复（成功连接官方源的一次返回 0 个包改动）。安全验证：`frontend-common` `npm run type-check`（tsc）通过；`web-app` `npm run build`（`vue-tsc --noEmit` + `vite build`）通过，产物 `dist` 无 source map 且已打入 `axios 1.23.0`；在严格隔离环境（隔离库只读克隆 + 隔离后端 18084 + 独立静态代理 4181 直接服务新 `dist` + 独立无头 Edge，不碰真实 8080 与真实库）完成 Web 真实浏览器冒烟 **8/8 PASS**（student01 与 tutor01 真实 UI 表单登录、找家教列表 9 卡渲染、授课日历、我的学生→点击学生卡片打开学习档案抽屉全部正常，全程 41 个 `/api/` 请求全部 200，0 未捕获 JS 异常、0 业务控制台错误）。后端 Maven CVE 扫描因无 NVD API Key/离线库（NVD 403/404）与 OSS Index 权限（401）仍**未完成**（未伪造结论）。仓库卫生：`.tmp_compile/` 下 9 个已跟踪解包文件与 `web-app/vite.log` 共 10 个文件仅执行 `git rm --cached` 移出版本跟踪（`uploads/` 实测 0 个被跟踪），并在 `.gitignore` 追加 `.tmp_compile/`、`web-app/vite.log`、`uploads/` 三条忽略规则（保留 `docs/**` 与 `!docs/...` 等原有规则），**本地文件全部保留未删除**；真机与生产 `wss://` 仍未验证。本地（不进 git）报告 `docs/任务报告-2027-01-02-收尾-依赖修复与仓库清理.md`（含同名 `.docx`）与证据 `docs/测试证据-2027-01-02-收尾-依赖修复与仓库清理/`。
- **收尾四项处理之（一）用户手册补图（2027-01-02 收尾，当前最新口径，上方历史「24 张截图」数字保留备查）**：`docs/用户手册.md` / `docs/用户手册.docx` 已补全原 16 类未逐一配图的功能，截图总数由 **24 张增至 42 张**（旧 `01`～`24` 原图文件与 MD5 全部不变；新增编号 `25`～`42` 共 **18 张**：其中 **12 张**为本轮在严格隔离环境（隔离库只读克隆 + 隔离后端 18087 + 独立静态代理 + Redis db15）真实无头 Edge 实拍，**6 张**复用同批次（§五十 `manual/web/`）已逐张人工验收合格的清晰原图）。原 16 类缺口（修改密码/密保、我的候补、投诉举报、学习报告、我的评价、我的收藏、收入统计、课时账单、候补队列、老师评价、老师排班、科目管理、投诉处理、违规记录、待介入订单、公告管理、操作日志）**16/16 已全部配图，手册中无【待补】标记**；手册新增 `3.15 我的收藏` 小节（原 `3.15` 小程序入口顺延为 `3.16`），第 7 章「图片来源与对应功能」更新为 42 张逐图映射表、第 8 章「已知边界与待确认项」更新为补图后真实边界。`docs/用户手册.docx` 由 Pandoc 重新生成并校验（zip 完整、内嵌 `word/media/*` 42 个、`<a:blip>` 43 处（`09-messages.png` 引用 2 次）、405 段落 / 8 表格、中文无乱码）。本地（不进 git）报告 `docs/任务报告-2027-01-02-收尾-用户手册补图.md`（含 `.docx`）与证据 `docs/测试证据-2027-01-02-收尾-用户手册补图/`。
- **收尾四项处理之（二）后端 Maven 公开源 CVE 补扫（2027-01-02 收尾，已完成真实公开源扫描，取代上方「后端 CVE 比对/扫描未完成」的旧状态；后端依赖未做任何升级）**：本机仍无 `NVD_API_KEY`、离线 NVD 库与 OSS Index 凭据（OWASP NVD 403/404、OSS Index 401 属已知不可用，未硬试），改用可达的公共漏洞源 **OSV.dev API**（主）+ **GitHub Advisory API**（交叉核实）完成真实扫描：`mvn -o dependency:tree` 清点 **124 个 GAV**（93 个 compile/runtime 声明，其中 11 个为 starter POM 聚合空包、1 个为不打包的 Lombok；fat jar `BOOT-INF/lib` 实含 **86 个内嵌 jar**）。OSV 命中 **116 个唯一漏洞 ID（GHSA）**、展开为 **118 个「GAV×漏洞」组合**（涉及 29 个 GAV）：querybatch 0 错误、29 个命中 GAV 单查复核一致、**116/116 漏洞详情拉取成功 0 失败**；GitHub Advisory 对严重级别优先的前 **56 条 GHSA 逐条核实 56/56 成功 0 失败**，且这 56 条中 **OSV 与 GitHub 严重级别 100% 一致（0 分歧）**。互斥三组口径（严格加总 114+1+3=118 对、112+1+3=116 唯一漏洞）：**A 组（真实打入 fat jar `BOOT-INF/lib` 的内嵌实体库）25 个内嵌依赖命中 114 对、112 个唯一漏洞（Critical 13 / High 42 / Moderate 43 / Low 14）**；B 组为 `spring-boot-starter-actuator` POM 聚合声明 1 个 High（`GHSA-mgvc`，当前 Actuator 仅暴露 `health,info`）；C 组 3 个纯 test scope 依赖漏洞（`assertj-core`、`json-smart` High，`xmlunit-core` Low）不进入生产 jar。13 个生产 Critical 分布：`tomcat-embed-core:10.1.20` 9 个、`spring-webmvc:6.1.6` 2 个、`netty-handler:4.1.109.Final` 1 个、`GHSA-qrf8`（Spring Boot 尾斜杠路径授权绕过，官方 3.x 尚未标出修复版本号，`last_affected: 3.4.13`）同时命中 2 个内嵌包计 1 个唯一。代码只读上下文参考：`JwtUtil` 仅用 `parseClaimsJws`（不走 JWE 解压，故 `jjwt` 的 JWE 漏洞 `GHSA-j78m` 触发路径受限，官方亦未标修复版本）、22 个注解式 `@RestController` 且 `RouterFunctions` 0 处。**按红线未改 `pom.xml`（SHA-256 前后一致）、未升级任何后端依赖、未改业务代码**；给出经逐条区间校验的参考覆盖目标（`tomcat-embed-core` `10.1.62` 覆盖全部 39 项 Tomcat 10.1.x 命中、Netty `4.1.137.Final` 联合覆盖 handler/codec/common 11 项、`jackson` `2.18.11` 覆盖 12+3 项，Spring Framework `6.1.x` 已 14/16 无补丁需专项评估 BOM 升级）供后续单独立项，非本轮直接替换建议。本地（不进 git）报告 `docs/任务报告-2027-01-02-收尾-后端依赖CVE补扫.md`（含 `.docx`）与证据 `docs/测试证据-2027-01-02-收尾-后端依赖CVE补扫/`。
- **收尾四项处理之（三）真机与生产 `wss://` 条件复核（2027-01-02 收尾，仍维持「未验证/阻塞」，与上方既有结论一致）**：实时只读复核确认，当前环境仍不具备真机与生产 `wss://` 验证条件：6 处 `adb.exe` 连接目标均为 0（无手机接入/未获扫码配合）、微信开发者工具未运行且需用户扫码、WLAN `ddg_5G` 仍为 Public 公用网络（`NetworkCategory=0`）且项目 JDK 17（`D:\javaweb\jdk-17.0.18\bin\java.exe`）仍有两条针对 Public 配置文件的入站防火墙 Block 规则启用（`Action=4, Profile=4`）；仍无已备案域名、正式 CA 证书、生产服务器反代权限和微信公众平台管理员 `socket` 合法域名配置权限。**未擅自修改 Windows 防火墙或网络类别**，未重跑既有自签实验、未把 §五十一 的 28/28 局域网协议预检或 26/26 本机自签 `wss://` 结果冒充真机/生产验证；README「未验证」结论保持不变。未改动既有旧报告与旧证据文件，新建本地（不进 git）核对报告 `docs/任务报告-2027-01-02-收尾-真机与生产wss条件核对.md`（含 `.docx`），只读复核证据追加于 `docs/测试证据-2027-01-02-验收补强-真机与生产wss/2027-01-02-closing-recheck/`（旧文件未覆盖）。
- **收尾四项处理之（四）`vite` / `vue-tsc` 跨主版本升级状态说明**：该项为高风险跨主版本升级，按提示词要求从当前 `main` 新建独立分支 `chore/upgrade-vite-vue-tsc` 单独实施验证（`vite`≥8.4.6、`vue-tsc`≥3.4.5），全部验证通过才合入 `main`，失败则回退；本节前记提交时该项尚在独立分支验证中，**上方第 137 行「5 项已知遗留」仍为当前 `main` 的 `npm audit` 口径**，升级最终结果见后续最新条目与交接单对应节。
- **收尾四·vite / vue-tsc 跨主版本升级（2027-01-02，本条为当前 main 最新 npm 口径）**：`web-app` 开发依赖已升级 `vite` `5.4.21→8.4.6`（声明 `^8.4.6`）、`vue-tsc` `2.2.12→3.4.5`（声明 `^3.4.5`）、`@vitejs/plugin-vue` `5.2.4→6.1.2`（声明 `^6.1.2`），Vite 8 使用 Rolldown（`rolldown@1.6.0`），`esbuild` 已移出依赖树，`typescript` 实装仍为 `5.9.3`；零业务源码、`vite.config.ts`、`tsconfig.json` 改动，根 `dependencies` 未变。官方源 `npm audit --registry=https://registry.npmjs.org` 在 `web-app` 全量、`web-app --omit=dev`、`frontend-common` 三处均为 **0 漏洞（exit=0）**，取代上方「vite 5.4.21 等 5 项已知遗留」及「分支验证中」的阶段性描述（历史轮次条目保留原文备查）。`npm run build`（`vue-tsc --noEmit && vite build`）在升级分支与合入 `main` 后均 **exit=0**（仍有既有的 chunk >500kB 体积提示，非报错）。隔离环境（隔离库克隆 + 隔离端口 + Redis db15 + 独立实时通道，测后已全部清理并核验真实库/真实 8080 未变）实测：Web 业务冒烟 **10/10 通过**（登录、找家教、授课日历、我的学生→学习档案、实时私信互发 70ms、强制断开重连 1193ms，0 非 200 API、0 JS 异常、0 业务控制台错误）；原 42/42 E2E 脚本未归档，按 `docs/测试证据-2027-01-02-实时消息与通知-一期/02-web-e2e.json` 的 42 项检查点名称与口径复刻执行 **42/42 通过**。后端本轮零代码改动，未重跑 846 单测（846 用例全绿基线不变）；真机与生产 `wss://` 仍维持「未验证」。详见 `docs/任务报告-2027-01-02-收尾-vite与vue-tsc升级.md/.docx` 与 `docs/测试证据-2027-01-02-收尾-vite与vue-tsc升级/`。
- 历史脚本 `.tools/test_*.ps1` 为早期手工验证脚本，部分接口/口径已过时，以当前自动化测试与 `scripts/` 脚本为准。

## 答辩演示数据重置（重要：仅本地演示库）

> ✅ **基线已刷新为 18 表（v2，2027-01-01）**：`scripts/demo_snapshot/baseline.sql` 与 `manifest.json` 已包含 `tutor_availability_rule`、`tutor_schedule_exception` 两张空表（`table_count=18`，两新表期望 0 行，SHA-256 校验更新）。2027-01-01 21:00 已在隔离库与真实库先后执行 `reset --yes` 校验通过（真实库自动备份 `docs/demo-backups/before-reset-20270101-210015.sql`，18 张表、订单状态分布 `0:2 1:5 2:1 3:7 4:10 5:1`、message=35、新表 0/0），真实 8080 已用最新 jar 重启。2027-01-02 11:45 执行演示基线恢复（`demo_reset.py reset --yes`，自动备份 `docs/demo-backups/before-reset-20270102-114553.sql`，53.4 KB/18 表）：重置前仅 `message=39` 与基线 35 不一致（01 阶段既有超时定时任务 T1/T2 自然写入），重置后 18 表全部与基线一致（`message=35`、`user=21/tutor=12/appointment=26/admin_log=9/evaluation=6/announcement=3`、订单状态分布 `0:2 1:5 2:1 3:7 4:10 5:1`、新表 0/0），日期按当前时间重基准（DATE +6 天、DATETIME +528355 秒），Redis db0 已清；真实 8080 已用最新 jar 重启（当前 PID **2492**，health UP，OpenAPI 119/134，四账号登录冒烟 200；真实库 `message=39`＝基线 35 + 既有超时定时任务自然写入 4 条提醒，属正常行为）。现在可安全使用下方 reset 流程。

答辩现场演示数据被弄乱、演示账号被锁/订单都完成后，可用 `scripts/demo_reset.py` 一键恢复到经过核验的干净演示基线。

- **适用场景与前提**：仅限本地演示库（`127.0.0.1`/`localhost`，库名 `tutor_platform`、`tutor_platform_demo`、`tutor_platform_*_demo`/`tutor_platform_*_test`）；**不是生产备份恢复工具**，拒绝非本地主机与白名单外的库名。脚本依赖 Python 3.8+ 与 `pymysql`（本机用 `E:\Users\33846\AppData\Local\Programs\Python\Python38\python.exe`）；本机存在 MySQL 官方 `mysqldump`/`mysql` 时优先使用（自动探测 `D:\Program Files\MySQL\MySQL Server 8.0\bin`），找不到时自动退回纯 pymysql 导出/导入。
- **基线内容**：`scripts/demo_snapshot/baseline.sql`（**v2：18 张表**，保留 2026-12-27 整理后的全部演示数据，仅追加 2027-01-01 新增的 `tutor_availability_rule`/`tutor_schedule_exception` 两张空表 DDL，恢复后 0 行；SHA-256 与字节数记录在 `manifest.json`，每次执行前校验，缺失/篡改拒绝执行）。基线含 21 个虚构用户（`admin`/`tutor01`/`tutor02`/`student01` + 扩展账号）、6 个科目、12 条家教（11 上架 + 1 待审核）、26 条订单（状态 0:2、1:5、2:1、3:7、4:10、5:1，含 1 条授课中订单与 `student`/`timeout`/`admin` 三种完成来源样例）、6 份学习报告、6 条评价、3 条投诉、4 条候补、35 条消息等；整理明细与刷新说明见 `scripts/demo_snapshot/CURATION.md`。
- **日期重基准**：每次 `reset --yes` 恢复后，脚本把基线所有非生成列 DATE/DATETIME 字段按 `now - 2026-12-27 09:00:00` 平移（DATE 按日历天数、DATETIME 按秒），保证待确认单永远是「刚下单 8/16 分钟前」、已预约/授课中/调课/候补日期始终在未来、历史订单仍在过去，定时任务不会刚恢复就把演示单关闭/提醒/完成。消息/公告/报告正文里的日期文字是静态文本，不随重基准改写（订单号、状态、时间字段均正确）。
- **标准命令**（在 `project` 目录下）：
  ```bash
  # 1) 只读检查（推荐每次先看）：目标库、基线摘要、当前行数对比、后端端口/Redis 状态
  E:\Users\33846\AppData\Local\Programs\Python\Python38\python.exe scripts\demo_reset.py status

  # 2) 演练（默认只打印计划，不写任何数据）
  ... scripts\demo_reset.py reset

  # 3) 正式重置：先停掉 8080 后端，再执行
  ... scripts\demo_reset.py reset --yes

  # 只备份当前库（不覆盖）
  ... scripts\demo_reset.py reset --backup-only

  # 用备份回滚（会先自动备份当前库，再导入指定备份，不做日期重基准）
  ... scripts\demo_reset.py restore-backup --file docs\demo-backups\before-reset-YYYYMMDD-HHMMSS.sql --yes
  ```
  隔离库演练示例：`... scripts\demo_reset.py reset --database tutor_platform_reset_test --redis-db 15 --backend-port 18081 --yes`。
- **安全保护**：`reset` 必须显式 `--yes`（不会单次回车确认）；只允许本地主机与白名单演示库；执行前自动把当前库完整 dump 到 `docs/demo-backups/before-reset-YYYYMMDD-HHMMSS.sql`（不自动删除历史备份，备份失败立即中止）；检测到后端端口（默认 8080）正在监听会中止；恢复后校验表数/行数/订单状态分布/核心账号/时间健康，不一致返回非 0 并保留备份路径；日志不打印密码。
- **Redis 清理**：恢复成功后仅对指定 DB 执行 `FLUSHDB`（默认 db0，绝不 `FLUSHALL`）；Redis 不可用只告警，不阻断数据库恢复（之后建议手动清理或重启后端）。
- **标准流程**：停 8080 后端 → `demo_reset.py reset --yes` → 启动后端（`java -jar backend/target/tutor-platform-backend-1.0.0.jar --spring.profiles.active=dev`）→ 用 `student01`/`tutor01`/`tutor02`/`admin`（密码 `123456`）登录冒烟。
- **会覆盖目标库全部数据并清理 Redis 当前 DB**；若当前库有需要保留的数据，请先确认 `before-reset-*.sql` 备份或用 `--backup-only` 额外备份。回滚到重置前状态用上面的 `restore-backup` 命令（或 `mysql` 导入备份 SQL）；回滚旧备份后日期可能过期，可再 `reset --yes` 回到演示基线。

## 环境变量速查

| 变量 | 作用 | 默认值（dev） |
|------|------|---------------|
| `MYSQL_HOST` / `MYSQL_PORT` / `MYSQL_USER` / `MYSQL_PASSWORD` | 后端 MySQL 连接 | `localhost` / `3306` / `root` / `root` |
| `REDIS_HOST` / `REDIS_PORT` / `REDIS_PASSWORD` | Redis 连接（不可用自动降级） | `localhost` / `6379` / 空 |
| `JWT_SECRET` | JWT 签名密钥（prod 必须覆盖且 ≥32 位非默认值） | 仅 dev 默认值，不在此列出 |
| `UPLOAD_DIR` | 头像/认证材料/投诉证据存储目录 | `E:/毕业设计/project/uploads` |
| `LOG_LEVEL` | 后端日志级别 | `INFO` |
| `REALTIME_ENABLED` | 实时 WebSocket 通道开关（false 时票据接口 503、端点不注册） | `true` |
| `REALTIME_ALLOWED_ORIGINS` | WebSocket 握手 Origin 白名单（逗号分隔，禁用通配 `*`） | `http://localhost:5173,http://127.0.0.1:5173` |
| `VITE_API_BASE_URL` | 小程序/移动端构建时覆盖请求基地址 | `utils/request.uts` 默认 LAN 地址（会随 DHCP 变化） |

> `docs/`、`.tools/`、`target/`、`node_modules/`、`unpackage/` 已按项目惯例不提交 git；论文/报告类文档位于项目外 `E:\毕业设计\`，不在本仓库内。
