# 校循环 AI 前端 · 09 求租模块

阶段 F。覆盖范围：学生端求租墙、发布/编辑求租、我的求租、求租详情、匹配页（规则候选 + AI 重排入口）；管理端求租审核。

边界：候选不锁定物品（候选随时可能失效，发送约定时由后端重新校验）；点击候选、发起咨询不改变需求状态；由需求创建的订单在 `sourceDemandId` 留痕，完成后引导确认解决。

## 1. 页面与路由

| 路由 | 端 | 登录要求 | 说明 |
|---|---|---:|---|
| `/demands` | 学生 | 是 | 求租墙（仅 ACTIVE） |
| `/demands/new` | 学生 | 是 | 发布求租 |
| `/demands/:id` | 学生 | 是 | 求租详情（本人可编辑） |
| `/demands/:id/matches` | 学生 | 是 | 匹配页（仅本人需求） |
| `/my/demands` | 学生 | 是 | 我的求租（状态 Tab） |
| `/admin/demands` | 管理 | 后台 | 求租审核（列表 + Drawer 详情） |

## 2. 接口使用

学生端：

| 接口 | 使用位置 |
|---|---|
| `GET /api/v1/demands?categoryId&keyword&page&size` | 求租墙、首页预览（03，size=4） |
| `POST /api/v1/demands` | 发布（`submit` 控制草稿/审核） |
| `GET /api/v1/demands/mine?status` | 我的求租 |
| `GET /api/v1/demands/{id}` | 详情、编辑回填 |
| `PATCH /api/v1/demands/{id}` | 编辑 |
| `POST /api/v1/demands/{id}/submit` | 草稿提交审核 |
| `POST /api/v1/demands/{id}/close` | 关闭 / 解决 |
| `GET /api/v1/demands/{id}/matches` | 匹配页规则候选 |
| `POST /api/v1/demands/{id}/contact` | 求租墙「联系」/详情页「联系 TA」（任何认证用户可直接沟通，或选带商品建立会话） |
| `GET /api/v1/demands/{id}/contacts` | 详情页“联系你的人”（发布者） |
| `POST /api/v1/ai/tasks`（DEMAND_MATCHING） | AI 重排（12 §3.4） |
| `GET /api/v1/categories` / `GET /api/v1/meeting-places` | 表单数据源 |
| `POST /api/v1/conversations`（kind=ITEM） | 候选卡片“咨询” |

管理端：

| 接口 | 使用位置 |
|---|---|
| `GET /api/v1/admin/demands?status&page&size` | 审核列表 |
| `GET /api/v1/admin/demands/{id}` | Drawer 审核详情（不限状态） |
| `POST /api/v1/admin/demands/{id}/approve` | 通过 |
| `POST /api/v1/admin/demands/{id}/reject` | 驳回（原因必填） |
| `POST /api/v1/admin/demands/{id}/close` | 后台关闭（原因必填） |
| `GET /api/v1/demands/{id}/matches` | Drawer 内候选预览（只读） |
| `GET /api/v1/demands/{id}/contacts` | Drawer 内“联系人回应”列表（只读） |

## 3. 页面设计

### 3.1 求租墙 `/demands`

- 筛选栏：品类（`GET /categories`）、关键字（title/purpose）。
- 卡片列表（宽屏 2 列、窄屏 1 列）+ 加载更多：
  - 标题、品类标签、起止日期（`startDate`–`returnDate`）、最高日租（“≤ ¥x/天”）、关键属性摘要（`requiredAttrs` 前两项“label: value”，超出“+n”）、发布者昵称、发布时间。
- 点击 → `/demands/:id`；顶部“发布求租”按钮 → `/demands/new`。
- 卡片右下角「联系」（自己发布的不显示）：未认证 → 提示并跳 `/verification`；已认证 → 打开联系抽屉（3.6）。
- 仅展示 ACTIVE 且未过期（后端过滤）；空状态“暂无生效中的求租需求”+ 发布入口。

### 3.2 发布 `/demands/new`（编辑在详情页）

- 表单（单页分区，窄屏单列）：

| 字段 | 控件 | 规则 |
|---|---|---|
| `title` | Input | 必填，≤80 |
| `purpose` | TextArea | 可选，≤500（用途说明，如“秋招面试 2 天”） |
| `categoryId` | Select | 必填；切换后重载 `requiredAttrs` 区块 |
| `startDate` | 日期 | 必填，≥ 今天 |
| `returnDate` | 日期 | 必填，> `startDate` |
| `maxDailyRentCents` | 金额（元） | 必填，>0 |
| `depositBudgetCents` | 金额（元） | 可选，≥0（押金预算，软条件） |
| `requiredAttrs` | 按品类 schema 动态渲染（text→Input，select→Select） | key 必须来自品类 `attributeSchema`；未填项不参与匹配要求 |
| `meetingPlaceId` | Select（`GET /meeting-places`） | 可选（面交点偏好，软条件） |

- 操作栏：保存草稿（`submit=false`）/ 提交审核（`submit=true`）。
- 错误分支：`VERIFICATION_REQUIRED` → 认证入口；限流 DEMAND_CREATE（默认 0=不限，`RATE_LIMITED`）；`VALIDATION_ERROR`（日期、属性 key）字段定位。
- 成功后 → `/my/demands`（toast 当前状态）。

### 3.3 我的求租 `/my/demands`

- Tab：全部 / 草稿 `draft` / 待审核 `pending` / 生效中 `active` / 已解决 `resolved` / 已关闭 `closed` / 已过期 `expired`（`GET /demands/mine?status`）。
- 行：标题、状态标签、日期、最高日租、到期时间（ACTIVE 显示“{expiresAt} 过期”）、`reviewReason`（REJECTED 退回草稿时红色展示）；
- 行操作（按状态）：
  - 编辑（DRAFT / ACTIVE）→ 详情页编辑模式；编辑 ACTIVE 前提示“修改后需重新审核，生效中状态暂时挂起”；
  - 提交审核（DRAFT，含驳回退回）→ `POST /{id}/submit`（清空 `reviewReason`）；
  - 查看匹配（ACTIVE）→ `/demands/:id/matches`；
  - 关闭（PENDING / ACTIVE）→ 确认 Modal 两选项：“已满足（标记为已解决）”→ `close {resolved: true}`；“未满足（关闭）”→ `close {resolved: false}`。
- 过期（EXPIRED）行只读（后端定时任务处理并通知发布者）。

### 3.4 求租详情 `/demands/:id`

- 内容：标题、状态标签、用途（`purpose`）、品类、起止日期、最高日租、押金预算、关键属性（`requiredAttrs` 全量 label: value）、面交点（`meetingPlace`，如有）、有效期（`expiresAt`：“剩余 X 天”）、发布者卡片（`UserCard`）、发布时间。
- 本人需求：
  - 编辑（DRAFT/ACTIVE）：切换为表单（同 3.2 回填）→ `PATCH`；
  - 提交审核（DRAFT）；
  - 关闭（PENDING/ACTIVE，同 3.3）；
  - “查看匹配” → `/demands/:id/matches`；
  - 被驳回：顶部红色横幅 `reviewReason`。
- 他人需求（需求 ACTIVE 时）：只读 + 顶部「联系 TA」（任何认证用户可联系，见 3.6）；底部“去商品市场找更多”→ `/items`。
- 本人需求：新增“联系你的人”卡片（`GET /demands/{id}/contacts`）：联系人昵称/头像、商品标题与日租（未选商品显示“未选商品（先沟通）”）、联系时间、状态（已联系/已成交/已结束）、进入会话；需求结束后仍可回溯。
- 404：空状态。

### 3.5 匹配页 `/demands/:id/matches`

- 权限：仅本人需求（其余 403/404 提示）。
- 数据：`GET /demands/{id}/matches`（规则候选，硬条件已过滤）。
- 候选卡片列表：
  - 商品首图、标题、日租（¥x/天）、押金（¥y，0 显示“无押金”）；
  - `matchReasons`（绿色“✓”列表）；
  - `unmet`（黄色“!”列表，文案如“押金 10 元高于预算 8 元（仅提示，不拦截）”）；
  - 操作：查看商品 → `/items/:id`；联系协商（`POST /conversations {kind: ITEM, itemId}`（幂等）→ `/conversations/:id?demand={demandId}`，会话内“发起交易约定”时携带 `sourceDemandId`，见 05 §3.2）。
- AI 智能匹配（12 §3.4）：
  - “AI 智能匹配”按钮（候选非空时可用）→ 创建 `DEMAND_MATCHING` 任务（`input.demandId`）→ `AiTaskPanel` 轮询；
  - 成功：按 AI `score` 降序重排当前候选集（仅候选集内重排，AI 不生成新候选），每张卡片显示 AI 分数与 `reason`；
  - 失败/未配置/超限：保留规则排序 + toast 说明（“AI 匹配不可用，已展示规则匹配结果”），不阻塞咨询与约定。
- 空候选：`EmptyState`“暂无满足全部硬性条件的商品”+ 说明（品类需开启出租、商品需可交易、日租/租期/属性需满足）+ “去调整需求”按钮（详情页编辑）。
- 候选时效提示条：“候选实时变化，发送约定时以商品当前状态为准。”

### 3.6 联系抽屉（求租墙 / 详情页共用）

- 权限：任何认证用户（自己发布的需求不显示入口）。
- 数据：`GET /items/mine`（可选商品，不做品类限制；仅 `forRent`、`reviewStatus=APPROVED`、`availability=AVAILABLE` 可带）。
- 表单：商品 Select（选填，标题 + 日租 + 品类）、招呼语（选填，≤500，写入会话首条消息）。
- 无可用商品时：提示“可以先联系沟通；达成交易前再准备商品”，仍可提交联系（不阻塞）。
- 提交：`POST /demands/{id}/contact {itemId?, message?}`：
  - 不带商品 → 建立 `DEMAND` 求租沟通会话，跳 `/conversations/:id`；
  - 带商品 → 建立 `ITEM` 商品会话；
  - 已存在联系记录返回原会话（不重复创建）；原记录未带商品时再带商品会升级为商品会话（原沟通会话收到系统消息，求租者收到“对方选择了商品”通知）。
- 错误：`VERIFICATION_REQUIRED` → 认证入口；`DEMAND_NOT_ACTIVE` → “该求租已结束”；`ITEM_OCCUPIED`/`ITEM_NOT_AVAILABLE` → 刷新在租商品列表。

### 3.7 管理端求租审核 `/admin/demands`

- 筛选栏：`status`（默认 `PENDING`，可选 DRAFT/PENDING/ACTIVE/RESOLVED/CLOSED/EXPIRED）。
- 表格列：标题、品类、发布者、日期区间、最高日租、状态、驳回原因（摘要）、提交时间、操作（详情/通过/驳回/关闭）。
- 行操作：
  - 通过（PENDING）：确认 Modal → `approve`（成功后学生端变为 ACTIVE，通知发布者）；
  - 驳回（PENDING）：`ReasonModal` 必填 → `reject`（退回学生草稿，`reviewReason` 落库，学生端我的求租可见）；
  - 关闭（PENDING/ACTIVE）：`ReasonModal` 必填 → `close`（违规/重复等后台关闭）。
- 详情 Drawer（点击标题/“详情”）：
  - 需求全量字段（purpose、requiredAttrs、面交点、押金预算、有效期）；
  - 发布者信息（用户入口 `/admin/users/:id`）；
  - 匹配候选预览：`GET /demands/{id}/matches` 只读列表（标题、日租、matchReasons 摘要），用于审核参考；
  - 联系人回应：`GET /demands/{id}/contacts` 只读列表（联系人、商品或“未选商品（先沟通）”、状态、时间、会话入口 `/admin/conversations/:id`）；
  - 审核信息：`reviewReason`、审核人/时间。
- 操作成功后刷新列表 + Drawer。

## 4. 验收点

- 求租墙仅 ACTIVE 且未过期；过期需求由后端定时任务移除并通知发布者（学生端通知可见、列表消失）。
- 发布校验：日期区间合法、属性 key 属于品类 schema（限流 DEMAND_CREATE 默认 0=不限）；草稿可反复编辑后提交。
- 规则候选全部满足硬性条件（出租启用、可交易、日租 ≤ 预算、租期在 min/max 内、requiredAttrs 逐项满足）；缺失属性不进入候选；无匹配时明确空态，不放宽条件。
- 软条件（押金超预算、面交点不一致）只出现在 `unmet` 提示，不拦截。
- AI 重排只在规则候选集内；AI 失败/未配置时无感降级为规则排序。
- 任何认证用户在求租墙/详情点「联系」→ 可直接沟通或带商品 → 会话建立、求租者收到通知；重复点击返回原会话。
- 非本人商品、不可租商品、非 ACTIVE 需求、自己的需求 → 明确报错；未认证先提示认证。
- 由候选进入会话发送约定携带 `sourceDemandId`；反向联系建立的会话在头部显示“来自求租”，需求结束后显示结束横幅并禁用发起约定（仍可聊天）。
- 任一来源求租的订单完成 → 需求 RESOLVED，其他联系人会话中的订单自动取消并收到通知；发布者详情页“联系你的人”显示已成交/已结束。
- 编辑 ACTIVE 需求回到 PENDING 并有提示；驳回需求修改后可重新提交（`reviewReason` 清空）。
- 管理端通过/驳回/关闭即时反映学生端；驳回原因必填且学生端可见。
