# 校循环 AI 前端 · 06 订单模块（列表、详情、确认约定、变更协商）

阶段 C/D。覆盖范围：订单列表、订单详情（阶段步骤条、商品快照与金额、确认约定/拒绝/撤回、变更协商（取消/提前延期归还）、交接摘要、线下结算说明、评价入口、发起纠纷）；管理端订单监控（列表/详情/异常关单）。

边界：订单由商品会话任一参与者（物主或买方）发送交易约定创建（抽屉与约定卡在 [05](05-messaging.md) §3.2）；本模块只消费订单视图（`GET /orders/{id}` 含 `agreement` 快照与 `initiatorId`/`initiatedBy`）。交接单页（`/orders/:id/handover/:kind`）在 [07](07-handover.md)；评价提交在订单详情内完成（数据接口属 10），用户公开评价页在 10；聊天只留痕不改订单。款项全部线下处理，无逐笔款项接口与交互。

## 1. 页面与路由

| 路由 | 端 | 登录要求 | 说明 |
|---|---|---:|---|
| `/orders` | 学生 | 是 | 我的订单（四 tab） |
| `/orders/:id` | 学生 | 是 | 订单详情 |
| `/orders/:id/handover/:kind` | 学生 | 是 | 交接单页（07） |
| `/admin/orders` | 管理 | 后台 | 订单监控列表 |
| `/admin/orders/:id` | 管理 | 后台 | 订单监控详情 |

## 2. 接口使用

学生端：

| 接口 | 使用位置 |
|---|---|
| `GET /api/v1/orders?tab&stage&page&size` | 订单列表 |
| `GET /api/v1/orders/{id}` | 订单详情（含 `agreement` 约定快照、`allowedActions`、`changes`、`timeline`） |
| `POST /api/v1/orders/{id}/accept`（`{revision}`） | 详情动作区“确认约定”（买卖双方均可） |
| `POST /api/v1/orders/{id}/reject`（`{reason}`） | 详情动作区“拒绝约定”（买方） |
| `POST /api/v1/orders/{id}/withdraw` | 详情动作区“撤回约定”（物主） |
| `POST /api/v1/orders/changes`（`changeType: "CANCEL"` / `"RETURN_SCHEDULE"`） | 详情“申请取消” / “调整归还时间” |
| `POST /api/v1/orders/changes/{id}/accept` / `reject` / `withdraw` | 变更协商区 |
| `GET /api/v1/orders/{id}/handovers` | 详情交接摘要（07 负责页面） |
| `GET /api/v1/meeting-places` | 变更提议摘要的面交点名称解析 |
| `GET /api/v1/orders/{id}/reviews` / `POST /api/v1/orders/{id}/reviews` | 详情评价区 |
| `POST /api/v1/cases`（DISPUTE，targetType=ORDER） | 详情“发起纠纷”（08 的 NewCaseModal） |
| `GET /conversations/:id`（来源会话） | 详情“联系对方”：优先进入 `sourceConversationId`（商品/求租沟通会话）；仅历史订单无来源会话时才使用/创建 ORDER 会话 |

管理端：

| 接口 | 使用位置 |
|---|---|
| `GET /api/v1/admin/orders?stage&orderType&dispute&buyerId&ownerId&itemKeyword&from&to&page&size` | 监控列表 |
| `GET /api/v1/admin/orders/{id}` | 监控详情 |
| `POST /api/v1/admin/orders/{id}/abnormal-close` | 监控详情 |

## 3. 页面设计

### 3.1 订单列表 `/orders`

- Tab（`tab` 参数，支持 URL 携带）：我买到的 `bought` / 我卖出的 `sold` / 我租入的 `rented` / 我租出的 `rented_out`；附加 `stage` 下拉筛选。
- 行（卡片式列表）：订单号 `orderNo`、商品（首图 + 标题）、对方昵称、订单类型标签（出售/租赁）、阶段标签（`StatusTag`，含 `disputeFlag` → 红色“争议中”角标）、金额、更新时间。
- 待响应倒计时：`stage = PENDING_RESPONSE` 且当前用户为物主 → 行内倒计时“剩余 X 分 X 秒响应”（由 `responseDeadlineAt` 本地 1s 计时，纯展示；<5 分钟变红；归零后触发一次重取，以后端为准——后端可能已自动取消）。
- 点击行 → `/orders/:id`；加载更多（分页）。
- 空状态：按 tab 文案（“还没有买到的订单”等）。

### 3.2 订单详情 `/orders/:id`

- 数据（并行）：`GET /orders/{id}`、`/handovers`；`COMPLETED` 时另取 `/reviews`；面交点列表（变更摘要解析名称，缓存 10 分钟）。
- 非参与者访问 404 → 空状态。
- 布局自上而下：

**① 阶段步骤条**（AntD Steps，按订单类型）：
- 出售：下单 → 待交接 → 完成；
- 租赁：约定确认 → 待交接 → 租出中 → 待归还 → 待结算 → 完成（首步“约定确认”= PENDING_RESPONSE，阶段标签显示“待物主确认约定”；“待结算”为展示步骤，款项线下处理、后端无对应阶段，归还确认后直接完成）；
- `CANCELLED` → 警告横幅“订单已取消”；`ABNORMAL_CLOSED` → 错误横幅“订单已被后台异常关闭”（均替代步骤条）；
- `disputeFlag = true` → 头部红色“争议中”标签。

**①.5 下一步行动条**（阶段条下方，非终态常显）：按阶段、交接单与 `allowedActions` 计算唯一主操作，首屏可见：

| 阶段 | 我的处境 | 文案 | 主按钮 |
|---|---|---|---|
| PENDING_RESPONSE | 待我确认当前修订 | 下一步：确认对方发起的交易约定 | 确认约定（实心 primary + large + 图标） |
| PENDING_RESPONSE | 我已确认/等待对方 | 已确认当前修订，等待对方确认 / 等待对方确认交易约定 | 无 |
| AWAITING_HANDOVER | 未提交 | 下一步：完成面交后提交交接单 | 提交交接单 |
| AWAITING_HANDOVER | 对方已提交、我未确认 | 对方已提交交接单，等待你确认 | 确认交接单（跳交接单页 `?focus=confirm`） |
| AWAITING_HANDOVER | 我已提交 | 已提交交接单，等待对方确认 | 无 |
| RENTING | 未提交归还 | 下一步：归还时提交归还交接单；可调整归还时间 | 提交归还交接单（次要：调整归还时间） |
| RENTING / AWAITING_RETURN | 对方已提交归还单 | 对方已提交归还交接单，等待你确认 | 确认交接单（跳 `?focus=confirm`） |

- 判断输入仅用订单详情 `handovers`（kind/status/submittedBy）与 `allowedActions`，不新增后端接口。

**② 商品快照与金额**：
- 商品（首图 + 标题 + 品类，标题链接到商品详情）；来源求租（`sourceDemand` 非空时显示“来源求租：XXX”链接到 `/demands/:id`）；
- 金额：出售显示“最终价”；租赁显示“约定总租金（N 天）/ 押金（0 显示“无押金”）”；粗体行“面交时支付（租赁为租金+押金）”；
- 约定行：`约定第 {revision} 版 · 双方已确认/待双方确认 · 线下处理`（按 `agreement.locked`）；
- 安排：租赁的开始/应还日期、面交点/时间、归还面交点/时间（有则显示）、双方（买方/承租方 · 物主/出租方）、约定发起方（“我/对方（物主/买方）发起”，按 `initiatorId` 与 `initiatedBy`）。

**③ 动作区**（`stage` 非终态显示；按 `allowedActions` 渲染；主操作实心 `primary` + large + 图标，次要 `default`，破坏性（拒绝/取消/纠纷）`text` 且靠右）：

| 条件 | 动作 |
|---|---|
| PENDING_RESPONSE + `confirm`（买卖双方均可） | 确认约定（Popconfirm“双方确认同一修订后商品锁定，请按约定时间完成面交”）→ `accept {revision}`（取 `agreement.revision` 当前值） |
| PENDING_RESPONSE + `reject`（非发起方） | 拒绝约定（`ReasonModal` 必填；“拒绝后约定不成立，对方可修改条件重新发起”） |
| PENDING_RESPONSE + `withdraw`（发起方） | 撤回约定（Popconfirm；撤回后商品不锁定，可修改条件重新发起） |
| `requestReturnChange` | 调整归还时间（租赁 RENTING 双方可见，存在待确认变更时隐藏；Modal：新归还时间、归还地点（可输入可选的 AutoComplete，候选来自 `/meeting-places`）、租金调整、备注） |
| `proposeCancel` | 申请取消（Modal：原因必填；“取消需对方同意；已确认的交接/归还不受影响，商品占用将在取消后释放。”） |
| `submitHandover` + `AWAITING_HANDOVER` | 填写交接单 → `/orders/:id/handover/SALE` 或 `/RENT_OUT` |
| `RENTING`/`AWAITING_RETURN` | 填写归还交接单 → `/orders/:id/handover/RETURN` |
| 始终 | 联系对方（优先 `sourceConversationId`；无来源的历史订单才回退 `orderConversationId`/创建 ORDER 会话）/ 发起纠纷（NewCaseModal，DISPUTE） |

- PENDING_RESPONSE 横幅：“等待双方确认同一修订，商品尚未锁定”+ 超时时间（“届时自动取消；修改约定会清空双方确认”）。

**④ 变更协商区**（有变更时显示，倒序）：

- 每条：类型标签（当前仅“取消订单”）+ 状态标签（待对方确认/已接受/已拒绝/已撤回）+ 发起人 + 时间；提议摘要（CANCEL → 原因）。
- PENDING 行动作：我是对方 → 接受（Popconfirm）/ 拒绝（原因必填）；我是提议人 → 撤回（Popconfirm）。
- 同一订单已有 PENDING 变更时后端拒绝（`ORDER_STATE_CONFLICT` → toast“已有未处理的变更”）；待确认变更存在时隐藏 `submitHandover/requestReturnChange/proposeCancel`。
- 接受/拒绝/撤回后刷新详情与列表。

**⑤ 交接区**：交接单列表（类型标签 + 版本 + 状态 + 提交人 + 时间）→ 点击行进入交接单页（07）。无交接单时按阶段显示引导（“尚未提交交接单。”/“当前阶段暂无交接单。”）。

**⑥ 线下结算说明**：待双方确认阶段显示“双方确认并锁定后，款项在面交时线下处理，随交接单记录。”；其余非终态显示“金额与押金在面交/归还时线下处理，平台不经手；处理结果记录于交接单。”

**⑦ 评价区**（`COMPLETED`）：
- 我未评价 → “写评价”（Modal：分数 1–5（Rate，必填）+ 内容 ≤200 可选）→ `POST /orders/{id}/reviews` → 刷新评价区 + 物主评价聚合缓存；
- 我已评价 → 展示双方评价（评分 + 内容）；
- 重复提交被唯一约束拒绝（`CONFLICT`/`VALIDATION_ERROR`）→ toast“该订单你已评价过”+ 刷新。

**⑧ 时间线**：`timeline[]` 事件流（AntD Timeline，倒序）：事件类型按 `ORDER_EVENT_META` 映射文案（约定发送/修改/确认/锁定/拒绝/撤回/超时/交接提交/交接确认/变更提议/变更结果/争议开启/争议解决/完成/异常关闭等）、颜色（拒绝/争议红、确认/完成绿、其余蓝）、操作人（我/对方/系统）、时间。

- **动作后刷新纪律**：任何动作（confirm/reject/withdraw/changes/handover/review）成功或收到 `ORDER_STATE_CONFLICT` 后：重取订单详情 + 交接列表 + 评价与列表缓存；页面不缓存推断出的阶段。
- `ORDER_RESPONSE_EXPIRED`：toast“响应已超时，订单已自动取消”+ 刷新。
- `QUOTE_CHANGED`（确认/修改过期修订）：toast“约定已被修改，请刷新后按最新内容操作”+ 刷新。

### 3.3 管理端订单监控 `/admin/orders`

- 筛选栏：`stage`、`orderType`、争议（checkbox → `dispute=true`）、买方/物主（用户搜索选择）、创建时间区间（`createdFrom`/`createdTo`）。
- 表格列：订单号、类型、阶段、买方、物主、商品标题、金额、争议标记、创建时间、更新时间、操作（详情）。
- 默认按创建时间倒序；服务端分页。

### 3.4 管理端订单详情 `/admin/orders/:id`

- 学生端详情全部区块 + 扩展：
  1. 事件流（详情接口返回最近 50 条，倒序展示）；
  2. 交接单：各 kind 全部修订（含 SUPERSEDED）+ 附件预览（照片/视频鉴权 blob）+ 确认方名单；
  3. 变更历史（全部状态）；
  4. 关联案件：`caseIds` → 链接 `/admin/cases/:id`。
- 商品与金额卡：面交处理金额（出售=最终价；租赁=租金+押金）+ 押金（0 不显示）+ 开始/应还日期；`PENDING_RESPONSE` 显示 `responseDeadlineAt`（待确认约定）；会话链接：来源会话（商品/求租沟通会话 → `/admin/conversations/{sourceConversationId}`，含交易约定记录区块）；`orderConversationId` 仅历史订单兼容。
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

- 双方确认约定后，订单详情首屏可见“下一步”行动条与实心主按钮；对方提交交接单后，我在详情页直接看到“确认交接单”，点击进入交接单页并自动定位到底部确认操作栏（手机无需滚到页尾）。
- 待响应订单：发起方发送/修改即确认自己那一份，对方“确认约定”调用 `accept {revision}`；任一方修改约定后旧确认清空（`QUOTE_CHANGED` 分支可见提示）；双方确认同一修订后商品 OCCUPIED。
- 拒绝必须填原因（仅非发起方）；撤回仅发起方；两者均释放待确认态、商品不占用，拒绝/撤回后任一方可重新发起。
- 倒计时纯展示：超时后以接口为准（自动取消可见 `CANCELLED` + 原因“超时”）。
- 取消协商：CANCEL 类型；同一订单仅一个 PENDING；对方拒绝后订单状态不变；接受后订单 `CANCELLED`、占用释放。
- 归还变更：RETURN_SCHEDULE 仅 `RENTING` 租赁订单；新时间早于当前生效归还时间=提前（租金调整 ≤0），晚于=延期（≥0）；双方确认后更新订单生效归还时间/地点，原约定快照不变；存在待确认归还变更时不能提交归还交接。
- 订单详情的 `schedule.returnDueDate/returnMeetingTime/returnMeetingPlace` 使用生效归还时间；变更历史保留每次提议。
- 争议（`dispute_flag`）期间订单不自动完成：时间线可见“争议开启”，解决后恢复。
- 完成订单可互评、每人一次、只能评对方；评价后对方评价页聚合更新。
- 管理端异常关单字段齐全、终态不可再操作；物品去向与资金说明在详情可查。
- 任一动作后页面状态与接口一致（不出现前端推断的中间状态）。
