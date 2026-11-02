# 校循环 AI 前端 · 05 会话与通知模块

阶段 B。覆盖范围：学生端会话列表、会话详情（游标分页、新消息轮询、文本/图片消息、已读、幂等发送）、通知中心；管理端会话监管（列表、全量消息、隐藏/恢复）。

边界：聊天只留痕，不改变订单状态（订单动作必须走 06 正式流程）；被隐藏消息学生端显示占位、不保留原文缓存；管理端监管视图为只读，不能代发消息。

## 1. 页面与路由

| 路由 | 端 | 登录要求 | 说明 |
|---|---|---:|---|
| `/conversations` | 学生 | 是 | 会话列表 |
| `/conversations/:id` | 学生 | 是 | 会话详情（聊天） |
| `/notifications` | 学生 | 是 | 通知中心 |
| `/admin/conversations` | 管理 | 后台 | 会话监管列表 |
| `/admin/conversations/:id` | 管理 | 后台 | 消息监管详情 |

## 2. 接口使用

学生端：

| 接口 | 使用位置 |
|---|---|
| `GET /api/v1/conversations?page&size` | 会话列表 |
| `GET /api/v1/conversations/{id}` | 详情头部（对方/关联对象/最近一条） |
| `POST /api/v1/conversations`（kind=ITEM/ORDER，幂等） | 商品详情“联系物主”；订单详情“联系对方”优先来源会话，仅历史订单才建 ORDER |
| `GET /api/v1/conversations/{id}/messages?beforeId\|afterId&limit` | 消息加载 / 拉新 / 翻历史 |
| `POST /api/v1/conversations/{id}/messages` | 发送（text 或 fileId，`clientMsgId`） |
| `POST /api/v1/conversations/{id}/read` | 已读（上报最大已展示消息 id） |
| `GET /api/v1/conversations/unread-count` | 全局聊天未读角标（TopBar + LeftBar，15s 轮询、页面隐藏暂停） |
| `POST /api/v1/files`（purpose=chat_image） | 图片消息上传 |
| `GET /api/v1/notifications?page&size&unreadOnly` | 通知列表 |
| `POST /api/v1/notifications/{id}/read` / `read-all` | 标记已读 |
| `GET /api/v1/notifications/unread-count` | TopBar 角标（30s 轮询） |

管理端：

| 接口 | 使用位置 |
|---|---|
| `GET /api/v1/admin/conversations?kind&participantId&page&size` | 监管列表 |
| `GET /api/v1/admin/conversations/{id}` | 监管详情头部（双方/关联对象/最近一条） |
| `GET /api/v1/admin/conversations/{id}/agreements` | 商品/求租沟通会话的交易约定记录（只读排查） |
| `GET /api/v1/admin/conversations/{id}/messages?beforeId&limit` | 全量消息（含 HIDDEN 原文） |
| `POST /api/v1/admin/messages/{id}/hide` | 隐藏（原因必填） |
| `POST /api/v1/admin/messages/{id}/show` | 恢复 |

## 3. 页面设计

### 3.1 会话列表 `/conversations`

- 数据：`GET /conversations`（服务端按最近消息时间倒序）。
- 行：对方头像 + 昵称；会话标题（ITEM：商品标题 + 首图缩略；DEMAND：求租 + 需求标题；ORDER：订单号 + 商品标题）；最近一条消息摘要（TEXT 显示文本、IMAGE 显示“[图片]”、被隐藏显示“[已隐藏消息]”）；未读数角标（`unreadCount`）；时间。
- 点击 → `/conversations/:id`；进入时不立即清零未读（以详情页已读为准）。
- 会话创建入口（幂等，不产生重复会话）：
  - 商品详情“联系物主”：`POST /conversations {kind: ITEM, itemId}` → 成功直接跳详情页；
  - 订单详情“联系对方”：`POST /conversations {kind: ORDER, orderId}` → 同上。
  - 失败：`ITEM_NOT_AVAILABLE`/404 → toast“无法发起咨询（商品不可交易）”；`VERIFICATION_REQUIRED` → 认证入口。
- 空状态：“还没有会话，去商品市场逛逛”→ `/items`。
- 列表分页：加载更多（内部页码）。

### 3.2 会话详情 `/conversations/:id`

布局：头部（数据 `GET /conversations/{id}`：对方信息 + 关联对象入口：商品 → `/items/:id`；订单 → `/orders/:id`）+ 消息区（滚动容器）+ 输入栏。切换会话（路由 `:id` 变化）重置每会话状态并重新加载。

**会话类型**

- `ITEM` 商品咨询（关联商品）、`ORDER` 订单会话（历史）、`DEMAND` 求租沟通（关联来源需求，`item` 为可选优先商品）。
- `DEMAND` 会话：任何认证用户联系求租者、或求租者从匹配页「联系协商」时统一进入此会话，可正常聊天；`item` 为优先商品（正向匹配带入，可空）。联系人物主在会话内「发起交易约定」时选择自己的在租商品（默认优先商品），约定/订单都留在这个会话，不再新建 `ITEM` 会话。
- 会话列表：`DEMAND` 行展示“求租 + 需求标题”；`ITEM` 行展示商品；`ORDER` 行展示订单号。

**交易约定入口与卡片（ITEM / DEMAND 会话）**

- 头部“发起交易约定”：`ITEM` 会话任一参与者可见（物主与买方均可发起）；已存在待确认约定时改由约定卡片操作。
- `DEMAND` 会话：联系人物主在头部看到“发起交易约定”，抽屉内先选择自己的在租商品（默认带入会话优先商品，不要求同品类）再填写租赁条款；求租者看到提示“对方可在本会话选择在租商品发起交易约定”。需求结束后不再显示入口。
- 约定抽屉（`TradeAgreementDrawer`）：发起/修改共用表单；金额以元填写、提交转分；提交携带幂等键；修改携带当前 `revision` 并提示“修订号 +1，双方需重新确认”。
- 待确认约定卡片（`TradeAgreementCard`）：抬头“你发起/对方发起”+ 修订版；按 `allowedActions` 渲染确认/修改/拒绝/撤回（发起方 withdraw/edit、对方 confirm/reject/edit），查看订单入口。
- 聊天交易卡片（`TradeMessageCard`）：同样显示“你发起/对方发起”；内容随订单最新态刷新，历史卡为冻结记录。
- 窄屏头部：返回/头像/昵称一行；商品与来源求租单独一行（商品标题最多两行、超出省略）；“发起交易约定”独占一行全宽；约定卡片头部的标签与发起时间允许换行，避免横向溢出与标题被挤压；`DEMAND` 会话的约定卡片显示所选商品。
- 来源求租（09 §3.6）：头部追加“来自求租：XXX”（→ `/demands/:id`）；需求结束（`sourceDemand.status` 非 ACTIVE 且本会话无已完成订单）时隐藏“发起交易约定”并显示横幅：`RESOLVED` → “该求租已通过其他物主完成交易（交易已完成），本会话已结束（仍可聊天）”；`CLOSED/EXPIRED` → “该求租已关闭或过期，本会话已结束（仍可聊天）”；成交会话不显示横幅。
- 系统消息：订单因求租成交被自动取消时，会话内出现系统通知消息（系统通知账号发送的 TEXT）说明原因。

**消息加载与同步**

- 初始：`GET messages`（不传游标，`limit=20` 取最新）正序渲染。
- 翻历史：滚动到顶部且 `hasMoreOlder` → `beforeId = 当前最早消息 id` → 前插（保留滚动位置）。
- 拉新：页面可见时每 3s 以 `afterId = 本地最新消息 id` 拉取；`document.hidden` 时暂停；仅追加 `id > afterId` 的新消息（按 id 去重）；无新消息不触发重渲染；离开页面（含路由跳转）停止轮询。
- 新消息到达且页面可见：自动滚动到底部（仅当用户已在底部附近时，否则显示“有新消息”悬浮按钮）。

**消息渲染**

- 分组渲染：连续同发送人消息为一组（换人或跨天断组）；组内间距 10px、组间距 24px；时间戳（12px 浅色）统一置于消息组下方（当天 HH:mm，跨天 MM-DD HH:mm）；日期分隔条（跨天）。气泡：本人右侧、对方左侧，15px 字号、12/16 内边距、限宽 72%、来源侧收角；消息区浅灰底。
- TEXT：纯文本换行显示；IMAGE：`FileImage`（鉴权 blob，点击放大）；加载失败占位“图片加载失败，点击重试”。
- `hidden = true`：灰色占位气泡“该消息已被隐藏”（不保留原文，刷新后同样为占位）。
- 失败态：发送失败的消息显示红色“发送失败”+ 重发按钮（重发复用同一 `clientMsgId`）。

**已读**

- 口径与服务端一致：只把**已展示**的消息计为已读。维护“最大已展示消息 id”（初始加载 = 最新消息 id；拉新仅当用户已在底部附近或消息为本人发送时更新；上翻历史不扩大该值）。
- 页面可见时，每当有 `id > 上次已上报` 的已展示消息，防抖（≤2s 一次）调用 `POST /read {messageId = 最大已展示 id}`；`document.hidden` 时不上报。
- 上翻查看历史时新到的未读保留角标（不自动已读）；滚动回底部 → 未读清零（更新已展示 id 并上报）。
- 路由离开/组件卸载前补一次已读（当前最大已展示 id）。
- 角标刷新不依赖已读上报的时机：会话列表/TopBar/LeftBar 按各自拉取/轮询刷新。

**发送**

- 输入区（上下两层一体式输入框）：上层无边框多行文本（≤2000，计数显示于右下，Enter 发送 / Shift+Enter 换行）；下层工具行（图片入口 purpose=`chat_image`，1 张，选择后进入待发预览可移除）+ 右侧圆形发送按钮。
- 发送流程：生成 `clientMsgId`（uuid）→ `POST messages`：
  - 201 → 追加消息，清空输入；
  - 200（同 key 重发返回原消息）→ 用服务端消息替换本地 pending 气泡（不产生重复）；
  - `RATE_LIMITED`（默认 300 条/分钟）→ 保留草稿，toast（message 含说明）；
  - `DUPLICATE_CLIENT_KEY` → toast“消息内容已变更，请重新发送”（新 key 重发）；
  - 网络失败 → 本地标记失败，可点重发（同 key）。
- 不做乐观删除；消息不可编辑（后端无编辑接口）。
- SUSPENDED 用户：已有订单会话可发送；新商品咨询发送失败按 `SANCTION_BLOCKED` 提示（后端裁决）。

### 3.3 通知中心 `/notifications`

- 布局：筛选（全部 / 未读）+ 列表 + 顶部“全部已读”按钮。
- 行：标题、正文摘要（两行）、时间、未读点标记。
- 点击行：`POST /notifications/{id}/read` → 按 `refType` 跳转：

| refType | 跳转 |
|---|---|
| ORDER | `/orders/{refId}` |
| ITEM | `/items/{refId}` |
| FUND | 我的订单 `/orders`（通知 ref 为款项 ID，无“款项 → 订单”查询接口；用户从列表进入对应订单的款项区核对） |
| CASE | `/cases/{refId}` |
| SANCTION | `/sanctions` |
| VERIFICATION | `/verification` |
| DEMAND | `/demands/{refId}` |
| 无 ref | 留在通知页 |

- “全部已读”：`POST read-all` → 刷新列表 + 角标清零。
- 分页：加载更多。

**角标（学生端，00 §8 登记）**

- 通知角标（TopBar 铃铛）：30s 轮询 `notifications/unread-count`；badge 显示数字（>99 显示 99+）；点击 → `/notifications`；进入通知页后停止独立轮询（以页面数据为准）。
- 聊天未读角标：共享 `['conversations','unread-count']` 查询，15s 轮询 `conversations/unread-count`，`document.hidden` 时暂停、窗口重新聚焦立即刷新（TopBar 与 LeftBar 同一查询实例，单轮询源）：
  - TopBar 消息入口：数字 badge（>99 显示 99+）；
  - LeftBar “消息”菜单：展开态数字 badge（>99 显示 99+），折叠态红点；
  - 会话列表行：按 `unreadCount` 角标（>0 时预览加粗、>99 显示 99+）。

### 3.3.1 新消息提醒（浏览器内，04 §2.3）

- 数据：会话列表轮询（`['conversations','list',0]`，15s，隐藏时继续）比较各会话未读数增量；全局未读复用 `['conversations','unread-count']`。
- 触发：仅聊天新消息（未读数增加）；首次加载不提醒。
- 形式：TopBar 右上角站内弹窗（AntD notification）+ 标签页标题闪烁；不做桌面系统通知与 Web Push。
- 折叠：同一会话 30s 内只弹一次；弹窗展示最新一条摘要与 `+N 条新消息`；点击进入该会话。
- 抑制：正在该会话页（`/conversations/:id`）时不弹。
- 标题：隐藏时显示 `(N) 校循环AI` 并闪烁，切回后恢复 `校循环AI`。
- 设置：TopBar 齿轮入口，`localStorage['educycle.chat.reminder'] = {popup, sound}`，默认 `{popup: true, sound: false}`；关闭弹窗后不再提醒，声音开关生效（Web Audio 短提示音）。

### 3.4 管理端会话监管 `/admin/conversations`

- 筛选栏：`kind`（ALL/ITEM/ORDER/DEMAND）、参与者（输入用户名/昵称 → 先 `GET /admin/users?keyword=` 搜索，选择后传 `participantId`）。
- 表格列：会话类型、关联对象（商品标题 / 订单号）、参与者 1、参与者 2、最近消息、创建时间、操作（详情）。
- 分页：服务端分页。

### 3.5 管理端消息详情 `/admin/conversations/:id`

- 头部：`GET /admin/conversations/{id}`（双方 + 关联对象入口：商品 → `/admin/items/:id`；订单 → `/admin/orders/:id`）。
- 交易约定区块（商品/求租沟通会话、有约定时显示，只读排查）：`GET /admin/conversations/{id}/agreements`；`currentPending` 置顶（阶段标签 + 订单号 + 修订版 + 租期/应还或最终价 + 总租金·押金·面交时应付 + 待确认截止时间），其后历史记录列表（与 `currentPending` 同 ID 去重）；行内“查看订单” → `/admin/orders/:id`。
- 数据：`GET /admin/conversations/{id}/messages`（游标翻页，含 HIDDEN 原文，上翻累积加载）。
- 消息行：发送人、时间、类型、内容（TEXT 原文 / IMAGE 预览）、状态（VISIBLE / HIDDEN 标签）。
- 行操作：
  - 隐藏（VISIBLE 行）：`ReasonModal`（必填）→ `POST /admin/messages/{id}/hide`；
  - 恢复（HIDDEN 行）：确认 Modal → `POST /admin/messages/{id}/show`。
- 操作后刷新消息列表（学生端重进会话页看到占位）。
- 页面只读：无输入栏、无发送按钮；顶部显示双方与关联对象（商品/订单入口）。

## 4. 验收点

- 两个账号从同一商品发起咨询得到同一会话（幂等）；求租沟通按“需求 + 两人”唯一；ORDER 会话仅历史兼容（新流程不再创建）。
- 刷新、重新登录后消息与未读数可恢复；游标翻页（上翻历史、下拉拉新）无遗漏、无重复。
- 同 `clientMsgId` 重复提交返回原消息（界面不出现重复气泡）；同 key 不同内容提示重新发送。
- 发送限流（默认 300/分钟）触发时草稿保留；网络失败可重发且最终只产生一条。
- 已读口径：仅已展示消息计已读。新消息到达时用户在底部附近/本人发送 → 自动已读并清零；上翻查看历史期间新消息保持未读角标，滚动回底部后清零。
- 角标一致性：TopBar / LeftBar / 会话列表三处未读数字与后端 `unread-count` 一致（隐藏消息不计）；切后台（标签页隐藏）期间不上报已读、不拉新，回前台立即刷新。
- 后台隐藏消息：学生端立即（重取后）显示占位且无原文缓存；管理端监管页可见原文并可恢复。
- 通知点击跳转目标正确并标记已读；“全部已读”后列表与角标同步。
- 聊天中约定改价不改变订单：订单详情金额以接口为准（与 06 联调）。
- 会话详情页面隐藏时拉新轮询暂停、回前台立即拉取；离开页面后不再拉取。
- 新消息提醒：未读数增加时右上角弹窗并闪烁标题；同会话 30s 内只弹一次且显示条数；当前会话页不弹；点击进入会话；关闭弹窗开关后不再提醒，声音开关生效；切回标签页标题恢复。
