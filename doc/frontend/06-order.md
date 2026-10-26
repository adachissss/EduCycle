# 校循环 AI 前端 · 06 订单模块（试算、下单、详情、变更协商）

阶段 C/D。覆盖范围：订单试算抽屉、创建订单、订单列表、订单详情（状态步骤条、商品快照、物主响应、变更协商、评价入口、举报入口）；管理端订单监控（列表/详情/异常关单）。

边界：交接单页（`/orders/:id/handover/:kind`）与款项操作区在 [07](07-handover-fund.md)，本模块订单详情中提供入口与摘要展示；评价提交在订单详情内完成（数据接口属 10），用户公开评价页在 10；聊天只留痕不改订单。

## 1. 页面与路由

| 路由 | 端 | 登录要求 | 说明 |
|---|---|---:|---|
| （试算抽屉，无独立路由） | 学生 | 是 | 商品详情 / 匹配候选触发 |
| `/orders` | 学生 | 是 | 我的订单（四 tab） |
| `/orders/:id` | 学生 | 是 | 订单详情 |
| `/orders/:id/handover/:kind` | 学生 | 是 | 交接单页（07） |
| `/admin/orders` | 管理 | 后台 | 订单监控列表 |
| `/admin/orders/:id` | 管理 | 后台 | 订单监控详情 |

## 2. 接口使用

学生端：

| 接口 | 使用位置 |
|---|---|
| `POST /api/v1/orders/quote` | 试算抽屉（仅出售） |
| `POST /api/v1/orders` | 试算抽屉“确认下单”（仅出售） |
| `POST /api/v1/conversations/{id}/rental-agreements/quote` | 租赁约定抽屉自动试算 |
| `POST /api/v1/conversations/{id}/rental-agreements` | 租赁约定抽屉“提交约定” |
| `GET /api/v1/conversations/{id}/rental-agreements` | 会话详情“租赁约定记录” |
| `GET /api/v1/meeting-places` | 试算、变更（面交点选择） |
| `GET /api/v1/orders?tab&stage&page&size` | 订单列表 |
| `GET /api/v1/orders/{id}` | 订单详情 |
| `POST /api/v1/orders/{id}/accept` / `reject` / `withdraw` | 详情动作区（物主响应 / 买方撤单） |
| `POST /api/v1/orders/changes` | 提出变更 |
| `POST /api/v1/orders/changes/{id}/accept` / `reject` / `withdraw` | 变更协商区 |
| `GET /api/v1/orders/{id}/handovers` | 详情交接摘要（07 负责页面） |
| `GET /api/v1/orders/{id}/funds` | 详情款项区（07 负责交互） |
| `GET /api/v1/orders/{id}/reviews` / `POST /api/v1/orders/{id}/reviews` | 详情评价区 |
| `POST /api/v1/cases`（DISPUTE，targetType=ORDER） | 详情“发起纠纷”（08 的 NewCaseModal） |
| `POST /api/v1/conversations`（kind=ORDER） | 详情“联系对方” |

管理端：

| 接口 | 使用位置 |
|---|---|
| `GET /api/v1/admin/orders?stage&orderType&dispute&buyerId&ownerId&itemKeyword&from&to&page&size` | 监控列表 |
| `GET /api/v1/admin/orders/{id}` | 监控详情 |
| `POST /api/v1/admin/orders/{id}/abnormal-close` | 监控详情 |

## 3. 页面设计

### 3.1 试算抽屉 `OrderQuoteDrawer`（学生端公共组件）

- 触发：商品详情“立即购买”（`forSale`，04）。本抽屉仅出售（`orderType` 固定 `SALE`）；租赁走商品会话的租赁约定抽屉（§3.2，求租匹配“联系协商”携带 `sourceDemandId` 进入会话后发起）。
- 打开时生成 `idempotencyKey = uuid`（抽屉存活期间复用，重试不换键）。
- 表单：

| 字段 | 控件 | 规则 |
|---|---|---|
| `meetingPlaceId` | 选择（`GET /meeting-places`，仅有效点） | 必填 |
| `meetingTime` | 日期时间（仅日期+时点，本地时间） | ≥ 当前 |

- 试算：表单合法后自动 `POST /orders/quote`（变更防抖 500ms）。结果展示：
  1. 商品快照卡：首图、标题、成色、瑕疵、物主；
  2. 金额明细表（全部元展示）：
     - 单价（售价）；
     - 费用行（`fees[]`：类型 + 金额 + note）；
     - **“面交时应付” `dueAtHandoverCents`** 与 **“归还时应付” `dueAtReturnCents`** 两个独立汇总行（分开标注收取时点，不合并成单一总额）。
  3. 须知：当前公告标题 + 查看全文（Modal）——与下单时点版本一致（后端下单再取快照）。
- 确认：“确认以上金额并下单”按钮。点击后把本次试算金额记为 `expectedTotals {dueAtHandoverCents, dueAtReturnCents, depositCents}`。
- 创建：`POST /orders`（试算字段 + `expectedTotals` + `idempotencyKey` + `sourceDemandId?`）→ 成功跳 `/orders/:id`（toast“订单已创建，等待物主响应”）。
- 按钮防重：提交中锁定；网络超时后可点“重试”（同 `idempotencyKey`）。
- 错误分支：

| code | 处理 |
|---|---|
| `QUOTE_CHANGED` | 丢弃旧确认 → 自动重新试算 → 高亮提示“商品条件已变化，请重新确认金额” |
| `DUPLICATE_CLIENT_KEY` | 提示“订单已提交，请勿重复下单”+ 按钮“查看我的订单” |
| `ITEM_OCCUPIED` / `ITEM_NOT_AVAILABLE` | 提示商品不可交易 + 关闭抽屉刷新商品详情 |
| `PENDING_ORDER_LIMIT` | 提示“待响应订单已达 3 单上限，请先处理”+ 入口 `/orders` |
| `VERIFICATION_REQUIRED` / `SANCTION_BLOCKED` / `RATE_LIMITED` / `VALIDATION_ERROR` | 按 00 §6 全局处理 |

### 3.2 租赁约定抽屉 `RentalAgreementDrawer`（学生端公共组件，商品会话内租客发起）

- 触发：商品会话（`/conversations/:id`，ITEM 会话）头部“发起租赁约定”按钮（仅租客、商品 `forRent`、`availability = AVAILABLE` 可发起）；求租匹配“去协商”（09，携带 `sourceDemandId`）直达对应商品会话并打开抽屉。
- 打开时生成 `idempotencyKey = uuid`（存活期间复用，重试不换键）。
- 表单（金额以元填写，提交转分）：

| 字段 | 控件 | 规则 |
|---|---|---|
| `startDate` | 日期 | ≥ 今天（Asia/Shanghai） |
| `rentDays` | 数字 | 商品 `minRentDays`–`maxRentDays`（默认 1–30）前端即时提示 |
| `baseRentCents` | 数字（总租金，元） | > 0；打开时预填“参考日租 × 最短租期”，可改（租客填写，服务端校验） |
| `depositCents` | 数字（押金，元） | ≥ 0；预填商品参考押金，可改 |
| `meetingPlaceId` | 选择（有效面交点） | 必填 |
| `meetingTime` | 日期时间 | ≥ 当前 |
| `agreementNote` | 文本 ≤200 | 可选（约定说明） |

- 试算：表单合法后防抖 500ms `POST /conversations/{id}/rental-agreements/quote`；结果展示两段应付（**面交时应付 = 总租金 + 押金**、**归还时应付 = 服务费**）+ 归还日期 + 商品参考价（仅参考，不参与金额）。
- 提交：`POST /conversations/{id}/rental-agreements`（`expectedTotals` + `idempotencyKey` + `sourceDemandId?`）→ 成功 toast“已提交，等待物主确认，商品尚未锁定”，刷新约定列表/订单/商品/通知并关闭抽屉。
- 错误分支：

| code | 处理 |
|---|---|
| `QUOTE_CHANGED` | 清空试算 → 提示“金额已变化，请重新确认”→ 重新试算后再提交 |
| `AGREEMENT_EXISTS` | 提示“该商品已存在待确认约定，请撤回后重新提交”+ 刷新会话约定卡 |
| `ITEM_OCCUPIED` / `ITEM_NOT_AVAILABLE` | 提示商品不可交易，关闭抽屉 |
| `PENDING_ORDER_LIMIT` | 提示待响应上限 + 入口 `/orders` |
| `DUPLICATE_CLIENT_KEY` | 提示“约定已提交，请勿重复提交” |
| `VALIDATION_ERROR` | 按 message 定位字段 |

- 提交后：商品不锁定、无款项行、无订单会话；会话内出现约定卡（`RentalAgreementCard`：状态 + 金额摘要 + 待确认截止时间 + 动作按钮，见 05 §3.2）；订单进入 `/orders`（我租入的）待响应列表。
- 约定记录：会话详情“租赁约定”区块（`GET /conversations/{id}/rental-agreements`）：`currentPending` 置顶卡（约定摘要 + `responseDeadlineAt` 倒计时 + 动作）+ 历史记录列表（阶段标签 + 跳转订单）。
- 待确认约定的订单详情文案（§3.4）：租客视角“等待物主确认约定，商品尚未锁定”，物主视角“等待你确认该租赁约定”；均注明“确认前商品不锁定、不产生款项；{截止时间} 前未处理将自动取消”；动作：物主“确认约定”（确认后商品锁定）/“拒绝约定”（原因必填），租客“撤回约定”。

### 3.3 订单列表 `/orders`

- Tab（`tab` 参数）：我买到的 `bought` / 我卖出的 `sold` / 我租入的 `rented` / 我租出的 `rented_out`；附加 `stage` 下拉筛选。
- 行（卡片式列表）：订单号 `orderNo`、商品（首图 + 标题）、对方昵称、订单类型标签（出售/租赁）、阶段标签（`StatusTag`，含 `disputeFlag` → 红色“争议中”角标）、金额、更新时间。
- 待响应倒计时：`stage = PENDING_RESPONSE` 且当前用户为物主 → 行内倒计时“剩余 X 分 X 秒响应”（由 `responseDeadlineAt` 本地 1s 计时，纯展示；<5 分钟变红；归零后重取详情，以接口返回为准——后端可能已自动取消）。
- 点击行 → `/orders/:id`；加载更多（分页）。
- 空状态：按 tab 文案（“还没有买到的订单”等）。

### 3.4 订单详情 `/orders/:id`

- 数据（并行）：`GET /orders/{id}`、`/handovers`、`/funds`、`/reviews`。
- 非参与者访问 404 → 空状态。
- 布局自上而下：

**① 头部**：订单号 + 订单类型 + 阶段步骤条（AntD Steps）：
- 出售：待响应 → 待交接 → 待结算 → 完成；
- 租赁：约定确认 → 待交接 → 租出中 → 待归还 → 待结算 → 完成（首步“约定确认”= PENDING_RESPONSE）；
- 终态：已取消 / 已异常关闭（红色，附原因：`cancel_reason` / `abnormal_reason`）。
- `disputeFlag = true` → 头部横幅“存在争议，自动完成已暂停，处理后可继续”。

**② 商品快照**：图片（缩略 + 放大）、标题、品类、成色、属性摘要；租赁显示租期（`startDate`–`returnDueDate`、天数）。

**③ 面交安排**：面交点、面交时间；租赁归还安排（`returnMeetingPlace`/`returnMeetingTime`，未预约显示“未预约，可发起归还预约”）。

**④ 金额与款项**：金额构成（出售同试算明细；租赁展示约定总租金（N 天）/ 押金 / 服务费，来自 `snapshot.agreement`）+ 款项区（07 §3.2 交互，含声明/确认/异议按钮）。租赁 PENDING_RESPONSE 期间无款项行（确认后才生成），展示约定条件卡（租期、起租、应还、两段应付、说明）+ 待确认状态横幅（文案见 §3.2）。

**⑤ 动作区**（按 `stage` + 身份 + `allowedActions` 渲染，按钮语义）：

| 条件 | 动作 |
|---|---|
| `PENDING_RESPONSE` 且我是物主 | 接受（出售“确认接单”/ 租赁“确认约定”，确认 Modal 附倒计时）/ 拒绝（`ReasonModal` 必填；租赁为“拒绝约定”） |
| `PENDING_RESPONSE` 且我是买方 | 撤回（租赁“撤回约定”/ 出售“撤单”，确认 Modal） |
| `AWAITING_HANDOVER` 且我是物主 | 填写交接单 → `/orders/:id/handover/SALE` 或 `/RENT_OUT` |
| 交接单已提交待我确认（我是非提交方） | 确认交接单 → 进入交接单页（07，页内 confirm） |
| `RENTING`/`AWAITING_RETURN` 且可预约归还 | 发起归还预约（变更 RETURN_SCHEDULE 表单，见 ⑥） |
| 非终态且任一参与方 | 发起变更（按阶段可选类型，见 ⑥）/ 联系对方（ORDER 会话）/ 举报/发起纠纷（NewCaseModal，DISPUTE） |
| `COMPLETED` | 评价区（见 ⑧） |

**⑥ 变更协商区**：

- 已有变更列表：类型（取消订单/改面交时间/归还安排/款项调整）、提议摘要（proposal 按类型渲染：CANCEL → reason；RESCHEDULE → 新面交点+时间；RETURN_SCHEDULE → 归还日期+面交信息；AMOUNT_ADJUST → 款项类型+金额+付收双方+结算方式）、状态标签（待对方确认/已接受/已拒绝/已撤回）、响应备注、时间。
- PENDING 行动作：我是对方 → 接受（确认 Modal）/ 拒绝（原因必填）；我是提议人 → 撤回（确认 Modal）。
- “发起变更”按钮 → Modal 表单（类型选择按阶段约束，前端限制可选项，后端仍校验）：

| changeType | 允许阶段 | 表单 |
|---|---|---|
| `CANCEL` | 待交接/租出中/待归还（且无已确认交接单、无款项声明/确认、无未决争议，否则后端 `ORDER_STATE_CONFLICT`） | 原因（必填） |
| `RESCHEDULE` | 待交接 | 新面交点（选择）+ 新面交时间 |
| `RETURN_SCHEDULE` | 租出中/待归还 | 归还日期 + 归还面交点 + 归还时间 + 备注（可选） |
| `AMOUNT_ADJUST` | 接单后任一非终态 | 款项类型（调整/服务费/退押金）、金额（元）、付款方/收款方（从订单双方选择；`SERVICE_FEE` 收款方固定平台）、结算方式、备注；`DEPOSIT_OFFSET` 时选择抵扣的押金款项 |

- 同类型已有 PENDING 时该类型不可再提（`CONFLICT` → toast“已有同类变更待处理”）。
- 接受/拒绝/撤回后刷新详情与列表。

**⑦ 交接区**：交接单列表（类型、版本 revision、状态、提交人、双方确认状态、时间）→ 点击行进入交接单页（07）。无交接单时按阶段显示引导（如“等待物主填写交接单”）。

**⑧ 评价区**：
- `COMPLETED`：
  - 我未评价 → “写评价”（Modal：分数 1–5（Rate 组件，必填）+ 内容 ≤200 可选）→ `POST /orders/{id}/reviews` → 刷新评价区 + 物主评价聚合（`invalidate ['users', 'reviews']` 相关）；
  - 我已评价 → 展示我的评价（分数 + 内容）+ “对方未评价”或对方评价内容；
- 非 `COMPLETED`：禁用 + 提示“订单完成后可评价”。
- 每人每单一次：重复提交被唯一约束拒绝 → toast + 刷新。

**⑨ 时间线**：`timeline[]` 事件流（AntD Timeline）：事件类型 → 文案映射（下单/接单/拒绝/撤回/取消/超时/交接提交/交接确认/交接修订/变更提议/变更结果/款项声明/款项确认/款项异议/争议开启/争议解决/完成/异常关闭）、操作人（我/对方/系统）、时间。倒序展示（最近在上）。

- **动作后刷新纪律**：任何动作（accept/reject/withdraw/changes/handover/fund/review）成功或收到 `ORDER_STATE_CONFLICT` 后：重取订单详情 + handovers + funds + 列表缓存；页面不缓存推断出的阶段。
- `ORDER_RESPONSE_EXPIRED`：toast“响应已超时，订单已自动取消”+ 刷新。

### 3.5 管理端订单监控 `/admin/orders`

- 筛选栏：`stage`、`orderType`、争议（checkbox → `dispute=true`）、买方/物主（用户搜索选择）、创建时间区间（`createdFrom`/`createdTo`）。
- 表格列：订单号、类型、阶段、买方、物主、商品标题、金额、争议标记、创建时间、更新时间、操作（详情）。
- 默认按创建时间倒序；服务端分页。

### 3.6 管理端订单详情 `/admin/orders/:id`

- 学生端详情全部区块 + 扩展：
  1. 事件流（详情接口返回最近 50 条，倒序展示）；
  2. 交接单：各 kind 全部修订（含 SUPERSEDED）+ 附件预览（照片/视频鉴权 blob）+ 确认方名单；
  3. 款项确认明细：每笔款项的声明/确认行（人、时间、note）；
  4. 变更历史（全部状态）；
  5. 关联案件：`caseIds` → 链接 `/admin/cases/:id`。
- 租赁订单：“商品与金额”卡按 `snapshot.agreement` 展示约定总租金（N 天）/ 押金 / 服务费 / 订单总额 + 开始/应还日期；`PENDING_RESPONSE` 显示 `responseDeadlineAt`（待确认约定）；“商品与金额”卡内会话链接：协商会话（来源商品会话 → `/admin/conversations/{sourceConversationId}`，含租赁约定记录区块）与订单会话（物主确认后生成 → `/admin/conversations/{orderConversationId}`）。
- 异常关单（任一非终态可见）：Modal 表单：

| 字段 | 规则 |
|---|---|
| `reason` | 必填（处置理由） |
| `itemWhereabouts` | 必填（物品去向：已归还/在物主处/在承租方处/遗失/其他说明） |
| `itemAvailability` | 选择：AVAILABLE 重新上架 / OFF_SHELF 保持下架（默认） |
| `fundSummary` | 必填（双方资金情况说明） |
| `caseIds[]` | 可选，多选关联案件 |

- 确认文案：“将释放商品占用并关闭订单；不改变任何未结款项的确认状态，不视为替任何一方确认到账或承认责任。”
- 成功后刷新详情与列表；订单进入 `ABNORMAL_CLOSED` 终态。

## 4. 验收点

- 试算金额与订单金额一致；`expectedTotals` 变化（商品改价/占用）时 `QUOTE_CHANGED` 触发重新确认，旧确认不生效。
- 重复点击下单只产生一笔订单（同 `idempotencyKey`）；同 key 不同内容提示重开。
- 并发下单：一单成功、另一单 `ITEM_OCCUPIED`，失败方页面可刷新恢复；成功方订单详情正确。
- 倒计时纯展示：超时后以接口为准（自动取消可见 `CANCELLED` + 原因“超时”）。
- 物主 30 分钟响应窗口内接受/拒绝正确流转；拒绝必须填原因，买方可见。
- 租赁约定：提交后商品不锁定（商品详情/列表仍 AVAILABLE）、无款项行、会话内约定卡与订单列表同步出现；物主确认后商品变 OCCUPIED、款项区出现约定款项（RENT/DEPOSIT/SERVICE_FEE）、订单会话建立；拒绝/撤回/超时后商品恢复可交易、无残留占用。
- 约定待确认期间订单详情展示“等待物主确认约定，商品尚未锁定”（租客）/“等待你确认该租赁约定”（物主）与截止时间；超时自动取消可见 `CANCELLED` + 原因“超时”。
- 变更协商：同类型仅一个 PENDING；阶段不符被拒并提示；`AMOUNT_ADJUST` 接受后款项区出现新款项并可声明/确认。
- 争议（`dispute_flag`）期间订单不自动完成：时间线可见“争议开启”，解决后恢复。
- 完成订单可互评、每人一次、只能评对方；评价后对方评价页聚合更新。
- 管理端异常关单字段齐全、终态不可再操作；物品去向与资金说明在详情可查。
- 任一动作后页面状态与接口一致（不出现前端推断的中间状态）。
