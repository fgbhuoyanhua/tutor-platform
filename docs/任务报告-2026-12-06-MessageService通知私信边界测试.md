# MessageService 通知/私信边界测试报告

- 日期：2026-12-06
- 范围：`MessageServiceImpl` 的通知（type≠4）与私信（type=4）边界
- 测试文件：`backend/src/test/java/com/tutor/platform/service/impl/MessageServiceTest.java`
- 提交：`8ce72da test: 补 MessageService 通知私信边界测试与变异自检`
- 生产代码：**零改动**（变异测试期间临时删除过条件，已还原，`git diff` 为空）

## 一、结论

1. 新增 `MessageServiceTest`，**10 条用例**；`mvn -o test` 从 112 条增至 **122 条，122/122 全绿**。
2. 「删除已读」实现符合项目规则：只删当前用户 `is_read=1` 且 `type<>4` 的消息；**已读私信、未读私信、未读通知均保留**。
3. 「全部已读」**没有区分**通知和私信：`markRead` 只按 `to_id + is_read=0` 更新，type=4 私信也会被置为已读。这不是删除，不会造成私信丢失，但会清掉私信未读状态，属于 P1 口径风险。
4. 「未读数」统计**包含私信**：`unreadCount` 只按 `to_id + is_read=0` 计数，没有 type 条件。当前 Web 顶栏铃铛因此会把私信未读也算进通知角标。
5. 越权防护成立：`markOneRead`、`deleteRead` 都带 `to_id=当前用户`，非接收方操作别人的消息不会生效；但接口仍返回成功，不会提示“无权限/无此消息”，属于体验问题。
6. 没有发现“删除已读会误删私信”的实现缺陷。真正需要产品拍板的是「全部已读」和「未读数」是否要按通知/私信拆开。

## 二、实现事实（按代码，不按应该）

| 方法 | 实际查询/更新条件 | 与“通知/私信分开”的关系 |
|---|---|---|
| `send(fromId,toId,type,content)` | 原样 `setType(type)`，`setIsRead(0)`，插入 | type 1/2/3/4 都原样落库，Service 不校验范围 |
| `deleteRead(uid)` | `to_id=uid AND is_read=1 AND type<>4` | **符合规则**，私信不会被删 |
| `markRead(uid)` | `to_id=uid AND is_read=0` | **不区分**，私信也会被标记已读 |
| `unreadCount(uid)` | `to_id=uid AND is_read=0` | **不区分**，私信计入未读数 |
| `markOneRead(uid,msgId)` | `id=msgId AND to_id=uid` | 只能操作自己的消息；非本人更新 0 行 |
| `conversation(uid,otherId)` | 查询 `type=4` 且双方任一方向；进入后只把对方发来的 `type=4` 未读私信标已读 | **符合规则**，通知不进入私信会话，也不会被会话已读逻辑改掉 |
| `listByUser(uid)` | `to_id=uid`，无 type 条件 | 返回全部类型；Web 通知页需自行过滤 type≠4 |

相关代码位置：

- `MessageServiceImpl.send`：27–37 行
- `MessageServiceImpl.conversation`：39–57 行
- `MessageServiceImpl.unreadCount`：100–106 行
- `MessageServiceImpl.markRead`：108–115 行
- `MessageServiceImpl.deleteRead`：117–123 行
- `MessageServiceImpl.markOneRead`：125–132 行
- `MessageController.send`：34 行固定传 `4`；type 1/2/3 由其他业务服务内部调用

## 三、新增测试用例（10 条）

| # | 测试方法 | @DisplayName | 断言要点 |
|---|---|---|---|
| 1 | `deleteReadKeepsReadPrivateMessage` | 删除已读：只删 type≠4 的通知，type=4 的已读私信必须保留 | **核心**：已读预约通知/订单通知删除；已读私信保留；未读通知/未读私信保留 |
| 2 | `markReadAlsoMarksPrivateMessages` | 全部已读：当前实现不区分通知和私信，type=4 私信也会被置为已读 | 通知与私信都变 `is_read=1`；未读数归 0 |
| 3 | `unreadCountIncludesPrivateMessages` | 未读数：统计口径包含私信，不是只统计通知 | 插入 1 条通知 + 1 条私信后，未读数增加 2 |
| 4 | `sendPersistsType[1]` | 发消息：type 1预约/2订单/3系统/4私信 均原样落库且初始未读 | type=1 预约消息字段正确、初始未读 |
| 5 | `sendPersistsType[2]` | 同上 | type=2 订单消息字段正确、初始未读 |
| 6 | `sendPersistsType[3]` | 同上 | type=3 系统消息字段正确、初始未读 |
| 7 | `sendPersistsType[4]` | 同上 | type=4 私信字段正确、初始未读 |
| 8 | `cannotMarkOthersMessageRead` | 越权：不能把别人的消息标记为已读 | 发送方标记接收方消息无效；接收方本人可标记 |
| 9 | `cannotDeleteOthersReadNotification` | 越权：不能删除别人的已读通知 | 非接收方删除无效；接收方本人可删除 |
| 10 | `conversationOnlyReturnsPrivateAndMarksOnlyPrivate` | 私信会话：只返回 type=4，不夹带通知；进入对话只把对方私信标已读 | 会话列表全为 type=4；type=1 通知不出现；通知保持未读 |

测试方式：`@SpringBootTest(webEnvironment=NONE)` + 真实 MySQL + `@Transactional` 回滚；直接 `JdbcTemplate` 查 `message` 表，避免“只验证 mock 调用次数、条件写错仍通过”。

## 四、与规则不一致的地方（未改生产代码）

### 4.1 P1：`markRead` 把私信也标成已读

`MessageServiceImpl.markRead` 的条件只有：

```java
.eq(MessageEntity::getToId, uid)
.eq(MessageEntity::getIsRead, 0)
```

没有 `type<>4`。Web 端两个入口都会调用这个全局接口：

- `web-app/src/views/message/MessageCenter.vue` 的「通知」页签，`markAllReadClick()` 调用 `markAllRead()`；页面本身用 `all.filter(m => m.type !== 4)` 正确排除了私信，但“全部已读”按钮仍会把私信未读清掉。
- `web-app/src/components/layout/MainLayout.vue` 的铃铛弹层，`readAll()` 调用同一个 `markAllRead()`，并直接把 `unread` 置 0。

影响：私信不会丢，但私信未读徽标会被清掉；`MessageCenter` 的会话列表未重新加载时，私信角标可能暂时还显示，刷新后才消失。若产品要求“通知/私信未读完全分开”，这里需要改接口或加 `onlyNotice` 参数。

### 4.2 P1：顶栏「通知中心」直接展示了私信

`web-app/src/components/layout/MainLayout.vue` 的 `openNotices()` 使用：

```ts
notices.value = await listMessages();
```

没有过滤 `type !== 4`。而 `frontend-common/src/constants/index.ts` 已把 `4` 映射为「私信」，所以铃铛弹层会把私信按「私信」标签显示在“通知中心”里。与之相对，`MessageCenter.vue` 的通知页签有 `filter(m => m.type !== 4)`，这块是正确的。

影响：这是比“未读数包含私信”更直接的通知/私信混排；属于前端展示口径问题，不在 `MessageServiceImpl` 内部，本次只记录、不改。

### 4.3 P2：类型注释/建表注释没有 type=4

- `MessageEntity.java` 第 24 行注释：`/** 1预约 2订单 3系统 */`
- `backend/sql/init.sql` 第 108 行注释：`COMMENT '消息类型：1预约 2订单 3系统'`

代码和前端常量都已经使用 `4=私信`，但实体和建表注释仍是旧口径。后续维护者容易按注释误判，建议补上“4私信”。

### 4.4 P2：越权操作静默成功

`markOneRead`、`deleteRead` 对非本人消息只更新/删除 0 行，Controller 仍返回 `ApiResponse.ok()`。数据上安全，但调用方无法区分“操作成功”和“这条消息不是你的”。如果答辩要讲权限防护，建议补一个“影响行数=0 时返回 404/403”的产品口径。

## 五、变异测试自检

目的：确认核心测试真的能抓住“只删通知”条件被删掉的回归，而不是无论代码怎样都绿。

步骤与结果：

1. 临时把 `MessageServiceImpl.deleteRead` 的 `.ne(MessageEntity::getType, 4)` 删除。
2. 按项目编译坑要求，删除 `backend/target/classes` 和 `backend/target/maven-status`，强制全量重编译。
3. 执行 `mvn -o -Dtest=MessageServiceTest test`。
4. 结果：`Tests run: 10, Failures: 1, Errors: 0`；失败用例正是核心用例：

```text
MessageServiceTest.deleteReadKeepsReadPrivateMessage
type=4 的已读私信不能被删除 ==> expected: <1> but was: <0>
```

5. 还原 `.ne(MessageEntity::getType, 4)`，再次删除 `target/classes`、`target/maven-status`，执行全量 `mvn -o test`。
6. 结果：`Tests run: 122, Failures: 0, Errors: 0, Skipped: 0`，`BUILD SUCCESS`。

结论：变异被测试捕获；还原后全量通过，生产代码无残留。

## 六、数据库基线与运行命令

测试使用 `@Transactional` 回滚，跑完后基线未变：

```text
appointment=26  message=152  admin_log=39  user=4  tutor=2  evaluation=5
tutor id=1 price=120.00 status=1 grade=初中/高中
tutor id=2 price=150.00 status=1 grade=大学/高中
```

运行命令：

```powershell
$env:JAVA_HOME='D:\JavaWeb\jdk-17.0.18'
& 'E:\毕业设计\project\.tools\apache-maven-3.9.16\bin\mvn.cmd' -o -f 'E:\毕业设计\project\backend\pom.xml' test
```

## 七、建议（等产品口径，不擅自改）

1. 明确“全部已读”到底只清通知，还是通知+私信都清；若只清通知，给 `markRead` 加 `type<>4` 或拆成两个接口。
2. 明确顶栏铃铛是否只显示通知；若是，`MainLayout.openNotices` 增加 `type!==4` 过滤，`unreadCount` 拆成通知未读/私信未读两个口径。
3. 补 `MessageEntity` 与 `init.sql` 的 type=4 注释，避免后续误读。
4. 视需要让越权操作在有 0 行受影响时返回 403/404，而不是静默 200。

## 八、证据

- 单类测试日志：`docs/测试证据-2026-12-06/message-service-test-10.log`
- 变异失败日志：`docs/测试证据-2026-12-06/message-service-mutation-fail.log`
- 全量 122 条日志：`docs/测试证据-2026-12-06/mvn-test-122.log`
- Surefire XML：`docs/测试证据-2026-12-06/TEST-MessageServiceTest.xml`
- 测试后基线：`docs/测试证据-2026-12-06/baseline-after-message-test.json`
- 测试源码：`backend/src/test/java/com/tutor/platform/service/impl/MessageServiceTest.java`
