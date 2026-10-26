# 校循环 AI 前端 · 02 管理端工作台与账号管理模块

阶段 A。覆盖范围：管理端工作台 `/admin`、用户管理 `/admin/users`（列表/详情/角色/状态/恢复凭证）、校园认证审核 `/admin/verifications`（列表/详情/通过/驳回）。

边界：工作台只展示计数与入口，不承担处理动作（处理在各自详情页）；本模块不包含业务列表（商品/求租/订单/案件），它们在各自模块文档中。

## 1. 页面与路由

| 路由 | 页面 | 角色 |
|---|---|---|
| `/admin` | 工作台 | REVIEWER、ADMIN |
| `/admin/users` | 用户管理列表 | ADMIN |
| `/admin/users/:id` | 用户详情 | ADMIN |
| `/admin/verifications` | 认证审核列表 | REVIEWER、ADMIN |
| `/admin/verifications/:id` | 认证审核详情 | REVIEWER、ADMIN |

## 2. 接口使用

| 接口 | 使用位置 |
|---|---|
| `GET /api/v1/admin/overview` | 工作台 |
| `GET /api/v1/notices/current` | 工作台公告条 |
| `GET /api/v1/admin/users?keyword&authStatus&role&page&size` | 用户列表 |
| `POST /api/v1/admin/users` | 用户列表（创建） |
| `GET /api/v1/admin/users/{id}` | 用户详情 |
| `PUT /api/v1/admin/users/{id}/role` | 用户列表行操作、用户详情 |
| `POST /api/v1/admin/users/{id}/status` | 用户列表行操作、用户详情 |
| `POST /api/v1/admin/users/{id}/recovery` | 用户列表行操作、用户详情 |
| `GET /api/v1/admin/verifications?status&page&size` | 认证审核列表 |
| `GET /api/v1/files/{id}/content` | 认证详情证明图预览 |
| `POST /api/v1/admin/verifications/{id}/approve` | 列表行操作、详情页 |
| `POST /api/v1/admin/verifications/{id}/reject` | 列表行操作、详情页 |

## 3. 页面设计

### 3.1 工作台 `/admin`

- 首屏数据：`GET /admin/overview` + `GET /notices/current`（并行）。
- 公告条：当前公告标题（可展开全文 Modal）。
- 统计卡片（2 行 × 4 列，AntD Card + Statistic），每张卡片点击进入对应列表并携带默认筛选：

| 卡片 | 字段 | 跳转 |
|---|---|---|
| 待审认证 | `pendingVerifications` | `/admin/verifications`（默认 `status=PENDING`） |
| 待审商品 | `pendingItems` | `/admin/items`（默认 `reviewStatus=PENDING`） |
| 待审求租 | `pendingDemands` | `/admin/demands`（默认 `status=PENDING`） |
| 开放案件 | `openCases` | `/admin/cases`（默认 `status=OPEN`） |
| 待复核申诉 | `pendingAppeals` | `/admin/appeals`（默认 `status=PENDING`） |
| 超时待响应订单 | `overduePendingOrders` | `/admin/orders`（默认 `stage=PENDING_RESPONSE`） |
| 24h 新订单 | `newOrders24h` | `/admin/orders` |
| 有效商品 | `activeItems` | `/admin/items` |

- 计数为当前时刻快照；卡片加载失败仅该区块显示 `ErrorState`。
- 工作台不展示处理按钮；REVIEWER 与 ADMIN 看到同一组卡片（无权限的列表在跳转后由 403 兜底）。

### 3.2 用户管理 `/admin/users`（ADMIN）

- 筛选栏：`keyword`（用户名/昵称，查询按钮）、`role` 选择（ALL/STUDENT/REVIEWER/ADMIN）、`authStatus` 选择、`accountStatus` 选择。
- 表格列：ID、用户名、昵称、角色（`StatusTag`）、认证状态、账号状态、演示标记（`isDemo` 显示“演示”标签）、最近登录、创建时间、操作（详情）。
- 创建账号按钮（右上）→ Modal 表单：

| 字段 | 规则 |
|---|---|
| 用户名 | 3–32 位 `[a-zA-Z0-9_]` |
| 密码 | 8–64 位（仅此一次可见，提交后不可再查） |
| 昵称 | 1–32 位 |
| 角色 | `REVIEWER` / `ADMIN` |

- 行操作（下拉菜单）：
  - 改角色：Modal 选择新角色；限制提示“不能修改自己、最后一个 ADMIN 不可降级”（后端 `VALIDATION_ERROR`/`CONFLICT` → toast + 刷新）。
  - 停用/启用：`POST status`，`status ∈ {ACTIVE, SUSPENDED, DISABLED}`，原因必填（`ReasonModal`）；DISABLED 确认文案“停用后立即生效并吊销其全部刷新令牌”。
  - 恢复凭证：`POST recovery` → 结果 Modal 一次性展示 `credential` 与 `expiresAt`（复制按钮）；Modal 关闭后不再次从页面读取（本地不缓存）。
- 分页：服务端分页（page/size）。

### 3.3 用户详情 `/admin/users/:id`

- 数据：`GET /admin/users/{id}`（用户 + 认证记录 + 生效处罚 + 统计）。
- 分区（Tabs 或纵向区块）：
  1. 基本信息：用户名、昵称、角色、认证状态、账号状态、isDemo、创建/最近登录时间。
  2. 认证记录：状态、姓名、学号、提交时间（`campus_verification`）；无记录显示空状态。
  3. 处罚：生效处罚列表（级别、类型、原因、生效/到期）+ 近期处罚。
  4. 统计：商品数 `items`、订单数 `orders`（只读计数）。
- 操作区（与列表行操作一致）：改角色、停用/启用、恢复凭证；操作后刷新本页与列表缓存。
- 不能操作自己（按钮禁用 + tooltip）。

### 3.4 认证审核 `/admin/verifications`

- 筛选栏：`status` 选择（默认 `PENDING`，可选 `APPROVED`/`REJECTED`）。
- 表格列：ID、用户名、昵称、姓名、学号（完整展示）、提交时间、状态、操作。
- 行操作：
  - 通过：确认 Modal（“通过后将通知用户并记审计”）→ `approve`。
  - 驳回：`ReasonModal`（原因必填）→ `reject`。
  - 详情：跳 `/admin/verifications/:id`。
- 成功后刷新列表与详情缓存；toast 结果（含通知已发送语义）。
- `approve` 冲突（学号已被其他账号认证）→ toast（message 含冲突说明）+ 刷新。

### 3.5 认证详情 `/admin/verifications/:id`

- 数据：列表接口取行数据（按 `status` 过滤后查找）+ 证明图预览；不单独调详情接口（列表已含全部字段）。
- 分区：
  1. 用户信息：用户名、昵称、姓名、学号（完整）、提交时间。
  2. 证明材料：卡片注明材料范围“学生证 / 校园卡 / 学信网学籍证明截图”；`FileImage` 预览（鉴权 blob；点击放大；查看记审计由后端完成）。
  3. 审核信息：状态、驳回原因（REJECTED 时）、审核人/审核时间（已审时）。
- 操作区：通过 / 驳回（规则同列表行操作；`status ≠ PENDING` 时按钮禁用）。

## 4. 验收点

- 工作台 8 张卡片数据与对应列表（相同筛选）一致；点击跳转携带默认筛选；单接口失败不阻塞其他卡片。
- REVIEWER 看不到用户管理菜单；直接访问 `/admin/users` 被 403 兜底提示。
- 创建后台账号后立即可登录管理端；改角色/停用受“自己、最后一个 ADMIN”保护，错误以 toast 展示且页面状态刷新。
- 恢复凭证只展示一次，含复制按钮与过期时间；签发后用户可用凭证改密（01）。
- 认证通过：用户 `/me` 变 `VERIFIED`（学生端重取可见）；驳回：学生端认证页展示原因并可重提。
- 学号重复的第二个账号通过时被拒（冲突提示），列表可查两个记录的状态差异。
- 证明图只能在本页预览，直接访问文件 URL 未登录不可读。
