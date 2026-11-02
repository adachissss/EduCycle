# 校循环 AI 前端 · 00 通用设计

本文是前端实现的公共基线：技术栈、工程结构、整体布局、路由、API 客户端与错误处理、数据格式、服务端状态、公共组件、实现顺序。各页面组的设计在同目录模块文档中，一个模块一份文档，按文档顺序实现。

依据：[前端总方案](frontend-plan.md)、[接口清单](../api.md)。页面与交互以 `frontend-plan.md` 为顶层规划，接口契约以 `doc/api.md` 为准；本文与模块文档是前端实现基线。

文档索引（每份结构：页面与路由 → 接口使用 → 页面设计 → 验收点；按文档单位实现并提交）：

| 文档 | 模块（页面组） | 阶段 |
|---|---|---|
| [00-overview](00-overview.md) | 公共：技术栈、布局、路由、API 客户端、公共组件 | — |
| [01-account](01-account.md) | 登录/注册/改密、资料、校园认证（学生）+ 管理端登录、应用启动 | A |
| [02-admin-base](02-admin-base.md) | 管理端工作台、用户管理、认证审核 | A |
| [03-home](03-home.md) | 学生端首页 | A |
| [04-catalog](04-catalog.md) | 商品列表/详情/发布/我的商品（学生）+ 商品审核、品类配置（管理） | B |
| [05-messaging](05-messaging.md) | 会话列表/详情、通知中心（学生）+ 会话监管（管理） | B |
| [06-order](06-order.md) | 订单列表/详情、确认约定、取消协商（学生）+ 订单监控、异常关单（管理） | C/D |
| [07-handover](07-handover.md) | 交接单页（含线下结算声明，学生） | C/D |
| [08-governance](08-governance.md) | 举报/案件/处罚/申诉（学生）+ 案件处理、处罚、申诉复核（管理） | E |
| [09-demand](09-demand.md) | 求租墙/发布/我的求租/详情/匹配（学生）+ 求租审核（管理） | F |
| [10-review-report](10-review-report.md) | 用户评价页（学生）+ 评价治理、运营统计（管理） | F |
| [11-ledger-platform](11-ledger-platform.md) | 款项/服务台账、导出 + 面交点、公告、审计日志（管理） | E/F |
| [12-ai](12-ai.md) | AI 任务公共组件、五类流程入口（学生）+ AI 任务监控（管理） | G |

## 1. 前端定位

- 两个独立 SPA：学生端（部署路径 `/`）与管理端（部署路径 `/admin/`），共享同一套 REST API、认证协议、错误码与基础类型；业务页面和导航不共享。
- 一个 pnpm monorepo：`apps/student`、`apps/admin` 两个应用 + `packages/api`、`packages/shared` 两个共享包。
- 整体布局为**左侧 bar（导航）+ 右侧 main（内容）**，学生端与管理端一致；风格不做严格约束，主题与视觉后续统一美化。
- 页面按钮由资源状态、当前身份和 `allowedActions` 共同决定，后端仍是最终权限判断。
- 文件（头像、商品图、聊天图、认证材料、交接凭证、证据、凭证票据）一律通过鉴权文件接口读取 blob，不拼接公开文件地址。
- 金额以分传输、以元展示；Long ID 全程 `string`；UTC 时间转换为用户本地时间显示。
- 订单、交接、审核、处罚等动作完成后重新拉取资源，前端不自行推断业务状态。
- AI 结果始终展示为可编辑建议，不直接替用户发布、改价、审核、处罚或确认收款。

## 2. 技术栈（锁定）

| 层 | 选择 | 说明 |
|---|---|---|
| 语言 | TypeScript | 接口、页面、状态统一类型 |
| 构建 | Vite | 学生端、管理端独立构建 |
| 框架 | React 18 | 页面组件与业务流程编排 |
| 路由 | React Router 6 | 路由、嵌套路由、权限守卫 |
| 请求 | Axios | Bearer 注入、刷新令牌、错误码归一 |
| 服务端状态 | TanStack Query 5 | 列表缓存、详情刷新、轮询、失效管理 |
| 本地状态 | Zustand | 认证会话、侧栏等 UI 状态 |
| 表单 | React Hook Form + Zod | 发布、审核、处罚等表单校验 |
| 日期 | date-fns | 格式化与本地时间展示；计费日期用日期选择器 |
| 组件库 | Ant Design 5 | 两端统一：Layout 侧栏、表格、表单、抽屉、步骤条 |

不引入：Pro Components、Redux、WebSocket（后端为短轮询，前端对应轮询）、图表库（统计页用简单条形展示）、CSS-in-JS 框架（antd token + 少量全局样式）。

版本纪律：首个代码提交时锁定全部依赖版本（workspace 根 `package.json`、`pnpm-lock.yaml`），不跟随每日更新。

## 3. 工程结构

```text
frontend/
├── package.json                 # workspace 根（scripts：dev / build / preview）
├── pnpm-workspace.yaml
├── apps/
│   ├── student/                 # 学生端 SPA，部署 /，dev 端口 5183
│   │   ├── vite.config.ts       # base: /，proxy /api → :8080
│   │   └── src/
│   │       ├── main.tsx
│   │       ├── App.tsx          # Router + 守卫 + AppShell
│   │       ├── layout/          # AppShell、LeftBar、TopBar、窄屏 Drawer
│   │       ├── features/        # 按领域：account home catalog messaging trade
│   │       │   └── <domain>/    #   queries.ts mutations.ts schema.ts 页面与局部组件
│   │       ├── store/           # session（zustand）
│   │       └── config/
│   └── admin/                   # 管理端 SPA，部署 /admin/，dev 端口 5184
│       ├── vite.config.ts       # base: /admin/，proxy /api → :8080
│       └── src/
│           ├── layout/          # AppShell、分组 LeftBar、TopBar
│           ├── features/        # 按领域：base catalog messaging trade
│           │   └── <domain>/    #   governance ledger reporting platform ai
│           ├── store/
│           └── config/
└── packages/
    ├── api/                     # Axios 实例（Bearer/刷新/错误归一）、
    │   └── src/                 # 全部接口函数、请求/响应类型（string ID、cents）
    └── shared/                  # 枚举与文案映射、formatCents/时间格式化、
        └── src/                 # allowedActions 判断、文件上传/预览组件、
                                 # AiTaskPanel、通用状态组件
```

约定：

- 接口函数与类型集中在 `packages/api`；页面只调用 api 函数，不手写请求。
- 领域逻辑（query key、mutation 后的失效规则、表单 schema、动作可见性）在 `features/<domain>`；页面文件只做布局与组合。
- 两端不共享业务页面与导航；`packages/shared` 只放与端无关的公共组件和工具。
- 两端 token 存储键隔离（同域部署共享 localStorage）：学生端 `educycle.student.session`，管理端 `educycle.admin.session`，互不覆盖。

## 4. 整体布局（左侧 bar + 右侧 main）

### 4.1 AppShell

两端统一结构（AntD `Layout`）：

```text
┌──────────┬────────────────────────────────────────┐
│          │ TopBar：（窄屏汉堡按钮）页标题 … 右侧入口 │
│ LeftBar  ├────────────────────────────────────────┤
│ 侧边导航 │ Main：路由内容（列表页/详情页/表单页）    │
│          │                                        │
│          ├────────────────────────────────────────┤
│ 底部用户卡│                                        │
└──────────┴────────────────────────────────────────┘
```

- LeftBar：顶部产品名（校循环AI），中部菜单（图标 + 文案 + 角标），底部用户卡（头像、昵称、账号状态标签、退出）。
- TopBar：左侧页标题；右侧消息角标、通知角标、提醒设置（弹窗/声音，存 localStorage）、用户入口。
- 宽屏（≥768px，学生端；管理端建议 ≥1280px）：LeftBar 固定 220px，可折叠为 64px 图标栏。
- 窄屏（<768px，学生端手机）：LeftBar 隐藏，TopBar 显示汉堡按钮，点击打开 Drawer 菜单（复用同一菜单配置）；Main 单列。
- 管理端以桌面为主，不做手机布局；平板可用（侧栏折叠）。

### 4.2 学生端 LeftBar 菜单

| 菜单 | 路由 | 角标 |
|---|---|---|
| 首页 | `/home` | — |
| 商品市场 | `/items` | — |
| 求租墙 | `/demands` | — |
| 我的商品 | `/my/items` | 待审核数（可选，不强制） |
| 我的求租 | `/my/demands` | — |
| 我的订单 | `/orders` | 待响应订单数 |
| 消息 | `/conversations` | 全局聊天未读总数（数字 badge；折叠态红点；15s 轮询、隐藏暂停，见 05 §3.3） |
| 我的案件 | `/cases` | — |
| 我的处罚 | `/sanctions` | 生效处罚数 |
| 我的资料 | `/profile` | — |

校园认证（`/verification`）不设一级菜单，入口在首页状态横幅、资料页与 403 提示处。

### 4.3 管理端 LeftBar 菜单（按角色可见）

| 分组 | 菜单 | 路由 | 可见角色 |
|---|---|---|---|
| 工作台 | 工作台 | `/admin` | REVIEWER、ADMIN |
| 审核 | 认证审核 | `/admin/verifications` | REVIEWER、ADMIN |
| 审核 | 商品审核 | `/admin/items` | REVIEWER、ADMIN |
| 审核 | 求租审核 | `/admin/demands` | REVIEWER、ADMIN |
| 交易 | 订单监控 | `/admin/orders` | REVIEWER、ADMIN |
| 交易 | 会话监管 | `/admin/conversations` | REVIEWER、ADMIN |
| 治理 | 案件处理 | `/admin/cases` | REVIEWER、ADMIN |
| 治理 | 处罚管理 | `/admin/sanctions` | REVIEWER、ADMIN |
| 治理 | 申诉复核 | `/admin/appeals` | REVIEWER、ADMIN |
| 治理 | 评价治理 | `/admin/reviews` | REVIEWER、ADMIN |
| 财务 | 款项台账 | `/admin/ledger/funds` | ADMIN |
| 财务 | 服务台账 | `/admin/ledger/service` | ADMIN |
| 运营 | 运营统计 | `/admin/reports` | ADMIN |
| 运营 | AI 任务监控 | `/admin/ai-tasks` | ADMIN |
| 平台 | 用户管理 | `/admin/users` | ADMIN |
| 平台 | 品类配置 | `/admin/categories` | ADMIN |
| 平台 | 面交点 | `/admin/platform/meeting-places` | ADMIN |
| 平台 | 公告管理 | `/admin/platform/notices` | ADMIN |
| 平台 | 审计日志 | `/admin/audit-logs` | ADMIN |

菜单由当前 `role` 过滤生成；接口 403 仍按 §6 统一处理（菜单隐藏只是体验优化，不是权限依据）。

### 4.4 页面模板

列表页：`筛选栏（查询按钮）+ 表格/卡片列表 + 分页（或加载更多）`；管理端用 AntD `Table` + 服务端分页，学生端列表用卡片 + 加载更多（内部保留页码）。

详情页：`头部（对象摘要 + 状态 + 主操作区）+ 分段内容（区块或 Tabs）`；管理端重详情（认证、商品、订单、案件）用独立路由页，轻详情（求租审核）用 Drawer。

表单页：`分区块表单（锚点或 Collapse）+ 底部操作栏（保存草稿/提交）`；窄屏单列不溢出，金额输入用元、日期用日期选择器。

## 5. 路由与守卫

### 5.1 学生端

| 路由 | 页面 | 登录 |
|---|---|---:|
| `/login` `/register` `/recovery` | 认证页 | 否 |
| `/home` `/items` `/items/:id` `/items/new` `/items/:id/edit` `/my/items` | 商品 | 是 |
| `/demands` `/demands/new` `/demands/:id` `/demands/:id/matches` `/my/demands` | 求租 | 是 |
| `/orders` `/orders/:id` `/orders/:id/handover/:kind` | 交易 | 是 |
| `/conversations` `/conversations/:id` `/notifications` | 会话与通知 | 是 |
| `/profile` `/verification` `/users/:id` `/users/:id/reviews` | 资料、认证与公开主页 | 是 |
| `/cases` `/cases/:id` `/sanctions` | 治理 | 是 |

`/` 重定向 `/home`。

### 5.2 管理端

| 路由 | 页面 |
|---|---|
| `/admin/login` | 管理端登录（公开） |
| `/admin` | 工作台 |
| `/admin/verifications` `/admin/verifications/:id` | 认证审核 |
| `/admin/users` `/admin/users/:id` | 用户管理 |
| `/admin/items` `/admin/items/:id` | 商品审核 |
| `/admin/categories` | 品类配置 |
| `/admin/demands` | 求租审核 |
| `/admin/orders` `/admin/orders/:id` | 订单监控 |
| `/admin/conversations` `/admin/conversations/:id` | 会话监管 |
| `/admin/cases` `/admin/cases/:id` `/admin/sanctions` `/admin/appeals` `/admin/reviews` | 治理 |
| `/admin/ledger/funds` `/admin/ledger/service` | 台账 |
| `/admin/reports` | 运营统计 |
| `/admin/platform/meeting-places` `/admin/platform/notices` `/admin/audit-logs` | 平台配置 |
| `/admin/ai-tasks` | AI 任务监控 |

### 5.3 守卫规则

- `RequireAuth`（两端各自实现）：无 token → 登录页（记录来源路径，登录后回跳）；有 token → 等待 `/me` 完成后渲染。
- 管理端额外 `RequireAdmin`：`role ∉ {REVIEWER, ADMIN}` → 跳回管理端登录页并提示“请使用后台账号登录”。
- 学生端登录成功且 `role ≠ STUDENT` → 直接跳 `/admin/`；管理端登录成功且 `role = STUDENT` → 跳回 `/login` 并提示。
- 401 刷新失败（§6）→ 清会话 → 登录页。
- 深层路由刷新可恢复（SPA fallback）；生产 Nginx：`/` 回退学生端入口、`/admin/` 回退管理端入口、`/api/` 只反代后端，API 的 404 不回退成网页。

## 6. API 客户端与错误处理（packages/api）

### 6.1 实例与请求

- `baseURL = '/api/v1'`：开发环境由 Vite proxy 转发到 `http://localhost:8080`（两端 dev 端口 5183/5184，后端 CORS 已放行）；生产同源 `/api/`。
- 请求拦截器：注入 `Authorization: Bearer <accessToken>` 与 `Content-Type: application/json`；文件上传用 `multipart/form-data`，文件读取响应类型 `blob`。
- 响应拦截器保留业务错误体 `{code, message, traceId}`，归一为 `ApiError {code, message, traceId, status}`；不把业务错误转成普通字符串。

### 6.2 令牌刷新（单飞队列，含跨标签页）

- 请求返回 401（除登录/注册/刷新/改密接口本身）→ 进入刷新队列：同一标签页内只有一个刷新请求在飞（`POST /auth/refresh`），其余 401 请求挂起等待。
- 跨标签页单飞：刷新开始/结束经 `BroadcastChannel('educycle-auth')` 广播（`refresh-start`/`refresh-done` 带 tabId+nonce）；其他标签页 401 时若已有他页刷新在途则挂起采用其结果（10s 未收到则自行刷新，后端 60s 宽限窗口兜底轮换竞态）。
- 刷新成功：写回会话令牌（需会话桥 `isLive() === true`，防登出后迟到响应使会话复活），重放全部挂起请求与原 401 请求。
- 刷新失败（`REFRESH_TOKEN_INVALID` 等）：清会话（token + Query 缓存），跳登录页；挂起请求以 `UNAUTHENTICATED` 结束。
- 会话 store（zustand）监听 `storage` 事件：其他标签页登出/轮换令牌时同步本标签页内存令牌，保证多标签页最终一致。

### 6.3 错误分支（全局映射，组件不重复写判断）

| 情况 | 全局处理 |
|---|---|
| 401 且刷新失败 | 清会话 → 登录页 |
| 403 `VERIFICATION_REQUIRED` | toast + 提供“去认证”入口（跳 `/verification`，管理端跳认证审核列表） |
| 403 `SANCTION_BLOCKED` | toast（message 含限制说明），学生端提供 `/sanctions` 入口 |
| 403 `FORBIDDEN` | toast“无权限执行该操作”；管理端刷新菜单 |
| 404 | 页面级空状态“资源不存在或不可见”，不推断“被隐藏” |
| 409 `QUOTE_CHANGED` | toast“约定已被修改，请刷新后按最新内容操作”+ 重取（见 05/06） |
| 409 `HANDOVER_REVISION_CHANGED` | 拉取最新交接单 → 提示重新确认（见 07） |
| 409 `ORDER_STATE_CONFLICT` | toast + 重新拉取订单（见 06/07） |
| 409 其他（`ORDER_RESPONSE_EXPIRED`、`AGREEMENT_EXISTS`、`ITEM_OCCUPIED` 等） | toast（message 即文案）+ 按页面提示恢复（刷新详情/列表） |
| 429 `RATE_LIMITED` / `AI_TASK_LIMIT` | toast（message 含等待说明）；保留表单草稿 |
| 500 `INTERNAL_ERROR` | toast + 展示 `traceId`（复制按钮） |
| 网络异常 | toast“网络异常，请重试”；保留草稿 |

页面局部恢复动作（重新确认、重新拉取最新版本）在模块文档中定义，全局层只负责统一提示与会话处理。

## 7. 数据与格式（packages/shared）

- ID：类型统一 `string`，禁止转 `number`；输入框中的 ID 按字符串提交。
- 金额：API 层整数分；`formatCents(cents) → "1,234.56"`（元）；输入框以元录入，提交前 `Math.round(yuan * 100)` 并校验非负整数分。
- 时间：ISO-8601 解析为本地时间展示（`date-fns` `yyyy-MM-dd HH:mm`）；纯日期展示 `yyyy-MM-dd`；计费日期（租期、归还、统计区间）用日期选择器产生本地日期，不做时区偏移手工计算天数。
- 分页：`{items, page, size, total}`；聊天用 `beforeId/afterId` 游标，不套页码。
- 文件：`GET /files/{id}/content` 带 token 获取 Blob → 临时 object URL；组件卸载或替换时 `URL.revokeObjectURL`。
- 文件 `purpose` 取值（上传时声明，与 [api.md §3.2](../api.md) 一致）：`item_image`（≤5MB，商品最多 9 张）、`handover_photo`（≤5MB）、`handover_video`（≤50MB）、`verification_proof`（≤5MB）、`evidence`（案件证据/服务成本凭证，图/视频/PDF ≤50MB）、`chat_image`（≤5MB）、`avatar`（≤2MB）。
- 枚举文案：账号/认证、商品审核与可交易、求租、订单阶段、交接、案件、处罚、AI 任务等枚举的中文文案与颜色集中定义在 `packages/shared/domain`，页面只引用，不散落硬编码。

## 8. 服务端状态与轮询（TanStack Query）

- queryKey 约定：`[<domain>, <sub>, params]`（如 `['items', 'list', params]`、`['orders', 'detail', id]`）；params 参与 key，筛选变化自动分缓存。
- 默认 `staleTime`：列表 60s，详情 0（进入即重取）；`retry` 1 次。
- 每个 mutation 成功后 `invalidateQueries` 相关 key；业务动作（订单/交接/审核/处罚）后按模块文档重新拉取详情，不以本地字段推断状态。
- 轮询登记（无 WebSocket）：

| 用途 | 间隔 | 生效条件 |
|---|---|---|
| 通知未读数（学生端 TopBar 角标） | 30s | 已登录，持续 |
| 全局聊天未读（TopBar + LeftBar 角标） | 15s | 已登录、页面可见；`document.hidden` 暂停、重新聚焦立即刷新 |
| 聊天新消息提醒（会话列表未读增量 + 标题未读数） | 15s | 已登录；标签页隐藏时保持轮询以更新标题 |
| 会话新消息（`afterId` 拉新） | 3s | 仅会话详情页且页面可见（隐藏时暂停、回前台立即拉取） |
| AI 任务详情 | 1s | 任务非终态（见 12） |
| `PENDING_RESPONSE` 倒计时 | 1s 本地计时 | 仅展示；归零后重取订单，以接口为准 |

- 列表在窗口重新聚焦时重取一次（`refetchOnWindowFocus` 默认行为），不做自动高频刷新。

## 9. 公共组件（packages/shared）

| 组件 | 职责 |
|---|---|
| `StatusTag` | 枚举 → 文案 + 颜色标签（映射见 §7） |
| `FileUpload` | 上传：purpose、数量/大小限制、进度、失败重试；返回 `fileId` 列表；封装 `POST /files` |
| `FileImage` / `FileVideo` | 鉴权 blob 预览（object URL 生命周期管理）、点击放大（图片）、视频内嵌播放 |
| `AiTaskPanel` | AI 任务公共组件：创建 → 轮询 → 结果渲染（`renderOutput`）→ 失败重试/降级；设计见 [12 §3.1](12-ai.md) |
| `canAct(actions, action)` / `ActionButtons` | 按 `allowedActions` + 当前身份渲染按钮；缺失时保守隐藏 |
| `ReasonModal` | 必填原因的操作确认弹窗（驳回、下架、隐藏、关单等） |
| `UserCard` | 用户名片（头像 FileImage、昵称、评价概览、评价页入口） |
| `EmptyState` / `ErrorState` / `LoadingBlock` | 空/错/加载统一外观；`ErrorState` 展示 traceId |
| `ItemCard` | 商品卡片（首图、标题、成色、双轨价格、状态、物主），首页与列表共用 |
| `NewCaseModal` | 举报/纠纷发起表单（预填 targetType/targetId），设计见 [08 §3.1](08-governance.md) |
| `CaptchaField` | 数字图片验证码：获取/换图（`POST /auth/captcha`）、4 位数字输入（数字键盘、过滤非数字、保留前导 0）、错误提示、`refreshSignal` 换图保留其他输入；登录（scene=LOGIN 绑定用户名）与注册（scene=REGISTER）共用，设计见 [01 §3.1](01-account.md) |

## 10. 认证会话（两端 store/）

- Zustand store 字段：`{user: MeResponse | null, accessToken, refreshToken, accessExpiresAt, status: 'loading' | 'authenticated' | 'anonymous'}`。
- token 持久化 localStorage（键见 §3）；应用启动：读 token → 有则 `GET /me`（失败 401 走刷新队列）→ 渲染 AppShell；无则匿名态，仅公开路由可用。
- `accountStatus = SUSPENDED`：全局横幅“账号暂停中，新业务受限，履约与申诉仍可用”；`DISABLED`：受限页（可查历史订单/案件/申诉，写操作入口禁用并说明）。
- 退出：`POST /auth/logout`（带 refreshToken，失败不阻塞）→ 清 token、Query 缓存 → 登录页。

## 11. 实现顺序（文档 ↔ 阶段）

| 阶段 | 文档 | 前端要点 | 验收 |
|---|---|---|---|
| A 基础与身份 | 01 + 02 + 03 | monorepo 骨架、两端布局/路由/守卫、令牌刷新、登录/注册/改密、资料、校园认证、文件组件、首页、工作台、认证审核、用户管理 | 两端独立登录与刷新；学生完成注册→认证提交，管理端完成审核→学生侧状态变更 |
| B 商品与沟通 | 04 + 05 | 品类动态表单、商品列表/详情/发布/我的商品、商品会话/消息游标/图片消息、通知中心、管理端商品审核/品类配置/会话监管 | 可发布，另一账号能搜索、咨询、发图；审核与隐藏消息留痕 |
| C 出售闭环 | 06 + 07（出售部分） | 会话内交易约定（发送/修改/双方确认）、订单列表/详情、出售交接（含线下结算声明）、评价入口、管理端订单监控与异常关单 | 一笔出售订单走到完成；并发约定只成功一个（后端保证，前端正确展示冲突） |
| D 租赁闭环 | 06 + 07（租赁部分） | 租赁约定（租期/押金协商）、租出交接、归还验收、押金结算声明、取消协商、交接修订 | 一件物品完成租赁全周期；修订与押金等式在界面上可核对 |
| E 治理与财务 | 08 + 11 | 举报/纠纷、证据、处罚、申诉、受限提示；款项台账、服务收支录入、CSV 导出、面交点/公告/审计 | 异常订单可追踪；受限用户仍能归还与申诉；台账金额分开、导出可下载 |
| F 求租与评价 | 09 + 10 | 求租发布/审核/匹配/关闭与订单来源追踪、用户评价、评价治理、漏斗/汇总/单件生命周期 | 候选推荐真实可查；评价限制正确；统计口径与区间标注完整 |
| G AI 与联调 | 12 | 五类 AI 任务公共组件与失败降级、发布/定价/匹配/交接/审核入口、AI 任务监控 | AI 关闭时核心业务完整；走通“认证→发布/求租→咨询→约定→交接→完成→评价/治理”主流程 |

Git 纪律：按文档（模块）为单位分阶段提交，禁止一次性全量提交。

## 12. 验证范围

- 以页面走查为主：按各模块文档的验收点逐项核对，两个学生账号 + 一个后台账号走通出售、租赁、治理全流程。
- 不做 hash 校验流程，不建设复杂生产测试体系；构建通过（`pnpm build` 两端）+ 路由刷新可用为交付门槛。
