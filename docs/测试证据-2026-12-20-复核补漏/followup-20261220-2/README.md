# 2026-12-20 复核补漏 · 二次复核证据（用户质疑“好像还有不对的”后）

## 1. Web 两日历选月边界 + 定位实测（Playwright Chromium，1280×900）

脚本：`.tmp_compile\pw\check_calendar.cjs`（测试后已删）。

- 学生 `student01` 打开 `/student/calendar`：初始标题 `我的课程表（2026-12-14 ~ 2026-12-20）`，加载范围 `2026-12-14 ~ 2026-12-20`。
- 月份下拉选 `2026-10`（Element Plus 月面板真实点击“十月”）：
  - 标题 `我的课程表（2026-10-26 ~ 2026-11-01）`
  - 加载范围 `2026-09-28 ~ 2026-11-01`（整月 10-01~10-31 并补齐两端跨月周）
  - 6 条已完成课程：10-26/27/28/29/30 08:00-10:00、10-31 13:00-15:00，均 `王老师 · 数学 · 已完成`，无重复
  - 截图：`check_student_calendar.png`
- 再选 `2026-12`：标题回到今天所在周 `2026-12-14 ~ 2026-12-20`，加载范围 `2026-11-30 ~ 2027-01-03`。
- 老师 `tutor01` 打开 `/tutor/calendar`，选 `2026-10`：标题 `我的授课日历（2026-10-26 ~ 2026-11-01）`，6 条 `张同学 · 数学 · 已完成`；截图 `check_tutor_calendar.png`。
- 修复前问题：`onMonthChange` 只请求 `10-01 ~ 10-31`，但界面显示 `09-28 ~ 10-04` 首周，跨月 9/28~9/30 数据不加载；选历史月份常停在空白首周。

## 2. 管理员解除接单限制（禁用/冻结优先级）实测

临时造数（测试后全部恢复）：`user.id=2` 置 `status=0`；`tutor.id=1` 置 `status=2, penalty_offline=1, restrict_until=2026-12-31 23:59:59, penalty_period=2026-12, penalty_level=2`。

Playwright 以 `admin` 登录 `/admin/users`，定位王老师行：

- 修复前问题：`AdminController.clearRestriction` 对禁用账号也调用 `TutorMapper.clearRestriction`，会把 `penalty_offline` 清 0 但 `tutor.status` 仍为 2；之后管理员点“解冻/解封”时 `restoreAfterPenalty` 因 `penalty_offline=0` 不会恢复上架，王老师永久下架，必须手工重新上架。
- 修复后：
  - 行按钮“解除接单限制”确认框显示“当前处于禁用/冻结/封禁状态，本次只解除接单限制并清空处罚档位，保留处罚下架标记；待执行解冻/解封恢复账号后会自动恢复上架……”。
  - 点确认（原因“测试解除限制-禁用账号保留处罚下架”）→ 提示“已解除接单限制（账号仍被禁用/冻结，解封后恢复上架）”；行内限制接单时间与按钮消失，保留“处罚下架标记”。截图 `check_admin_clear_1.png`。
  - 再点“解冻 / 解封”（原因“测试解封自动恢复上架”）→ 提示“已解冻/解封”；行变“正常”，按钮变“禁用”。截图 `check_admin_clear_2.png`。
  - DB 核对：`user.id=2 status=1, freeze_until=NULL`；`tutor.user_id=2 status=1, penalty_offline=0, restrict_until=NULL, penalty_period=NULL, penalty_level=0, credit_score=81`。
  - `admin_log` 测试新增日志 id=205/206 已删除，总数恢复 60；临时 SQL 改动全部恢复。
- 同时调整 `UserManage.vue` 按钮显示条件：禁用/冻结/封禁且只在 `penaltyOffline`（无限制截止时间）时不再显示“解除接单限制”，避免解封前重复提示/点了按钮仍在的困惑；仍有限制截止时间时保留按钮并在解封后自动恢复上架。

## 3. 移动端候补“去下单”预填同步（微信开发者工具 automator，9420）

临时将 `slot_waitlist.id=9`（student01 张同学/王老师）置 `status=1, time_slot='13:00-15:00', notified_at=NOW(), expire_time='2026-12-21 23:59:59'`（测后恢复 `status=3, time_slot='08:00-10:00', notified_at/expire_time=NULL`）。

- 修复前问题：移动端 `waitlist/list.uvue` 的 `goTutor` 只跳 `/pages/tutor/detail?id=...`，不带老师/日期/时段，学生还需在详情里手动重新找已释放时段；与 Web 已修复的“带参数预填”不一致。
- 修复后（HBuilderX 5.34 全量编译 25 页成功；微信开发者工具清 compile 缓存重开）：
  - `student01` 登录 → 候补页显示“已通知 / 名额已释放…”、“去下单”按钮。
  - 真实 tap「去下单」→ 路径 `pages/order/create`。
  - `PICKER_VALUE 2026-12-26`；`ACTIVE_SLOT 13:00-15:00`；老师王老师 · 数学，页面正常。截图 `check_mobile_prefill_valid.png`。
  - 首次实测发现 URL `encodeURIComponent` 后的 `%3A` 在微信 `onLoad` options 未解码导致时段未选中，已在 `order/create.uvue` 用 `decodeURIComponent` 解码日期/时段并重测通过。

## 4. 并发与回归

- `OrderServiceImpl.rescheduleAccept` 新增 `TutorMapper.lockByUserId` 行锁（学生锁之后、冲突校验之前），串行化同一老师不同学生同时调课到同一时段；`OrderServiceRescheduleTest.rescheduleLocksOrderAndStudent` 已验证锁顺序 `appointment.lockById → user.lockById → tutor.lockByUserId → countStudentConflict`。
- 后端 `mvn -o test`：**280 用例 / 38 测试类，0 失败 0 错误，BUILD SUCCESS**。
- Web `npm run build`：**EXIT=0**（vue-tsc + vite build 20.48s）。
- 移动端 HBuilderX `cli launch mp-weixin --compile true`：**25 页全部编译成功**。
- 找家教半屏：临时把 `tutor.id=2`（李老师）置 `status=1` 并清 Redis 缓存，760×900 实测 2 张卡片：李老师卡 492×214、王老师卡 492×198，单列堆叠，`scrollWidth=490=clientWidth`、页面无横向溢出；测后恢复 `tutor.id=2 status=0` 基线并再次清缓存。截图 `check_tutor_two_cards_760.png`。

## 5. 最终数据基线核对

`appointment=22 / message=186 / admin_log=60 / user=5 / tutor=2 / tutor_violation=3 / tutor_cert=5 / slot_waitlist=4 / evaluation=6 / study_report=6 / announcement=3 / announcement_read=4 / complaint=3`；`user.id=2 status=1, freeze_until=NULL`；`tutor.id=1 status=1 penalty_offline=0 restrict/period=NULL level=0 credit=81`；`tutor.id=2 status=0 cert_status=2`；候补 id9/10/11/12 与测试前一致；`user.id=4 region=NULL`。