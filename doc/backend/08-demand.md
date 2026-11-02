# 校循环 AI 后端 · 08 求租与匹配模块

模块包 `com.educycle.demand`。职责：求租需求发布、审核、有效期管理、规则匹配候选商品、求租联系（任何认证用户可直接沟通）与成交联动。

边界：根据 catalog 的真实可用商品推荐；不直接创建虚拟库存；候选不锁定物品，物主发送约定时由 05 重新校验，双方确认同一修订后占用。

## 1. 数据表（db/schema.sql）

```sql
create table rental_demand (
    id                   bigint generated always as identity primary key,
    publisher_id         bigint not null references app_user(id),
    category_id          bigint not null references category(id),
    title                varchar(80) not null,
    purpose              text not null default '',
    start_date           date not null,
    return_date          date not null,
    max_daily_rent_cents bigint not null,
    required_attrs       jsonb not null default '{}',
    deposit_budget_cents bigint,
    meeting_place_id     bigint references meeting_place(id),
    status               varchar(16) not null default 'PENDING',
    review_reason        varchar(255),
    reviewed_by          bigint references app_user(id),
    reviewed_at          timestamptz,
    expires_at           timestamptz not null,
    resolved_at          timestamptz,
    created_at           timestamptz not null default now(),
    updated_at           timestamptz not null default now(),
    constraint ck_demand_status check (status in ('DRAFT','PENDING','ACTIVE','RESOLVED','CLOSED','EXPIRED')),
    constraint ck_demand_range check (return_date > start_date),
    constraint ck_demand_budget check (max_daily_rent_cents > 0)
);
create index idx_demand_list on rental_demand (category_id, status, expires_at);
create index idx_demand_publisher on rental_demand (publisher_id, status);

-- 会话记录来源需求（conversation 表在 04；联系求租者）
alter table conversation add column source_demand_id bigint references rental_demand(id);
create index idx_conversation_demand on conversation (source_demand_id);
-- 求租沟通会话：kind=DEMAND，无商品，来源需求必填；同一需求同一两人唯一
create unique index uk_conv_demand on conversation (source_demand_id, participant1_id, participant2_id)
    where kind = 'DEMAND';

-- 求租联系：一个（需求, 联系人）一条，只承载一笔成交
create table demand_contact (
    id              bigint generated always as identity primary key,
    demand_id       bigint not null references rental_demand(id),
    owner_id        bigint not null references app_user(id),   -- 联系人（认证用户）
    item_id         bigint references item(id),                  -- 联系时可选带上的商品
    conversation_id bigint not null references conversation(id),
    status          varchar(12) not null default 'OPEN',   -- OPEN / ORDERED / CLOSED
    order_id        bigint references trade_order(id),      -- 成交后回填
    created_at      timestamptz not null default now(),
    constraint uk_contact_demand_owner unique (demand_id, owner_id),
    constraint ck_contact_status check (status in ('OPEN','ORDERED','CLOSED'))
);
create index idx_contact_demand on demand_contact (demand_id, status);
```

字段说明：

- `required_attrs`：必要规格，key 必须来自品类 `attribute_schema`；匹配时“描述中的未知属性不能默认为满足要求”——商品 `attrs` 中缺失该 key 视为不满足。
- `expires_at`：有效期 = `return_date + 7 天`（创建时计算）；定时任务（01）将过期的 ACTIVE 需求置 EXPIRED。
- 状态流转：DRAFT →（提交）PENDING →（通过）ACTIVE → RESOLVED / CLOSED / EXPIRED；PENDING →（驳回）DRAFT（`reviewReason` 落库，可修改后重新提交）；ACTIVE →（发布者修改）PENDING 重新审核。
- `demand_contact`：认证用户在求租墙/详情主动联系求租者的记录；`uk_contact_demand_owner` 保证一个人对一条需求只有一条记录/一个会话，不同联系人各自独立。`item_id` 可选：联系时可不带商品先沟通。状态：OPEN 已联系 / ORDERED 该联系人成交 / CLOSED 需求已由其他人解决。
- `conversation.source_demand_id`：会话来源需求；`kind=DEMAND` 为求租沟通会话（`item_id` 为可选优先商品；约定在同一会话内选商品），`kind=ITEM` 为商品会话（商品咨询进入）。需求结束后仍可聊天，但不能再发起约定。
- 由需求创建的订单在 `trade_order.source_demand_id` 留痕；订单完成时自动联动需求结束（§3.3）。

## 2. 接口

### 2.1 学生端

#### GET /api/v1/demands — 需求列表
- 查询参数：`categoryId`、`keyword`（title/purpose ILIKE）、`page`、`size`
- 过滤：`status = ACTIVE` 且 `expires_at > now()`。
- 响应：`{items:[{id, title, categoryId, categoryName, startDate, returnDate, maxDailyRentCents, requiredAttrs, publisher:{id,nickname, avatarFileId}}], ...}`

#### POST /api/v1/demands — 发布需求
- 请求：`{title, purpose, categoryId, startDate, returnDate, maxDailyRentCents, requiredAttrs, depositBudgetCents?, meetingPlaceId?, meetingPlaceText?≤40, submit?}`（面交点偏好二选一，id 优先）
- 响应：201 `{id, status}`
- 规则：需认证通过且账号未被暂停（发布能力，见 [06 §3.1](06-governance.md)）；`return_date > start_date` 且 `start_date ≥ 今天`；`requiredAttrs` 的 key 必须属于品类属性定义；限流 DEMAND_CREATE（用户键，默认 0=不限）；`submit=true` 进入 PENDING，否则 DRAFT。

#### GET /api/v1/demands/mine — 我的需求
- 查询参数：`status`（all|draft|pending|active|resolved|closed|expired）
- 响应：列表 + `reviewReason`。

#### GET /api/v1/demands/{id} — 需求详情
- 响应：列表字段 + `purpose`、`meetingPlaceId`、`meetingPlaceText`、`meetingPlaceName`（展示值：自定义文本优先，否则平台面交点名称）、`depositBudgetCents`、`expiresAt`、`status`。

#### PATCH /api/v1/demands/{id} — 修改需求（发布者）
- 发布者身份 + 发布能力（认证通过且未暂停）；仅 DRAFT（含被驳回退回的）/ ACTIVE 可修改；修改 ACTIVE 需求回到 PENDING 重新审核（内容变化可能影响匹配）；修改 DRAFT 保持 DRAFT，由提交接口进入审核。

#### POST /api/v1/demands/{id}/submit — 提交审核（发布者）
- 发布者身份 + 发布能力（认证通过且未暂停）；仅 DRAFT → PENDING，同时清空 `reviewReason`；重新校验与发布相同（日期、属性 key）；通知后台。
- 被驳回的需求修改后通过此接口重新提交，形成完整的“驳回 → 修改 → 重新提交”路径。

#### POST /api/v1/demands/{id}/close — 关闭需求（发布者）
- ACTIVE/PENDING → CLOSED；`RESOLVED` 使用同接口的 `{resolved: true}` 参数表达“已满足并解决”。

#### GET /api/v1/users/{id}/demands — 公开用户主页求租
- 查询参数 `page/size`；返回该发布者 `ACTIVE` 且未过期的求租分页（`ListItem` 同求租墙）。

#### GET /api/v1/demands/{id}/matches — 候选商品（规则匹配）
- 响应：

```json
{
  "candidates": [
    {
      "itemId": "88", "title": "黑色西装 M 码（九成新）", "images": ["501"],
      "dailyRentCents": 600, "depositCents": 1000,
      "matchReasons": ["品类一致（面试正装）", "尺码 M 满足要求", "日租 6 元在预算内"],
      "unmet": ["押金 10 元 高于预算 8 元（仅提示，不拦截）"]
    }
  ],
  "count": 3
}
```

- 规则（硬性条件，不放宽凑数）：
  1. 本校、`review_status = APPROVED`、启用出租（`for_rent = true`）。
  2. 无有效占用（`availability IN ('AVAILABLE')`；OCCUPIED/RENTING_OUT 不进候选）。
  3. `daily_rent_cents ≤ max_daily_rent_cents`；`rentDays = return_date - start_date` 在商品 `minRentDays`/`maxRentDays` 范围内（如有）。
  4. `required_attrs` 逐项满足（缺失视为不满足）。
  - 预算外的软条件（押金超预算、面交点不一致）进入 `unmet` 提示，不作为过滤。
- 排序：属性吻合度 → 日租升序 → 上架时间降序。AI 辅助排序见 [10](10-ai.md)（DEMAND_MATCHING 流程在本候选集内重排，结果可追溯）。
- 点击候选或发起咨询不会自动把需求置为已解决。

#### POST /api/v1/demands/{id}/contact — 联系求租者（任何认证用户）
- 请求：`{itemId?, message?≤500}`；`itemId` 可选。
- 响应：201 新建会话 / 200 已有联系记录（幂等）：`{conversationId, contactId}`
- 校验顺序：
  1. 登录 + 认证通过 + 账号未停用（`VERIFICATION_REQUIRED` / `SANCTION_BLOCKED`）
  2. 需求存在、ACTIVE、未过期（否则 `DEMAND_NOT_ACTIVE`，文案区分已成交/已关闭/已过期）
  3. 需求发布者 ≠ 我（否则 `VALIDATION_ERROR`“不能联系自己的求租”）
  4. 若带 `itemId`：商品存在、`ownerId = 我`、`APPROVED`、`forRent = true`、`AVAILABLE`（不要求同品类；否则 `FORBIDDEN` / `ITEM_NOT_AVAILABLE` / `ITEM_OCCUPIED`）
  5. 已有 `demand_contact(demand, owner)` → 返回原会话（幂等）；本次带 `itemId` 时只更新联系记录的商品（不新建会话）
  6. 建/复用 `DEMAND` 会话（同一需求同两人唯一，无会话商品，可先聊）；带商品只记录为联系意向，不改变会话类型，均写入 `source_demand_id`
  7. 建 `demand_contact`（OPEN）→ 可选写入首条消息 → 通知求租者（`DEMAND_CONTACT`）：带商品“XX 想用《商品》联系你的求租”，不带商品“XX 联系了你的求租”

#### GET /api/v1/demands/{id}/contacts — 需求回应列表
- 权限：需求发布者、后台。
- 响应：`[{id, owner:{id, nickname, avatarFileId}, item:{id, title, image, dailyRentCents}|null, conversationId, status: OPEN|ORDERED|CLOSED, orderId|null, createdAt}]`（`item` 为联系时可选带上的商品，先沟通未选商品时为 null）

### 2.2 管理端（REVIEWER 或 ADMIN）

| 接口 | 说明 |
|---|---|
| `GET /admin/demands?status&page` | 需求列表（含驳回原因） |
| `POST /admin/demands/{id}/approve` | PENDING → ACTIVE；通知发布者；记审计 |
| `POST /admin/demands/{id}/reject` | `{reason}` → PENDING → DRAFT，`reviewReason` 落库，通知发布者（含原因）；记审计 |
| `POST /admin/demands/{id}/close` | 管理员关闭（违规/过期未清）；记审计 |
| `GET /api/v1/demands/{id}/contacts` | 该需求联系人列表（后台可读，见 §2.1） |

> 驳回处理：需求退回 DRAFT 并记录 `reviewReason`（学生端“我的需求”可见原因），发布者 PATCH 修改后调用 submit 重新进 PENDING。

## 3. 核心逻辑

- 匹配查询为单条 SQL（join item，条件即 §2.1 硬条件），候选集上限 50 条；AI 排序只在候选集内进行。
- 发起约定时携带 `sourceDemandId`（或会话已绑定来源需求），05 校验需求为 ACTIVE、未过期且发布者为买方；需求已结束 → `DEMAND_NOT_ACTIVE`（文案区分已成交/已过期）。
- 联系不要求带商品：统一建立 `DEMAND` 求租沟通会话；`itemId` 仅作为联系意向记录。发起约定时在会话内选择商品，订单的 `source_conversation_id` 指向该 `DEMAND` 会话，商品通过 `trade_order.item_id` 落单。
- 一个联系人对一条需求只有一个联系记录与一个 `DEMAND` 会话（`uk_contact_demand_owner`）；同一需求内的沟通、约定、订单都在这一个会话里，不再新建商品会话。点击候选/联系不会改变需求状态。
- 正向匹配：发布者从匹配候选「联系协商」时创建/复用 `DEMAND` 会话（`kind=DEMAND`，携带 `sourceDemandId` 与 `itemId` 作为优先商品）；若同一需求同一物主已有反向联系会话，则复用同一会话并更新优先商品，不新建 `ITEM` 会话。

### 3.1 需求结束联动（订单 COMPLETED 且来源需求非空）

`TradeCompletionService` 完成订单后同事务调用 `DemandCompletionPort.onOrderCompleted`：

1. 需求 → `RESOLVED`，`resolved_at = now`
2. 该需求下：成交联系人的 `demand_contact` → `ORDERED` 并回填 `order_id`；其他联系人 → `CLOSED`
3. 通知其他联系人：`DEMAND_RESOLVED`（“该求租已结束”）
4. 返回其他联系人会话，05 将其中**未终态订单**（含待确认约定）→ `CANCELLED`（原因“求租已成交”），释放占用、商品恢复 AVAILABLE、写 `ORDER_CANCELLED` 事件并通知双方
5. 在受影响会话写入系统消息说明原因；会话仍可正常聊天，但不能再发起约定

## 4. 验收点

- 候选商品全部真实存在、无有效占用、满足全部硬性条件；无匹配时明确返回空列表，不放宽条件。
- 未知属性不视为满足（required_attrs 缺失 → 不进入候选）。
- 点击候选、发起咨询不改变需求状态；过期由定时任务处理并通知。
- 任何认证用户在求租墙点「联系」→ 直接沟通（`itemId` 可选，仅记录意向）→ 求租沟通会话建立，求租者收到通知；重复点击返回原会话，不重复创建。
- 非本人商品、不可租商品、非 ACTIVE 需求、自己的需求 → 明确报错。
- 任何认证用户都可联系求租者：统一建立求租沟通会话；带商品只记录意向，后续在会话内选商品发起约定。
- 多个联系人可分别联系同一需求，各自独立会话；同一需求同一两人只建一个求租沟通会话。
- 先沟通后选商品：仍在同一求租沟通会话内完成，成交后需求联动可追溯；联系记录回填实际商品。
- 任一订单完成 → 需求「已解决」，其余会话显示结束横幅、不能再发约定、其他联系人收到通知；其余会话仍可正常聊天。
- 订单详情可回溯来源需求。
- 未认证用户不能发布需求；驳回需求可修改后重新提交。
