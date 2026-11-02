# 校循环 AI 前端页面与技术方案

## 1. 方案目标

前端由两个独立应用组成：面向学生的手机端 H5，以及面向运营人员的管理端 Web。两个应用共享同一套 REST API、认证协议、错误码和基础类型，但页面结构、导航、权限和交互密度分别设计。

本方案以 `doc/api.md` 的现有接口为实现边界，覆盖账号、校园认证、商品、求租、交易约定、订单、交接、会话、通知、治理、台账、评价、统计、平台配置和 AI 任务。页面先保证接口能力完整可达，视觉主题、品牌动效和复杂运营组件放在基础功能稳定后处理。

页面级详细设计按模块拆分为实现基线，见同目录 [00-overview](00-overview.md) 起的模块文档（每份结构：页面与路由 → 接口使用 → 页面设计 → 验收点，按文档单位实现与验收）。

前端需要遵守以下原则：

- 两端统一“左侧 bar + 右侧 main”布局（学生端窄屏下左侧 bar 折叠为顶栏 + 抽屉，见 [00 §4](00-overview.md)）；学生端关键流程可在窄屏完成，管理端优先桌面宽屏，支持表格、筛选、批量查看和多栏详情。
- 页面按钮由资源状态、当前身份和 `allowedActions` 共同决定，后端仍是最终权限判断。
- 认证材料、聊天图片、交接照片和视频均通过带登录态的文件接口读取，不拼接公开文件地址。
- 金额以分传输、以元展示；Long ID 作为字符串保存和传递；UTC 时间转换为用户本地时间显示。
- 订单、交接、审核和处罚操作完成后重新拉取资源详情，避免前端自行推断业务状态。
- AI 结果始终展示为可编辑建议，不能直接替用户发布、改价、审核、处罚或确认收款。

## 2. 应用边界与用户角色

### 2.1 学生端 H5

- 部署路径：`/`。
- 运行设备：手机浏览器、微信内置浏览器和小屏平板；桌面浏览器提供同一页面的自适应布局。
- 使用者：`STUDENT`，包括未认证、待审核、已认证和被限制的账号。
- 主要目标：浏览商品、发布商品、发布求租、咨询、会话内协商并确认交易约定、面交交接、线下结算、处理订单、举报和申诉。
- 登录后的全局信息：`GET /api/v1/me`、`GET /api/v1/notices/current`、`GET /api/v1/notifications/unread-count`；需要时读取 `GET /api/v1/sanctions/me`。

### 2.2 管理端 Web

- 部署路径：`/admin/`。
- 运行设备：桌面浏览器，建议支持 1280px 以上宽度；平板可以查看和处理，但不以手机为主要工作环境。
- 使用者：`ADMIN` 或 `REVIEWER`。登录后根据角色隐藏无权菜单，接口 403 仍统一处理。
- 主要目标：认证审核、商品和求租审核、订单监控、消息治理、案件与申诉处理、处罚、台账、运营统计、平台配置和 AI 任务监控。
- 管理端不复用学生端的业务导航。后台详情页可以打开学生资源的只读视图，但所有后台动作使用 `/api/v1/admin/**` 接口。

## 3. 信息架构与路由

### 3.1 学生端路由

| 路由 | 页面 | 登录要求 | 主要用途 |
|---|---|---:|---|
| `/login` | 登录 | 否 | 用户名密码登录 |
| `/register` | 注册 | 否 | 创建学生账号 |
| `/recovery` | 凭证改密 | 否 | 使用后台签发的一次性恢复凭证改密 |
| `/home` | 首页 | 是 | 公告、商品入口、求租入口、待办提醒 |
| `/items` | 商品列表 | 是 | 搜索、按品类和租售方式筛选 |
| `/items/:id` | 商品详情 | 是 | 查看商品、物主评价、联系卖家（建立商品会话） |
| `/items/new` | 发布商品 | 是 | 动态属性表单、图片上传、AI 发布助手、双轨定价 |
| `/items/:id/edit` | 编辑商品 | 是 | 修改草稿、驳回商品或可编辑商品 |
| `/my/items` | 我的商品 | 是 | 草稿、审核、上架、占用、租出和售出管理 |
| `/demands` | 求租墙 | 是 | 浏览生效中的求租需求 |
| `/demands/new` | 发布求租 | 是 | 填写日期、预算、属性和面交点 |
| `/demands/:id` | 求租详情 | 是 | 查看需求状态、编辑、关闭和匹配入口 |
| `/demands/:id/matches` | 匹配结果 | 是 | 查看规则候选和 AI 排序建议 |
| `/orders` | 我的订单 | 是 | 买方、物主、承租方、出租方分组查看 |
| `/orders/:id` | 订单详情 | 是 | 订单阶段、确认约定、取消协商、交接、评价和纠纷 |
| `/orders/:id/handover/:kind` | 交接单 | 是 | 出售交接、租出交接、归还验收（含线下结算声明） |
| `/conversations` | 会话列表 | 是 | 商品咨询、求租沟通和订单会话（历史） |
| `/conversations/:id` | 会话详情 | 是 | 文本、图片消息、交易约定卡片与抽屉、已读和订单上下文 |
| `/notifications` | 通知中心 | 是 | 审核、订单、案件和系统通知 |
| `/profile` | 我的资料 | 是 | 昵称、头像、账号状态和公开评价入口 |
| `/verification` | 校园认证 | 是 | 提交认证材料并查看状态、驳回原因 |
| `/users/:id` | 用户主页 | 是 | 公开资料、在售/在租、活跃求租、评价 |
| `/users/:id/reviews` | 用户评价 | 是 | 查看物主公开评价聚合 |
| `/cases` | 我的案件 | 是 | 发起案件和被举报案件 |
| `/cases/:id` | 案件详情 | 是 | 时间线、证据、处理结果 |
| `/sanctions` | 我的处罚 | 是 | 当前处罚、历史处罚和申诉入口 |

`/items/:id`、`/demands/:id`、`/orders/:id` 和 `/cases/:id` 在右侧 main 内使用单列分段布局；两端保持“左侧 bar + 右侧 main”布局（见 [00 §4](00-overview.md)），不改变接口和操作顺序。

### 3.2 管理端路由

| 路由 | 页面 | 主要接口 |
|---|---|---|
| `/admin/login` | 管理端登录 | `POST /auth/login` |
| `/admin` | 工作台 | `GET /admin/overview`、公告和未读提醒 |
| `/admin/verifications` | 认证审核 | `GET /admin/verifications`、approve、reject |
| `/admin/verifications/:id` | 认证详情 | 列表数据、`GET /files/{id}/content`、审核动作 |
| `/admin/users` | 用户管理 | users 列表、创建、角色、状态、恢复凭证 |
| `/admin/users/:id` | 用户详情 | user 详情、认证、处罚、恢复凭证 |
| `/admin/items` | 商品审核 | admin items 列表、筛选和批量查看 |
| `/admin/items/:id` | 商品审核详情 | 商品详情、图片、approve、reject、takedown |
| `/admin/categories` | 品类配置 | categories 列表、`POST /admin/categories`、`PUT /admin/categories/{id}` |
| `/admin/demands` | 求租审核 | admin demands 列表、approve、reject、close |
| `/admin/orders` | 订单监控 | admin orders 列表、阶段和异常筛选 |
| `/admin/orders/:id` | 订单监控详情 | 全量订单、约定、交接和 abnormal-close |
| `/admin/conversations` | 会话监管 | admin conversations 列表 |
| `/admin/conversations/:id` | 消息监管 | 全量消息、hide、show |
| `/admin/cases` | 案件处理 | cases 列表、状态和类型筛选 |
| `/admin/cases/:id` | 案件详情 | 证据、时间线、process、sanction |
| `/admin/sanctions` | 处罚管理 | sanctions 列表、lift |
| `/admin/appeals` | 申诉复核 | appeals 列表、review |
| `/admin/reviews` | 评价治理 | reviews 列表、hide、show |
| `/admin/ledger/funds` | 线下款项台账 | `GET /admin/ledger/funds`、CSV 导出 |
| `/admin/ledger/service` | 服务收支台账 | service ledger 查询、录入成本、导出 |
| `/admin/reports` | 运营统计 | overview、funnel、summary、item-lifecycle |
| `/admin/platform/meeting-places` | 面交点 | meeting-place CRUD、启停用 |
| `/admin/platform/notices` | 公告管理 | notices 列表、发布公告 |
| `/admin/audit-logs` | 审计日志 | admin audit logs 查询 |
| `/admin/ai-tasks` | AI 任务监控 | admin AI task 分页和状态筛选 |

管理端左侧导航按“工作台、审核、交易、治理、财务、运营、平台”分组。`REVIEWER` 默认进入审核与治理页面，`ADMIN` 额外看到用户、台账、平台配置、审计和 AI 监控。

## 4. 学生端页面方案

### 4.1 认证与启动

**登录页 `/login`**

- 表单：用户名、密码；显示登录限流和通用错误提示。
- 接口：`POST /api/v1/auth/login`。
- 成功：保存 access token、refresh token 和过期时间，调用 `/me` 后进入首页；根据 `role` 发现管理员账号时跳转 `/admin/`。
- 失效处理：access token 过期时由 API 层调用 `POST /api/v1/auth/refresh`；refresh 失败清理本地会话并回到登录页。

**注册页 `/register`**

- 表单：用户名、密码、昵称。
- 接口：`POST /api/v1/auth/register`。
- 成功后显示账号创建结果和登录入口；不假设注册接口返回登录令牌。
- `USERNAME_TAKEN`、`VALIDATION_ERROR` 直接定位到对应字段。

**凭证改密页 `/recovery`**

- 表单：后台签发的 `credential`、新密码。
- 接口：`POST /api/v1/auth/recovery/apply`。
- 成功后清除旧会话并要求重新登录；不在前端保存恢复凭证。

**应用启动加载**

- 公开路由只初始化认证状态，不调用需要登录的接口。
- 私有路由先恢复 token，再并行调用 `/me`、当前公告和未读数；任何业务页面不得在没有 `/me` 的情况下自行判断权限。
- `accountStatus = SUSPENDED/DISABLED` 显示账号状态页或受限提示，仍保留归还、申诉和查看历史记录的入口。

### 4.2 首页 `/home`

页面内容：当前公告横幅、商品搜索入口、品类快捷入口、热门/最新商品列表、求租墙入口、我的订单待办、认证状态提示和处罚提示。

接口组合：

- `GET /api/v1/notices/current`：公告横幅。
- `GET /api/v1/categories`：品类快捷入口。
- `GET /api/v1/items?page=0&size=...`：首页商品卡片。
- `GET /api/v1/demands?page=0&size=...`：求租入口或需求卡片。
- `/me`、`/notifications/unread-count`、`/sanctions/me`：顶部角标与能力提示。

首页不创建专用聚合接口；各模块失败时保留其他模块，公告或推荐区可以显示空状态，不阻塞商品和订单入口。

### 4.3 商品浏览与详情

**商品列表 `/items`**

- 查询栏：关键字、品类、出售/出租模式、价格区间。
- 卡片字段：首图、标题、成色、出售价格、日租金、商品可用状态、物主昵称和评价概览。
- 接口：`GET /api/v1/items`、`GET /api/v1/categories`。
- `AVAILABLE`、`OCCUPIED`、`RENTING_OUT` 使用不同的状态文案；占用或租出中的商品仍可浏览，详情页“联系卖家”按钮在 `SOLD` 时禁用。
- 分页使用后端 `page/size/total`，手机端采用“加载更多”表现，内部仍保留页码。

**商品详情 `/items/:id`**

- 内容：最多 9 张图的查看器、标题、描述、瑕疵、配件、动态属性、租售价格、押金、租期、服务费说明、物主名片、物主公开评价和当前可交易状态。
- 接口：`GET /api/v1/items/{id}`、`GET /api/v1/users/{id}/reviews`。
- 操作：联系卖家（发起/进入商品会话，出售/租赁通用，`SOLD` 禁用）、举报目标商品。
- 会话：`POST /api/v1/conversations`，请求 `kind=ITEM` 和商品 ID；接口幂等，成功后进入会话详情。
- 详情中的文件通过 `GET /api/v1/files/{id}/content` 获取 blob/object URL，并在页面离开时释放 URL。

### 4.4 发布与管理商品

**发布页 `/items/new` 与编辑页 `/items/:id/edit`**

表单分为基本信息、品类属性、图片与附件、租售设置、预览提交五个区块：

- 先加载 `GET /api/v1/categories`，根据 `attributeSchema` 动态渲染 `text/select` 字段。
- 图片上传：`POST /api/v1/files`，`purpose=item_image`，按顺序保存 `fileId`，最多 9 张；上传失败不提交商品。
- AI 发布助手：上传最多 3 张图后创建 `PUBLISH_ASSIST` 任务，轮询 `GET /api/v1/ai/tasks/{id}`，将标题、描述、品类、成色和识别线索写入可编辑草稿。
- AI 双轨定价：使用 `DUAL_PRICING`，商品编辑时提交 `itemId`，新建时提交品类、属性、成色和标题，显示出售价区间、日租区间、依据、样本量和注意事项。
- 保存草稿：`POST /api/v1/items` 的 `submit=false`；编辑使用 `PATCH /api/v1/items/{id}`。
- 提交审核：创建时 `submit=true`，或草稿调用 `POST /api/v1/items/{id}/publish`。
- 发布前提示：未认证、发布处罚、品类交易方式关闭、价格和属性校验等错误均按 `code` 展示。

**我的商品 `/my/items`**

- Tab：全部、草稿、待审核、已通过、已驳回、下架、占用、租出、售出。
- 接口：`GET /api/v1/items/mine?status=...`。
- 操作：编辑、提交审核、上架/下架；按钮由 `reviewStatus`、`availability` 和 `allowedActions` 决定。
- 驳回原因使用 `reviewReason` 显示在商品卡片上；占用、租出和售出商品不能编辑或下架，后端冲突时刷新详情。

### 4.5 求租与匹配

**求租墙 `/demands`**

- 展示生效中的需求：标题、品类、起止日期、最高日租、关键属性、面交点和发布时间。
- 接口：`GET /api/v1/demands`。
- 支持分页、查看详情和进入匹配；不展示已关闭、已解决或已过期需求。

**发布/编辑求租 `/demands/new`、`/demands/:id`**

- 加载 `GET /api/v1/categories` 和 `GET /api/v1/meeting-places`，按品类 schema 渲染 `requiredAttrs`。
- 表单：标题、用途、品类、开始日期、归还日期、最高日租、押金预算、面交点。
- 保存：`POST /api/v1/demands` 的 `submit=false` 或 `PATCH /api/v1/demands/{id}`。
- 提交审核：`submit=true` 或 `POST /api/v1/demands/{id}/submit`。
- 我的需求可见 `reviewReason`；`ACTIVE` 修改后回到 `PENDING`，前端在提交前提示会重新审核。
- 关闭：`POST /api/v1/demands/{id}/close`，`resolved=true` 表示已满足。

**匹配页 `/demands/:id/matches`**

- 先调用 `GET /api/v1/demands/{id}/matches` 显示规则候选，硬条件不满足的项目不会进入候选。
- 可选调用 `POST /api/v1/ai/tasks`，`flowType=DEMAND_MATCHING`、`input.demandId`，轮询后按 AI 分数重排，并保留规则候选中的未满足项。
- AI 失败、限额或未配置时继续展示规则匹配，不阻断咨询和约定。
- 候选卡片进入商品详情；由需求进入会话发起约定时，约定发送参数带 `sourceDemandId`。

### 4.6 交易约定与订单

**会话内交易约定（商品会话，买卖任一方发起）**

- 入口：商品会话工具栏“发起交易约定”（任一参与者、无待确认约定时显示）；约定卡“修改约定”（参与者均可）与“你发起/对方发起”标识。
- 输入：交易方式（租售商品可选）、最终价/总租金、押金、租期、面交点、面交时间、归还安排（租赁）、约定说明。
- 接口：`POST /api/v1/conversations/{id}/agreements`（携带随机 `idempotencyKey`）、`PATCH /api/v1/conversations/{id}/agreements/{agreementId}`（携带当前 `revision`）、`GET /api/v1/conversations/{id}/agreements`（`records` + `currentPending`）。
- 防重复：抽屉存活期间复用同一幂等键，超时重试不换键；`DUPLICATE_CLIENT_KEY` 提示重新发起；`AGREEMENT_EXISTS` 提示“该会话已存在待确认约定”。
- 发送/修改成功后会话内出现交易卡片消息，订单进入 `/orders` 待响应列表；待确认期间商品不占用。

**订单列表 `/orders`**

- Tab：我买到的、我卖出的、我租入的、我租出的；筛选阶段。
- 接口：`GET /api/v1/orders?tab=&stage=&page=&size=`。
- 卡片：订单号、商品、对方、订单类型、金额、阶段、争议标记、更新时间和响应截止时间。
- `PENDING_RESPONSE` 显示倒计时；倒计时仅为提示，超时以接口响应为准。

**订单详情 `/orders/:id`**

页面使用状态步骤条和分段区域：订单概览与金额、确认约定、取消协商、交接、线下结算说明、评价、举报/纠纷。

- 数据：`GET /api/v1/orders/{id}`、`GET /api/v1/orders/{id}/handovers`、`GET /api/v1/orders/{id}/reviews`。
- 待确认约定：买卖双方 `POST /accept {revision}`（双方确认同一修订后锁定并占用商品）；买方 `POST /reject {reason}`；物主 `POST /withdraw`；`QUOTE_CHANGED` 时提示刷新后按最新内容操作。
- 变更协商：`POST /api/v1/orders/changes`（仅 CANCEL，原因必填），双方使用 changes 的 accept/reject/withdraw 接口。
- 交接入口：按阶段打开 `SALE`、`RENT_OUT` 或 `RETURN` 交接页；模板从 `GET /api/v1/handovers/template` 获取。
- 款项线下处理，无逐笔款项接口；结算随交接单声明（见交接页）。
- 完成订单显示互评入口；未完成订单禁用评价。
- 评价提交：`POST /api/v1/orders/{id}/reviews`，提交分数和可选文字；提交成功后刷新订单评价和物主评价摘要，每位参与者每单只提交一次。
- 任何动作完成后重新请求订单和交接，处理 `ORDER_STATE_CONFLICT`、`HANDOVER_REVISION_CHANGED`、`ORDER_RESPONSE_EXPIRED`。

**交接页 `/orders/:id/handover/:kind`**

- 加载固定模板：`GET /api/v1/handovers/template?orderId=&kind=`。
- 可选创建 `HANDOVER_CHECKLIST` AI 任务，合并 `aiExtraItems` 和 `shootHints`，不覆盖固定项。
- 表单：检查项 `OK/BAD/NA`、备注、瑕疵、配件、物品状态、照片和短视频。
- 上传：照片 `handover_photo`，视频 `handover_video`；图片最多按后端限制，视频单个不超过 50MB。
- 提交/修订：`POST /api/v1/orders/{id}/handovers`；提交人自动确认，对方调用 `POST /api/v1/handovers/{id}/confirm`。
- 已确认后修订形成新 revision；发现 `HANDOVER_REVISION_CHANGED` 时加载最新版本并要求重新确认。

### 4.7 会话与通知

**会话列表 `/conversations`**

- 接口：`GET /api/v1/conversations`。
- 展示商品咨询、求租沟通或订单会话（历史）、最近消息、未读数和关联商品/订单。

**会话详情 `/conversations/:id`**

- 历史消息：`GET /api/v1/conversations/{id}/messages?beforeId=&limit=`；进入页面加载最新消息，向上滚动加载更早消息。
- 新消息：按 `afterId` 轮询 `GET /messages?afterId=&limit=`；默认间隔约 1 秒，页面隐藏时降低频率。
- 发消息：`POST /messages`，文本与文件二选一，客户端生成稳定 `clientMsgId`；图片先 `POST /files`，`purpose=chat_image`。
- 已读：阅读到某条消息后 `POST /read`；离开页面前再提交一次当前已读位置。
- `RATE_LIMITED` 和 `DUPLICATE_CLIENT_KEY` 保留草稿并给出重试提示；消息发送不使用乐观删除。

**通知中心 `/notifications`**

- 接口：`GET /api/v1/notifications`、`POST /notifications/{id}/read`、`POST /notifications/read-all`。
- 顶部角标：轮询 `GET /notifications/unread-count`；点击通知根据类型跳转对应资源详情。

### 4.8 个人资料、校园认证和治理

**资料页 `/profile`**

- 数据：`GET /api/v1/me`。
- 修改：头像先上传 `purpose=avatar`，再 `PATCH /api/v1/me`；昵称限制 32 字。
- 显示认证状态、账号状态、角色、活跃处罚和公开评价入口。
- 退出：`POST /api/v1/auth/logout`，成功后清理 access/refresh token、本地缓存和查询缓存，回到登录页。

**校园认证 `/verification`**

- 状态：`UNVERIFIED` 显示提交表单，`PENDING` 显示待审核，`VERIFIED` 显示已通过，`REJECTED` 显示原因并允许重新提交。
- 接口：`GET /api/v1/verifications/me`、`POST /api/v1/files`（`verification_proof`）、`POST /api/v1/verifications`。
- 学号和证明图只在本人和有权限的后台审核页展示；前端不在商品卡片展示完整学号。

**用户评价 `/users/:id/reviews`**

- 接口：`GET /api/v1/users/{id}/reviews`。
- 商品详情的物主名片显示 `avgScore`、`count` 和最近评价；分页加载更多。

**我的案件 `/cases`、案件详情 `/cases/:id`**

- 创建举报/纠纷：`POST /api/v1/cases`；目标类型支持商品、订单、消息、用户，证据先上传（purpose=`evidence`）。
- 列表和详情：`GET /api/v1/cases/mine`、`GET /api/v1/cases/{id}`。
- 展示参与方可见的处理状态、时间线、证据和结果，不展示后台内部处置意见。

**处罚 `/sanctions`**

- 接口：`GET /api/v1/sanctions/me`。
- 申诉入口：对仍在 72 小时窗口内的处罚调用 `POST /api/v1/sanctions/{id}/appeals`；超窗禁用按钮并显示窗口已关闭。

## 5. 管理端页面方案

### 5.1 工作台 `/admin`

- 首屏接口：`GET /api/v1/admin/overview`。
- 卡片：待审认证、待审商品、待审需求、开放案件、待复核申诉、超时待响应订单、24 小时新订单、有效商品。
- 每张卡片点击进入对应列表并带上默认筛选；工作台不承担处理动作，处理在详情页完成。
- 可在工作台显示当前公告和管理员未读提示，但公告数据以 `GET /api/v1/notices/current` 为准。

### 5.2 账号与认证审核

**认证审核列表/详情**

- 列表：`GET /api/v1/admin/verifications?status&page&size`，默认 `PENDING`，支持 APPROVED/REJECTED。
- 详情：展示用户名、昵称、姓名、学号、提交时间和证明文件预览；证明文件用鉴权文件接口读取。
- 通过：`POST /admin/verifications/{id}/approve`；驳回：`POST /admin/verifications/{id}/reject`，原因必填。
- 成功后刷新列表和详情，显示通知已发送和审计已记录的结果。

**用户管理列表/详情**

- 列表：`GET /api/v1/admin/users`，搜索用户名/昵称，按角色、认证状态筛选。
- 创建：`POST /api/v1/admin/users`，仅 ADMIN 显示。
- 详情：`GET /api/v1/admin/users/{id}`，查看认证和处罚摘要。
- 角色：`PUT /role`；状态：`POST /status`，停用/启用需要原因时弹出确认表单。
- 恢复凭证：`POST /recovery`，只显示一次 credential 和过期时间，复制后不再次从页面缓存读取。

### 5.3 商品、品类与求租审核

**商品审核列表/详情**

- 列表：`GET /api/v1/admin/items?reviewStatus&availability&categoryId&keyword&page&size`。
- 详情：`GET /api/v1/admin/items/{id}`，展示完整图片、物主、审核信息、关联订单数和商品状态。
- 动作：`POST /approve`、`POST /reject`（原因必填）、`POST /takedown`（原因必填）。
- 审核页保留 AI 内容审核建议入口，但 AI 建议与人工决定分开显示；不得用 AI 结果替代 approve/reject。

**品类配置 `/admin/categories`**

- 接口：`GET /api/v1/admin/categories`、`POST /api/v1/admin/categories`、`PUT /api/v1/admin/categories/{id}`。
- 编辑内容：名称、排序、出售/出租开关、属性 schema、参考价区间、交接模板。
- 属性编辑器支持 `text/select`、必填标记和选项；保存前展示会影响发布表单的字段预览。
- 已生成订单和交接单使用快照，页面提示配置修改只影响后续行为。

**求租审核列表/详情**

- 列表：`GET /api/v1/admin/demands?status&page&size`。
- 动作：`POST /approve`、`POST /reject`（原因必填）、`POST /close`。
- 详情显示需求条件、匹配候选、创建人和审核原因；`REJECTED` 退回学生草稿后，列表保留原因。

### 5.4 订单、会话与内容治理

**订单监控**

- 列表：`GET /api/v1/admin/orders`，支持阶段、订单类型、争议标记、买方/物主、商品关键字和时间区间。
- 详情：`GET /api/v1/admin/orders/{id}`，展示全量双方、商品快照、约定、事件、交接、变更和争议。
- 异常关闭：`POST /api/v1/admin/orders/{id}/abnormal-close`，原因和处置说明必填，操作前展示释放占用、退款说明和不代替确认到账的提示。

**会话监管**

- 列表：`GET /api/v1/admin/conversations`，按订单或用户筛选。
- 消息：`GET /api/v1/admin/conversations/{id}/messages`。
- 隐藏/恢复：`POST /api/v1/admin/messages/{id}/hide`、`show`；隐藏后刷新消息视图并显示“已隐藏”占位，不保留原文缓存。

### 5.5 案件、处罚、申诉和评价

**案件处理**

- 列表/详情：`GET /api/v1/admin/cases`、`GET /api/v1/admin/cases/{id}`。
- 详情分为目标快照、证据、相关订单/会话、时间线和处理区。
- 结案处理：`POST /process`，`{status, result}`（结案必填 result 处理说明，自由文本）。
- 处罚：`POST /sanction`，按能力矩阵选择处罚类型和天数；处罚结果与 AI 建议分开保存。

**处罚管理**

- 列表：`GET /api/v1/admin/sanctions`，筛选生效/历史、类型、用户。
- 提前解除：`POST /api/v1/admin/sanctions/{id}/lift`，原因必填。

**申诉复核**

- 列表：`GET /api/v1/admin/appeals`。
- 复核：`POST /api/v1/admin/appeals/{id}/review`，维持或减轻并填写原因。
- 详情显示处罚、提交理由、证据和 48 小时复核目标时间。

**评价治理**

- 列表：`GET /api/v1/admin/reviews`，支持隐藏状态筛选。
- 隐藏/恢复：`POST /api/v1/admin/reviews/{id}/hide`、`show`，隐藏原因和审计动作在详情侧栏展示。

### 5.6 台账、统计与平台配置

**款项台账 `/admin/ledger/funds`**

- 查询必须填写 `from`、`to`；可按 fundType、orderNo、settlement 筛选。
- 接口：`GET /api/v1/admin/ledger/funds`。
- CSV：`GET /api/v1/admin/ledger/export?type=FUNDS&from=&to=`，以文件下载处理，失败时显示 traceId。
- 金额按分转换为元，保留原始订单号和脱敏标记，不把押金或商品交易额误显示为平台收入。

**服务收支台账 `/admin/ledger/service`**

- 查询：`GET /api/v1/admin/ledger/service?from=&to=&direction=`。
- 录入成本：`POST /api/v1/admin/ledger/service`，仅 EXPENSE；凭证先上传（purpose=`evidence`），或填写说明。
- 导出：同一 export 接口使用 `type=SERVICE`。

**运营统计 `/admin/reports`**

- 概览：`GET /api/v1/admin/overview`。
- 漏斗：`GET /api/v1/admin/reports/funnel?from=&to=`，展示发布、审核、咨询、约定创建、约定确认、交接和完成。
- 汇总：`GET /api/v1/admin/reports/summary?from=&to=&includeDemo=`，展示订单、金额、周转周期、平台服务收支、纠纷、评价和 AI 指标。
- 单件周转：`GET /api/v1/admin/reports/item-lifecycle?itemId=`，展示每次租赁、最终出售和生命周期收益。
- 所有统计卡片标注统计区间和是否包含演示账号；金额、比例和空数据有明确单位。
- 导出订单：`GET /api/v1/admin/ledger/export?type=ORDERS&from=&to=`。

**平台配置**

- 面交点：`GET /api/v1/admin/meeting-places`、POST、PUT、PUT `/active`；停用前提示不能作为新订单选择。
- 公告：`GET /api/v1/admin/notices`、`POST /api/v1/admin/notices`，支持生效和失效时间。
- 审计：`GET /api/v1/admin/audit-logs`，按操作人、动作、对象、时间筛选，只读展示。

### 5.7 AI 任务监控 `/admin/ai-tasks`

- 接口：`GET /api/v1/admin/ai/tasks?flowType=&status=&from=&to=&page=&size=`。
- 筛选：流程类型、PENDING/PROCESSING/SUCCEEDED/FAILED、时间区间。
- 列表：任务 ID、流程、发起人、模型、耗时、状态、创建/完成时间和稳定错误码。
- 详情只展示最小输入摘要、结构化输出和错误，不展示 API key、图片 Base64、完整提示词和完整聊天内容。
- AI 供应商错误、超时、限额和无效输出应按业务错误码归类，便于判断是否需要重试。

## 6. 统一交互与接口适配规则

### 6.1 API 客户端

- 基础地址由环境变量注入；开发环境指向后端 `8080`，生产环境通过 Nginx 使用同源 `/api/`。
- 请求层统一增加 `Authorization: Bearer <accessToken>` 和 JSON headers；文件上传使用 `multipart/form-data`。
- 响应层保留 `{code,message,traceId}`，不把业务错误转换成普通字符串丢失 `code`。
- 401 只允许单次刷新队列，刷新成功后重放原请求；刷新失败统一退出登录。
- 403 根据 `VERIFICATION_REQUIRED`、`SANCTION_BLOCKED` 和 `FORBIDDEN` 跳转认证、处罚说明或权限页；不在组件中重复写判断。
- 404 按资源不存在处理，不推断“对方隐藏了资源”。
- 409 由页面显示状态冲突并刷新资源；`QUOTE_CHANGED`、`HANDOVER_REVISION_CHANGED`、`ORDER_RESPONSE_EXPIRED` 提供具体恢复动作。
- 429 显示等待时间或限额提示；AI 任务不自动高频重试。

### 6.2 数据与格式

- ID 类型统一为 `string`，禁止在 JavaScript 中转换成 `number`。
- 金额类型在 API 层保持整数分，展示层使用统一 `formatCents`；输入框使用元，提交前乘 100 并校验非负。
- 时间字段按 ISO-8601 解析；服务端 UTC 时间展示为本地时间，计费日期用日期选择器，不用时区偏移计算天数。
- 分页统一封装 `{items,page,size,total}`；聊天使用 `beforeId/afterId` 游标，不套普通页码。
- 文件响应作为 blob 处理，图片和视频使用临时 object URL；组件卸载时释放 URL。

### 6.3 状态和操作权限

前端维护统一枚举映射和动作规则：

- 账号：`UNVERIFIED/PENDING/VERIFIED/REJECTED`、`ACTIVE/SUSPENDED/DISABLED`。
- 商品审核：`DRAFT/PENDING/APPROVED/REJECTED`；可交易状态：`AVAILABLE/OCCUPIED/RENTING_OUT/SOLD/OFF_SHELF`。
- 求租：`DRAFT/PENDING/ACTIVE/RESOLVED/CLOSED/EXPIRED`。
- 订单：`PENDING_RESPONSE/AWAITING_HANDOVER/RENTING/AWAITING_RETURN/COMPLETED/CANCELLED/ABNORMAL_CLOSED`（SALE 无 RENTING/AWAITING_RETURN）。
- 交接：`SUBMITTED/CONFIRMED/SUPERSEDED`；款项线下处理，结算声明随交接单留痕。
- 案件、处罚、申诉和 AI 任务按 API 枚举显示，不在前端新增状态。

详情响应中的 `allowedActions` 是页面按钮的优先数据源；缺失时按当前用户身份和状态做保守隐藏，后端返回冲突后重新加载。

### 6.4 AI 任务通用组件

所有 AI 入口复用同一任务组件：提交任务、显示排队/处理中、约 1 秒轮询详情、展示成功结果、展示稳定错误码、允许失败重试。终态为 `SUCCEEDED` 或 `FAILED`；`AI_NOT_CONFIGURED` 不显示“再次重试”按钮，而是提供手工流程。

## 7. 推荐前端技术栈

### 7.1 基础技术

| 层 | 选择 | 用途 |
|---|---|---|
| 语言 | TypeScript | 统一接口、页面和状态类型 |
| 构建 | Vite | 学生端和管理端独立构建 |
| 框架 | React | 页面组件和业务流程编排 |
| 路由 | React Router | 两个 SPA 的路由、嵌套路由和权限守卫 |
| 请求 | Axios | Bearer、刷新令牌、错误码拦截 |
| 服务端状态 | TanStack Query | 列表缓存、详情刷新、轮询和失效管理 |
| 本地状态 | Zustand | 认证会话、用户信息、页面级 UI 状态 |
| 表单 | React Hook Form + Zod | 发布、审核、处罚等表单校验 |
| 日期 | date-fns | 日期格式化和时区显示，不负责业务计费计算 |
| 组件库 | Ant Design 5（两端统一） | 左侧 bar + 右侧 main 的 Layout 侧栏、表格、表单、抽屉、步骤、上传和列表 |

学生端和管理端共享 TypeScript 类型、API 客户端、错误处理、金额/时间格式化和文件预览模块；不共享业务页面和导航组件，避免后台表格逻辑进入手机端。

### 7.2 代码组织

前端目录如下（与 [00 §3](00-overview.md) 一致）：

```text
frontend/
├── apps/
│   ├── student/                 # /，学生端 SPA（dev 5183）
│   │   └── src/{layout,features,store,config}
│   └── admin/                   # /admin/，管理端 SPA（dev 5184）
│       └── src/{layout,features,store,config}
├── packages/
│   ├── api/                     # Axios 客户端（Bearer/刷新/错误归一）、接口函数、请求/响应类型
│   └── shared/                  # 枚举与文案、金额/时间工具、allowedActions 判断、
│                                # 文件上传/预览、AiTaskPanel、通用状态组件
├── package.json
└── pnpm-workspace.yaml
```

每个应用内业务代码按页面领域拆分（`features/<domain>`）：`account`、`catalog`、`demand`、`trade`、`messaging`、`governance`、`ledger`、`reporting`、`platform`、`ai`。每个领域包含 query、mutation、表单 schema、页面和局部组件；接口函数集中在 `packages/api`，与端无关的公共组件集中在 `packages/shared`。两端不共享业务页面与导航。

### 7.3 生产部署路径

Nginx 托管两个构建产物并反代 API：`/` 回退学生端入口，`/admin/` 回退管理端入口，`/api/` 只转发后端接口。两个 SPA 的 404 不回退成 API 响应，刷新深层路由必须可正常恢复页面。

## 8. 分阶段实现顺序

### 阶段 A：基础、账号和平台

- 建立两个应用、共享 API 包、路由守卫、令牌刷新和统一错误处理。
- 完成登录、注册、恢复凭证、资料、校园认证、文件上传、公告、通知角标。
- 完成管理端登录、工作台、认证审核和用户管理。

### 阶段 B：商品与沟通

- 完成品类动态表单、商品列表/详情、发布草稿、审核状态、我的商品。
- 完成商品会话、消息游标加载、图片消息、通知中心。
- 完成管理端商品审核、品类配置、会话监管。

### 阶段 C：出售交易闭环

- 完成会话内交易约定（物主发送、双方确认、修改与撤回）、订单列表和详情。
- 完成出售交接（含线下结算声明）、完成条件和评价入口。
- 完成管理端订单监控和异常关单。

### 阶段 D：租赁交易闭环

- 完成租赁约定（租期、押金协商）、租出交接、归还验收和押金结算声明。
- 完成取消协商和交接修订版本处理。

### 阶段 E：治理与财务

- 完成举报/纠纷、证据、处罚、申诉和用户受限提示。
- 完成款项台账、服务收支录入、凭证和 CSV 导出。
- 完成案件、处罚、申诉、评价治理后台。

### 阶段 F：求租、评价和统计

- 完成求租发布、审核、匹配、关闭和订单来源追踪。
- 完成用户评价、后台漏斗、汇总和单件生命周期统计。
- 完成面交点、公告和审计日志管理。

### 阶段 G：AI 接入与全流程联调

- 接入五类 AI 任务的通用轮询组件和失败降级。
- 在发布、定价、匹配和交接页面接入建议结果。
- 完成后台 AI 任务监控，走通“认证 → 发布/求租 → 咨询 → 约定确认 → 交接 → 完成 → 评价/治理”主流程。

## 9. 页面验收清单

- 学生端和管理端可以独立登录、刷新令牌和退出；无 token 不能访问私有页面。
- 手机宽度下，发布、交易约定、交接、线下结算和申诉表单可以完成提交，文件预览和错误提示不溢出屏幕。
- 管理端可以从工作台进入全部待办，并在详情页完成审核、订单异常关闭、案件处理、处罚、申诉、台账录入和配置维护。
- 所有接口错误按 `code` 显示，关键冲突会刷新资源并提供恢复动作。
- 金额、ID、UTC 时间、分页、游标消息、文件鉴权和下载导出符合 `doc/api.md` 的公共约定。
- AI 失败、未配置、超限、超时和无效输出不破坏手工发布、规则匹配、订单、聊天和交接流程。
- 学生端不可看到后台内部处置字段；管理端敏感材料读取有明确权限和审计入口。
- 生产构建后 `/`、`/admin/`、深层路由刷新和 `/api/` 反代均可用。
