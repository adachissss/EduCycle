# 校循环 AI 前端 · 03 学生端首页模块

阶段 A。覆盖范围：`/home` 聚合页——状态横幅、公告横幅、品类快捷入口、最新商品、求租墙预览、我的订单待办。

边界：首页只做聚合与入口，不承载业务动作（发布、下单、回复均在目标页完成）；不创建专用聚合接口，前端并行多个既有查询；任一数据源失败只影响对应区块（空状态/错误态），不阻塞其余区块。

## 1. 路由

| 路由 | 登录要求 | 说明 |
|---|---:|---|
| `/home` | 是 | 登录后的默认落地页（`/` 重定向至此） |

## 2. 接口使用

| 接口 | 用途 |
|---|---|
| session store `/me` | 认证/账号/处罚状态横幅 |
| `GET /api/v1/sanctions/me` | 生效处罚横幅（`active` 非空时） |
| `GET /api/v1/notices/current` | 公告横幅 |
| `GET /api/v1/categories` | 品类快捷入口 |
| `GET /api/v1/items?page=0&size=6` | 最新商品卡片 |
| `GET /api/v1/demands?page=0&size=4` | 求租墙预览 |
| `GET /api/v1/orders?page=0&size=20` | 我的订单待办计数 |

全部并行发起（TanStack Query 独立 key），互不等待。

## 3. 页面设计

自上而下区块（各区块独立 loading/空/错误态）：

### 3.1 状态横幅

按 session 与 `/sanctions/me` 渲染（可多条，按严重度排序）：

| 条件 | 横幅 | 入口 |
|---|---|---|
| `accountStatus = SUSPENDED` | 账号暂停中：新业务受限，履约与申诉仍可用 | `/sanctions` |
| `accountStatus = DISABLED` | 账号已停用（与 01 受限页联动，此横幅不再单独展示） | — |
| `authStatus = UNVERIFIED` | 完成校园认证后可发布商品与下单 | `/verification` |
| `authStatus = REJECTED` | 认证被驳回，请查看原因后重新提交 | `/verification` |
| `activeSanctions` 或 `sanctions/me.active` 非空 | 生效处罚：{类型文案}，{剩余天数}（`expiresAt` 为空显示“至人工解除”） | `/sanctions` |

横幅为可关闭的提示条（仅本会话内关闭，刷新恢复；状态本身不因此消失）。

### 3.2 公告横幅

- 数据：`GET /notices/current`。
- 展示：标题 + 首行摘要；“查看全文”打开 Modal（标题 + 全文 + 发布时间）。
- 无公告（接口空或失败）：整个区块隐藏，不占位。

### 3.3 快捷入口

- 左：品类卡片（`GET /categories`，按 `sort` 顺序）：品类名 + 占位图标 → `/items?categoryId={id}`。
- 右（固定两枚按钮）：发布商品 → `/items/new`；发布求租 → `/demands/new`。
- 未认证用户点击发布按钮：允许进入表单页，由表单页提交时按 `VERIFICATION_REQUIRED` 提示（与 04 一致）。

### 3.4 最新商品

- 数据：`GET /items?page=0&size=6`（默认筛选，即审核通过且可展示状态）。
- 布局：卡片网格（宽屏 3 列、窄屏 2 列），卡片用公共 `ItemCard`（00 §9）：首图、标题、成色标签、价格行（`forSale` 显示“出售 ¥x”、`forRent` 显示“日租 ¥y”、两者皆可并排展示）、物主昵称、状态标签（`OCCUPIED`“已预约”/`RENTING_OUT`“租出中”）。
- 点击卡片 → `/items/:id`；右上角“更多”→ `/items`。
- 空数据：`EmptyState`“还没有商品，成为第一个发布者”+ 按钮 → `/items/new`。

### 3.5 求租墙预览

- 数据：`GET /demands?page=0&size=4`（仅 ACTIVE）。
- 布局：横向条目（标题、品类、起止日期、最高日租“≤ ¥x/天”）→ `/demands/:id`；“更多”→ `/demands`。
- 空数据：`EmptyState`“暂无求租需求”+ 按钮 → `/demands/new`。

### 3.6 我的订单待办

- 数据：`GET /orders?page=0&size=20`（全 tab），客户端筛选计数：
  - 待我响应：`stage = PENDING_RESPONSE` 且当前用户为物主 → “X 单待响应，超时将自动取消” → `/orders?tab=sold`。
  - 待交接/归还：`stage ∈ {AWAITING_HANDOVER, AWAITING_RETURN}` 且与当前用户相关 → “X 单待交接/归还” → `/orders`。
- 无待办：整块隐藏。
- 列表数据用于展示计数与提示，订单操作不在首页进行。

## 4. 验收点

- 登录后首页并行加载；任一接口失败（如无公告、求租为空）其余区块正常渲染。
- 未认证、认证驳回、暂停、生效处罚的用户分别看到对应横幅与入口；认证通过后刷新首页横幅消失。
- 品类入口携带 `categoryId` 进入商品列表且筛选生效；“更多”跳转正确。
- 最新商品与求租预览的卡片点击到达正确详情页；空状态提供发布入口。
- 待办计数与订单列表一致（同数据源）；首页不出现任何直接的业务提交按钮（发布/求租除外，属表单入口）。
- 窄屏（<768px）单列布局不溢出，汉堡菜单可打开导航。
