# 校循环 AI 前端 · 04 商品浏览、发布与管理模块

阶段 B。覆盖范围：学生端商品列表、商品详情、发布/编辑（动态属性表单、图片上传、AI 发布助手与双轨定价入口）、我的商品；管理端商品审核（列表/详情）、品类配置。

边界：商品可交易状态（OCCUPIED/RENTING_OUT/SOLD 的流转）由订单驱动（06/07），本模块只做物主的发布/编辑/上下架与后台审核；详情页交易入口只建立商品会话（“联系卖家”），出售/租赁均在会话内经交易约定完成（[05](05-messaging.md) §3.2）；AI 入口（发布助手、双轨定价、内容审核建议）的组件与任务逻辑在 [12](12-ai.md)，本模块保留 UI 位置与降级展示。

## 1. 页面与路由

| 路由 | 端 | 登录要求 | 说明 |
|---|---|---:|---|
| `/items` | 学生 | 是 | 商品列表（搜索/筛选） |
| `/items/:id` | 学生 | 是 | 商品详情 |
| `/items/new` | 学生 | 是 | 发布商品 |
| `/items/:id/edit` | 学生 | 是 | 编辑商品 |
| `/my/items` | 学生 | 是 | 我的商品（按状态 Tab） |
| `/admin/items` | 管理 | 后台 | 商品审核列表 |
| `/admin/items/:id` | 管理 | 后台 | 商品审核详情 |
| `/admin/categories` | 管理 | 后台（ADMIN 菜单） | 品类配置 |

## 2. 接口使用

学生端：

| 接口 | 使用位置 |
|---|---|
| `GET /api/v1/items?keyword&categoryId&mode&priceMin&priceMax&page&size` | 列表、首页（size=6） |
| `GET /api/v1/categories` | 列表筛选、发布表单、品类快捷入口 |
| `GET /api/v1/items/{id}` | 详情、编辑页回填 |
| `GET /api/v1/items/mine?status` | 我的商品 |
| `POST /api/v1/items` | 发布（`submit` 控制草稿/审核） |
| `PATCH /api/v1/items/{id}` | 编辑 |
| `POST /api/v1/items/{id}/publish` | 草稿提交审核 |
| `POST /api/v1/items/{id}/shelf` | 上/下架 |
| `POST /api/v1/conversations`（kind=ITEM） | 详情页“联系物主” |
| `POST /api/v1/files`（purpose=item_image / avatar） | 图片上传、发布页 AI 助手选图 |

管理端：

| 接口 | 使用位置 |
|---|---|
| `GET /api/v1/admin/items?reviewStatus&availability&categoryId&keyword&page&size` | 审核列表 |
| `GET /api/v1/admin/items/{id}` | 审核详情 |
| `POST /api/v1/admin/items/{id}/approve` | 审核通过 |
| `POST /api/v1/admin/items/{id}/reject` | 驳回（原因必填） |
| `POST /api/v1/admin/items/{id}/takedown` | 下架（原因必填） |
| `GET /api/v1/admin/categories` | 品类列表 |
| `POST /api/v1/admin/categories` | 品类新增 |
| `PUT /api/v1/admin/categories/{id}` | 品类编辑保存 |

## 3. 页面设计

### 3.1 商品列表 `/items`

- 筛选栏：
  - 关键字（输入 + 查询按钮，提交后进入 queryKey）；
  - 品类选择（`GET /categories`）；
  - 模式选择：全部 / 出售 / 出租（`mode=sale|rent`）；
  - 价格区间（最低/最高，元录入，仅 `mode` 明确时传给 `priceMin/priceMax`，分提交）。
- 列表：卡片网格（宽屏 3 列、中屏 2 列、窄屏 1 列）+ 底部“加载更多”（内部 page+1，`total` 判满后显示“没有更多了”）。
- 卡片（`ItemCard`，shared）：首图、标题（两行截断）、成色标签（`StatusTag`：几乎全新/九成新/七成新/五成新及以下）、价格行（`forSale` → “¥售价”；`forRent` → “¥x/天”）、物主昵称、可用状态标签：
  - `AVAILABLE` → “可交易”；
  - `OCCUPIED` → “已预约”（灰色）；
  - `RENTING_OUT` → “租出中”（灰色）。
- 交互：点击卡片 → `/items/:id`；`OCCUPIED`/`RENTING_OUT` 卡片可浏览，详情页“联系卖家”按钮禁用（`SOLD` 时禁用）。
- 空状态：“暂无符合条件的商品” + 清除筛选按钮；未认证用户可正常浏览。

### 3.2 商品详情 `/items/:id`

- 数据：`GET /items/{id}`（并行：物主评价聚合由详情内 `owner.rating` 携带）。
- 404：空状态“商品不存在或已下架”（他人不可见非 APPROVED 商品同样 404，不暴露原因）。
- 内容自上而下：
  1. 图片查看器：`images[]` 全量（≤9）横向滑动 + 点击放大（AntD Image）；首图固定。
  2. 标题 + 成色标签 + 可用状态标签 + 发布时间。
  3. 价格区（按启用情况展示）：
     - 出售：售价；
     - 出租：日租、押金、最短/最长租期、服务费（`serviceFeeCents > 0` 时显示金额 + `serviceFeeNote` 说明文案）；
     - 租售皆可时两行并列。
  4. 描述（多行文本）；瑕疵（`flaws`，无则不显示）；配件（`accessories` 标签列表）；动态属性（`attrs` 按 key 以“label: value”列表展示，label 从品类 schema 解析，未知 key 显示 key 本身）。
  5. 物主卡片（`UserCard`）：头像、昵称、评价概览（`owner.rating`：`avgScore` 星 + `count`；null 时显示“暂无评价”）、入口“查看评价” → `/users/{owner.id}/reviews`（10 模块）。
- 操作区（学生端底部固定操作栏 / 管理端详情页右上，按身份 + 状态 + `allowedActions` 渲染）：
  - 非物主：
    - 联系卖家（唯一交易入口，出售/租赁通用）：确认弹窗（“将为你与物主建立商品会话（同一商品仅一个会话）。物主会在会话内发送交易约定（价格/押金/租期、交接安排），双方确认同一版本后商品锁定，款项面交时线下处理。未认证账号将无法联系。”）→ `POST /conversations {kind: ITEM, itemId}`（幂等）→ 成功跳 `/conversations/:id`；失败按 code 提示（`VERIFICATION_REQUIRED` 等）。
    - 次级说明文案：“出售与租赁均在会话内协商，物主发送交易约定，双方确认后线下交接。”
    - `availability` 状态影响：`SOLD` → “联系卖家”禁用；`OCCUPIED`（已占用，存在有效订单）/ `RENTING_OUT`（租出中）→ 入口可用，但物主会话内发送约定时后端返回 `ITEM_OCCUPIED` 提示“商品已被占用”；状态标签按 `StatusTag` 展示（“已预约，暂时无法下单”/“租出中，等归还后可租”/“已售出”）。
    - 举报：打开 `NewCaseModal`（08 §3.1，预填 `kind=CONTENT_REPORT, targetType=ITEM, targetId`）。
  - 物主（本人视角，接口额外返回 `reviewStatus`/`reviewReason`）：
    - 编辑 → `/items/:id/edit`（`OCCUPIED`/`RENTING_OUT`/`SOLD` 禁用 + tooltip“当前状态不可编辑”）；
    - 提交审核（`reviewStatus = DRAFT`）→ `POST /{id}/publish`；
    - 下架（`availability = AVAILABLE`）/ 重新上架（`OFF_SHELF` 且 `APPROVED`）→ `POST /{id}/shelf {on}`；
    - `REJECTED`：页面顶部展示 `reviewReason` 红色横幅。
- 操作成功：刷新详情 + 列表缓存；`CONFLICT`（状态变化）→ toast + 刷新详情，不本地推断。

### 3.3 发布 `/items/new` 与编辑 `/items/:id/edit`

表单分五个区块（页面顶部锚点导航；窄屏 Collapse 折叠）：

**① 基本信息**

| 字段 | 控件 | 规则 |
|---|---|---|
| 标题 `title` | Input | 必填，≤80 |
| 描述 `description` | TextArea | 可选，≤2000 |
| 成色 `conditionGrade` | Select | 必填；LIKE_NEW 几乎全新 / VERY_GOOD 九成新 / GOOD 七成新 / FAIR 五成新及以下 |
| 瑕疵 `flaws` | TextArea | 可选，≤500 |
| 配件 `accessories` | Tags 输入 | 每项 ≤20 个，单个 ≤32 字 |

**② 品类与属性**

- 品类 `categoryId`（Select，必填；切换后重载属性区块与交易方式可用性）。品类行展示：名称、参考价区间（`reference_price`，元，仅参考）、租售开关状态。
- 动态属性：按所选品类 `attributeSchema` 渲染（`text` → Input，`select` → Select(options)；`required` 必填红星）；表单值以 `attrs` 对象提交；未知 key 不允许（前端只生成 schema 内 key）。
- 品类未开启对应交易方式时，④ 中该方式开关禁用并 tooltip“该品类未开放出售/出租”。

**③ 图片**

- `FileUpload` purpose=`item_image`，最多 9 张、单张 ≤5MB；支持删除与排序（上移/下移按钮，顺序即展示顺序，首图为封面）。
- 提交校验：至少 1 张（UI 约束；后端允许空，UI 以“建议至少 1 张”提示但放行）。
- 上传中的图片：提交按钮禁用并提示“图片上传中”。

**④ 租售设置**

| 字段 | 控件 | 规则 |
|---|---|---|
| `forSale` | Switch | 与 `forRent` 至少一个开启 |
| `salePriceCents` | 金额输入（元） | `forSale` 时必填，>0 |
| `forRent` | Switch | 同上 |
| `dailyRentCents` | 金额输入（元） | `forRent` 时必填，>0 |
| `depositCents` | 金额输入（元） | `forRent` 时必填，≥0（0 = 无押金） |
| `minRentDays` / `maxRentDays` | 数字输入 | `forRent` 时 `minRentDays` 必填 ≥1；`maxRentDays` 可选且 ≥ `minRentDays`；上限 30 |
| `serviceFeeCents` | 金额输入（元） | 可选，≥0（租赁归还后的清洁等服务费，明示） |
| `serviceFeeNote` | Input | `serviceFeeCents > 0` 时必填，≤128（如“归还清洁费，归还时支付”） |

- AI 双轨定价入口（12 §3.3）：本区块“AI 价格建议”按钮（品类已选后可用；12 未接入时按钮不显示）。点击打开结果 Drawer，用户确认后回填价格。

**⑤ 预览与提交**

- 预览卡：按 `ItemCard` 样式渲染当前表单值（首图、标题、成色、价格行）。
- 操作栏：保存草稿（`submit=false`）/ 提交审核（`submit=true`）；编辑页同（`PATCH` 后按规则可能回 PENDING）。
- 编辑页顶部提示条：
  - “修改标题、描述、图片、品类、瑕疵、属性、配件将触发重新审核；价格修改不触发”；
  - `OCCUPIED`/`RENTING_OUT`/`SOLD`：整页只读 + “当前状态不可编辑”。
- AI 发布助手入口（12 §3.2）：页面顶部“拍照 AI 生成”卡（12 未接入时不显示）：选 ≤3 张图 + 品类提示 + 补充说明 → 任务完成后把 `title/description/categoryCode/conditionGrade` 写入表单（可修改），并展示 `conditionClues/unknownFields/questions` 提示区。

错误分支（提交时）：

| code | 处理 |
|---|---|
| `VERIFICATION_REQUIRED` | toast + “去认证”按钮 → `/verification` |
| `SANCTION_BLOCKED` | toast（含限制说明）+ 入口 `/sanctions` |
| `VALIDATION_ERROR` | 按 message 提示；schema 校验失败定位到属性字段 |
| `CONFLICT`（编辑状态冲突） | toast + 刷新商品详情后重新回填 |

保存成功 → 跳 `/my/items`（toast 说明当前状态：草稿 / 已提交审核）。

### 3.4 我的商品 `/my/items`

- Tab（与 `GET /items/mine?status` 对应）：全部 / 草稿 `draft` / 待审核 `pending` / 已通过 `approved` / 已驳回 `rejected` / 已下架 `off_shelf` / 预约中 `occupied` / 租出中 `renting_out` / 已售出 `sold`；移动端（<768px）Tab 栏横向可滚动。
- 桌面端：表格（`scroll.x` 横向滚动）。移动端：卡片列表（首图、标题、品类、价格、成色/审核/可用标签行、操作区）；`rejected` 红色展示 `reviewReason`。
- 行操作（按状态可见）：
  - 查看 → `/items/:id`；
  - 编辑 → `/items/:id/edit`（占用/租出/售出禁用）；
  - 提交审核（`DRAFT`）→ `POST /{id}/publish`；
  - 下架（`AVAILABLE` 且 `APPROVED`）/ 上架（`OFF_SHELF` 且 `APPROVED`）→ `POST /{id}/shelf`。
- 操作后刷新当前 Tab；列表在窗口聚焦时重取。

### 3.5 管理端商品审核 `/admin/items`

- 筛选栏：`reviewStatus`（ALL/DRAFT/PENDING/APPROVED/REJECTED）、`availability`、`categoryId`、`keyword`。
- 表格列：商品（首图缩略 + 标题）、物主（昵称）、品类、售价、日租、审核状态、可用状态、创建时间、发布时间、操作。
- 行操作：
  - 详情 → `/admin/items/:id`；
  - 通过（`PENDING` 可见）：确认 Modal → `approve`；
  - 驳回（`PENDING` 可见）：`ReasonModal`（必填）→ `reject`；
  - 下架（`APPROVED` 且 `availability = AVAILABLE` 可见）：`ReasonModal` → `takedown`；`OCCUPIED`/`RENTING_OUT` 点击后后端 `CONFLICT` → toast“商品处于交易中，请走案件处理”。
- 成功后刷新列表；toast 说明（通知物主 / 已记审计）。

### 3.6 管理端商品详情 `/admin/items/:id`

- 数据：`GET /admin/items/{id}`（学生端字段 + 物主信息 + 审核信息 + 关联订单数）。
- 分区（Tabs）：
  1. 商品信息：图片全量（放大预览）、标题、描述、瑕疵、配件、属性、成色、价格与租期、服务费说明。
  2. 物主：用户名、昵称、认证状态、联系入口（无，后台不代发消息）。
  3. 审核信息：`reviewStatus`、`reviewReason`、审核人/时间、可用状态、关联订单数。
  4. AI 内容审核（12 §3.6）：独立区块，“AI 内容检查”按钮 + 结果展示（风险类型、命中内容、建议动作、置信度）；区块与操作区物理分离，注明“AI 建议仅供复核参考”。
- 操作区（右上）：通过 / 驳回（原因）/ 下架（原因），可见性与规则同列表行操作；操作后刷新。

### 3.7 品类配置 `/admin/categories`

- 列表（表格）：名称、code、排序、出售开关、出租开关、参考售价区间（元）、参考日租区间（元）、更新时间、操作（编辑）。
- 右上“新增品类”：打开同一 Drawer 的新增模式。
- 编辑/新增 Drawer（宽 720px）表单：

| 字段 | 控件 | 规则 |
|---|---|---|
| `name` | Input | 新增必填，≤64；编辑不可改 |
| `code` | Input | 新增必填，大写英文/数字/下划线，2–32 位，唯一；编辑不可改 |
| `sort` | 数字 | ≥0 |
| `saleEnabled` / `rentalEnabled` | Switch | — |
| 参考价 `referencePrice` | 两组金额区间（元） | 可留空 |
| 属性 schema | 行编辑器 | 每行：key（英文标识，唯一）、label、type（text/select）、options（select 时 tags）、required；支持增删行、上下移动 |
| 交接模板 `handoverTemplate` | 行列表编辑器 | 检查项文案数组，增删、上下移动 |

- 保存前预览：按当前 schema 渲染一遍发布表单的属性区（只读预览），提示“保存后影响发布表单与求租属性字段”。
- 页面提示条：“品类修改只影响后续行为；已生成订单、交接单与求租使用快照，不受影响。”
- 保存：新增 `POST /admin/categories`；编辑 `PUT /admin/categories/{id}` → 成功刷新列表 + 清除学生端 `categories` 缓存（跨端经重新拉取生效）。

## 4. 验收点

- 未认证可浏览列表/详情，发布与联系被 `VERIFICATION_REQUIRED` 拦截并给出认证入口。
- 动态表单严格跟随品类 schema：必填校验、select 取值限制、品类切换重载；未知属性 key 不进入提交体。
- 发布：草稿可反复编辑；提交审核进入 PENDING；另一账号搜索可见（APPROVED 后）。
- 改价格不重审（状态保持）；改标题/图片/品类/瑕疵/属性/配件 → 回 PENDING，已有订单金额与快照不变。
- `OCCUPIED`/`RENTING_OUT`/`SOLD`：不能编辑、不能下架（后端冲突时页面刷新展示真实状态）；列表卡片状态标签正确。
- 我的商品各 Tab 与 `status` 参数一一对应；驳回原因展示在卡片与详情页。
- 管理端：通过/驳回/下架操作即时反映到学生端（重取可见）；驳回与下架原因必填；交易中的商品下架被拒并提示走案件。
- 品类 schema 修改保存后，发布表单立即按新 schema 渲染；已有商品与订单不受影响。
- AI 入口（12 未接入时）不显示按钮，表单完整可用；接入后 AI 结果为草稿可修改，失败不阻塞手工发布。
