# 校循环 AI 前端 · 08 治理模块（举报、案件、处罚、申诉）

阶段 E。覆盖范围：学生端举报/纠纷发起（公共弹窗）、我的案件、案件详情、我的处罚、申诉提交；管理端案件处理（处理/处罚）、处罚管理（提前解除）、申诉复核。

边界：平台只做事实还原与留痕，不裁定赔偿金额；学生端不展示后台内部处置过程（仅展示处理结论 `result`）；能力限制（禁发/禁新单/暂停）由后端裁决，前端按 `activeSanctions` 与错误码展示提示。

## 1. 页面与路由

| 路由 | 端 | 登录要求 | 说明 |
|---|---|---:|---|
| （`NewCaseModal` 公共弹窗，无独立路由） | 学生 | 是 | 举报/纠纷发起 |
| `/cases` | 学生 | 是 | 我的案件 |
| `/cases/:id` | 学生 | 是 | 案件详情 |
| `/sanctions` | 学生 | 是 | 我的处罚 + 申诉 |
| `/admin/cases` | 管理 | 后台 | 案件列表 |
| `/admin/cases/:id` | 管理 | 后台 | 案件详情（处理/处罚） |
| `/admin/sanctions` | 管理 | 后台 | 处罚管理 |
| `/admin/appeals` | 管理 | 后台 | 申诉复核 |

`NewCaseModal`（00 §9 公共组件）入口与预填：

| 入口 | 预填 |
|---|---|
| 商品详情“举报”（04） | `kind=CONTENT_REPORT, targetType=ITEM, targetId` |
| 求租详情“举报”（09） | `kind=CONTENT_REPORT, targetType=DEMAND, targetId` |
| 会话消息“举报此消息”（05 消息行） | `kind=CONTENT_REPORT, targetType=MESSAGE, targetId` |
| 物主卡片 / 用户评价页“举报用户”（04/10） | `kind=CONTENT_REPORT, targetType=USER, targetId` |
| 订单详情“发起纠纷”（06） | `kind=DISPUTE, targetType=ORDER, targetId` |

## 2. 接口使用

学生端：

| 接口 | 使用位置 |
|---|---|
| `POST /api/v1/cases` | NewCaseModal 提交 |
| `GET /api/v1/cases/mine?tab&page&size` | 我的案件（`tab=REPORTED` 我发起 / `INVOLVED` 涉及我） |
| `GET /api/v1/cases/{id}` | 案件详情 |
| `GET /api/v1/sanctions/me` | 我的处罚页、首页横幅（03） |
| `POST /api/v1/sanctions/{id}/appeals` | 申诉提交 |
| `POST /api/v1/files`（purpose=evidence） | 举报/申诉证据上传 |

管理端：

| 接口 | 使用位置 |
|---|---|
| `GET /api/v1/admin/cases?kind&status&reasonType&page&size` | 案件列表 |
| `GET /api/v1/admin/cases/{id}` | 案件详情（证据查看记审计） |
| `POST /api/v1/admin/cases/{id}/process` | 处理 |
| `POST /api/v1/admin/cases/{id}/sanction` | 处罚 |
| `GET /api/v1/admin/sanctions?status&userId&page&size` | 处罚列表 |
| `POST /api/v1/admin/sanctions/{id}/lift` | 提前解除 |
| `GET /api/v1/admin/appeals?status&page&size` | 申诉列表 |
| `POST /api/v1/admin/appeals/{id}/review` | 复核 |
| `GET /api/v1/files/{id}/content` | 证据预览 |

## 3. 页面设计

### 3.1 NewCaseModal（学生端公共弹窗）

- 预填项只读展示：目标类型文案 + 目标摘要（商品标题 / 订单号 / 消息文本 / 用户昵称 / 求租标题，由入口页当前数据提供，不额外请求）。
- 表单：

| 字段 | 控件 | 规则 |
|---|---|---|
| `reasonType` | Select | 必填；违禁品 / 低价引流 / 诱导站外 / 刷屏 / 与描述不符 / 爽约 / 物品损坏 / 涉诈 / 隐私泄露 / 其他 |
| `description` | TextArea | 可选，≤500 |
| `evidenceFileIds` | `FileUpload` purpose=`evidence` | 可选，多文件（图/视频/PDF，单文件 ≤50MB） |

- 提交：`POST /cases` → 成功“案件已提交，等待平台处理”→ 关闭弹窗 + 按钮“查看我的案件”（`/cases`）。
- 错误分支：限流 CASE_CREATE（默认 0=不限，`RATE_LIMITED` → toast，保留草稿）；`VERIFICATION_REQUIRED` → 认证入口；DISPUTE 发起人不满足条件（非订单参与者）→ 403/`VALIDATION_ERROR` 提示。
- SUSPENDED 用户仍可发起（履约与申诉能力保留）；DISABLED 不可（后端 403，统一错误提示）。

### 3.2 我的案件 `/cases`

- Tab：我发起的（`REPORTED`）/ 涉及我的（`INVOLVED`）。
- 行：类型标签（内容举报 / 履约纠纷）、`reasonType` 文案、状态标签（OPEN 待处理 / PROCESSING 处理中 / RESOLVED 已处理 / DISMISSED 已驳回）、目标展示（按 `targetType`：ITEM/DEMAND → “商品/求租 #{targetId}”（列表数据不含标题，详情内解析）、ORDER → 订单号、USER → 用户（详情内显示昵称）、MESSAGE → “聊天消息”）、发起时间。
- 点击 → `/cases/:id`；分页加载更多；空状态“没有相关案件”。

### 3.3 案件详情 `/cases/:id`

- 权限：发起人、被举报人、订单参与者（其余 404 空状态）。
- 内容自上而下：
  1. 头部：类型 + 状态标签 + 发起时间；
  2. 理由（`reasonType` 文案）+ 描述（`description`）；
  3. 参与方：举报人昵称、被举报人昵称（`targetUser`）；
  4. 关联订单（DISPUTE）：订单号 + 阶段标签 → `/orders/{id}`；订单争议标记期间横幅“订单存在争议标记，自动完成已暂停”；
  5. 证据：文件列表（`FileImage`/`FileVideo`；PDF 显示“下载”按钮，blob 下载命名 `case-{id}-{n}`）；
  6. 处理结论：`RESOLVED` → `result` 文案 + 处理时间；`DISMISSED` → “案件已驳回” + `result`（如有）；`OPEN`/`PROCESSING` → “等待平台处理”。
- 底部入口（被处罚视角）：“对本次处理有异议？”→ `/sanctions`（申诉在处罚页发起）。
- 学生端不展示后台操作人、内部备注与 AI 建议。

### 3.4 我的处罚 `/sanctions`

- 数据：`GET /sanctions/me`。
- 顶部说明条：“处罚到期或解除后能力自动恢复；每笔处罚仅限一次申诉（72 小时窗口）。”
- 生效处罚（`active[]`，每卡片）：
  - 级别（L1–L4 标签）+ 类型文案：限制发布 / 商品下架 / 限制新订单 / 账号暂停；
  - 原因 `reason`、生效时间 → 到期时间（“剩余 X 天”；`expiresAt` 为空 → “至人工解除”）；
  - 申诉按钮：
    - 窗口内（`effectiveAt + 72h`，本地计算展示；最终裁决在后端）→ 申诉 Modal：
      - 理由 `content`：必填 TextArea ≤1000；
      - 证据 `evidenceFileIds`：`FileUpload` purpose=`evidence`，可选多文件；
      - 提交 → `POST /sanctions/{id}/appeals` → 成功“申诉已提交，复核目标时间 {reviewDueAt}（48 小时）”。
    - 超窗 → 禁用 + “申诉窗口已关闭（72 小时）”；
    - 已申诉（唯一约束冲突 `CONFLICT`）→ 显示“已申诉，等待复核”；
    - `APPEAL_WINDOW_CLOSED` → 与禁用态一致并刷新列表。
- 近期处罚（`recent[]`，30 天内非生效）：只读列表（级别、类型、原因、状态 EXPIRED 已到期 / LIFTED 已解除、时间区间）。
- 空状态：“当前没有处罚记录”。

### 3.5 管理端案件列表 `/admin/cases`

- 筛选栏：`kind`（全部/内容举报/履约纠纷）、`status`（全部/OPEN/PROCESSING/RESOLVED/DISMISSED）、`reasonType`。
- 表格列：ID、类型、理由、举报人、被举报人、状态、证据数、发起时间、操作（详情）。
- 服务端分页，默认发起时间倒序；工作台“开放案件”卡片跳转携带 `status=OPEN`。

### 3.6 管理端案件详情 `/admin/cases/:id`

- 学生端区块（含证据预览）+ 扩展：
  1. 目标快照：按 `ref_type` 解析（ITEM → 商品摘要 + `/admin/items/{targetId}` 入口；DEMAND → 求租摘要；ORDER → 订单号 + `/admin/orders/{targetId}` 入口；MESSAGE → “聊天消息” + “去会话监管查看”（`/admin/conversations`）；USER → 用户摘要 + `/admin/users/{targetUser.id}` 入口）；
  2. 关联处罚：本案产生的 sanction 列表（级别、类型、期限、状态）；
  3. 关联申诉：appeal 摘要（内容、状态、复核目标时间）；
  4. AI 内容审核建议（12 §3.6）：目标为 ITEM/DEMAND/MESSAGE 时，“AI 内容检查”按钮 + 结果区块（风险类型、命中、建议、置信度），与处理区物理分离。
- 处理区（非终态可见）：
  - “标记处理中”：`POST /process {status: PROCESSING}`（result 可空）；
  - 结案：选择结果（RESOLVED 处理成立 / DISMISSED 驳回）+ `result` 说明（必填）→ `POST /process`；确认文案“结案将重算订单争议标记并通知相关用户”。
- 处罚区（`OPEN`/`PROCESSING` 可见；对象为案件被举报人/相关用户，页面显示用户名）：

| 字段 | 控件 | 规则 |
|---|---|---|
| `level` | Select | 必填；L1 提醒整改 / L2 下架限权 / L3 限制交易 / L4 暂停清退（选项旁附适用情形说明） |
| `sanctionTypes` | MultiSelect | 按 level 可选集合：L1 可空（仅留痕）；L2 → 商品下架、限制发布；L3 → 限制新订单、限制发布、商品下架；L4 → 账号暂停（+ 其他可选） |
| `durationDays` | 数字 | L2：1–3；L3：7；L4：不填（至人工撤销）；L1：不填 |
| `reason` | TextArea | 必填 |

- 提交：`POST /sanction` → 成功提示（效果说明：批量下架生效 / 限制即时生效 / 账号暂停）→ 刷新详情与处罚列表。
- 操作后刷新案件详情、处罚列表、申诉列表缓存。

### 3.7 处罚管理 `/admin/sanctions`

- 筛选栏：`status`（全部/ACTIVE/EXPIRED/LIFTED）、用户（搜索选择 → `userId`）。
- 表格列：级别、类型、用户、原因、生效时间、到期时间（空 → “至人工解除”）、状态、来源案件（链接）、操作。
- 行操作（仅 ACTIVE）：“提前解除”→ `ReasonModal`（原因必填）→ `POST /lift` → 刷新；提示“解除后账号状态将重算（如暂停恢复）”。

### 3.8 申诉复核 `/admin/appeals`

- 筛选栏：`status`（全部/PENDING/REVIEWED）。
- 表格列：用户、处罚（级别 + 类型 + 原因摘要）、申诉内容（摘要）、提交时间、复核目标时间 `reviewDueAt`（`overdue = true` → 红色“超目标时限”标签）、状态、操作。
- 行展开/详情区：原处罚理由全文 + 申诉理由全文 + 证据预览（鉴权 blob，`EvidenceList`）；申诉人列链接 `/admin/users/{userId}`。
- 复核 Modal：

| 字段 | 控件 | 规则 |
|---|---|---|
| `result` | Select | 必填；UPHOLDED 维持 / REDUCED 减轻 / REVERSED 撤销 |
| `note` | TextArea | 必填（复核说明） |
| `reduced`（仅 REDUCED） | 子表单 | `level`（可空）、`sanctionTypes`（可空 multi）、`durationDays`（可空）——留空项保持原值 |

- 提交：`POST /appeals/{id}/review` → 成功提示（REVERSED → “处罚已解除，账号状态已重算”）→ 刷新列表与处罚列表。

## 4. 验收点

- 受限用户（PUBLISH_BAN / NEW_ORDER_BAN / SUSPENDED）对应入口被拦截并展示限制说明与到期时间；履约（接单/交接/款项/归还）入口不受影响。
- 举报/纠纷五类入口预填正确；DISPUTE 必须关联订单且发起人为参与者；证据上传后列表/详情可见。
- 案件状态流转（OPEN → PROCESSING → RESOLVED/DISMISSED）在管理端操作后学生端重取可见结论；学生端看不到后台操作人与内部备注。
- 处罚：级别与类型组合符合能力矩阵（L2 1–3 天、L3 7 天、L4 至人工撤销）；L4 后用户 `/me` 为 SUSPENDED（学生端横幅与受限表现正确）。
- 申诉：每笔处罚一次；窗口超期禁用且后端二次拦截；复核目标时间仅展示，超期标记不自动裁定。
- 复核三种结果：维持（不变）/ 减轻（处罚字段更新）/ 撤销（处罚 LIFTED + 账号状态恢复）；均通知申诉人（学生端通知中心可见）。
- 纠纷案件结案后订单 `dispute_flag` 重算：订单详情横幅消失、自动完成恢复（重取核对）。
- 提前解除处罚后对应能力立即恢复（发布/发送约定按钮重新可用）。
