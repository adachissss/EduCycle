# 校循环 AI 后端 · 05 交易模块（订单、占用、交接、款项）

模块包 `com.educycle.trade`。职责：租售订单、下单快照、物品占用、预约变更、交接单、归还、款项声明与确认、完成条件判定、异常关闭。

边界：**交易状态的唯一入口**。所有订单阶段变更、占用释放、完成判定都在本模块事务内完成；messaging 只留痕、governance 只登记争议与限制、ledger 只记账，均不自行改订单状态。

## 1. 数据表（db/schema.sql）

```sql
create table trade_order (
    id                    bigint generated always as identity primary key,
    order_no              varchar(32) not null,
    buyer_id              bigint not null references app_user(id),
    owner_id              bigint not null references app_user(id),
    item_id               bigint not null references item(id),
    source_demand_id      bigint,
    order_type            varchar(8) not null,
    stage                 varchar(20) not null default 'PENDING_RESPONSE',
    dispute_flag          boolean not null default false,
    unit_price_cents      bigint not null,
    rent_days             smallint,
    base_rent_cents       bigint,
    deposit_cents         bigint not null default 0,
    start_date            date,
    return_due_date       date,
    meeting_place_id      bigint references meeting_place(id),
    meeting_time          timestamptz,
    return_meeting_place_id bigint references meeting_place(id),
    return_meeting_time   timestamptz,
    snapshot              jsonb not null,
    idempotency_key       varchar(64) not null,
    response_deadline_at  timestamptz not null,
    accepted_at           timestamptz,
    handover_at           timestamptz,
    returned_at           timestamptz,
    completed_at          timestamptz,
    cancelled_at          timestamptz,
    cancel_reason         varchar(255),
    cancelled_by          bigint references app_user(id),
    abnormal_closed_at    timestamptz,
    abnormal_reason       text,
    abnormal_details      jsonb,
    created_at            timestamptz not null default now(),
    updated_at            timestamptz not null default now(),
    constraint uk_order_no unique (order_no),
    constraint uk_order_idempotency unique (buyer_id, idempotency_key),
    constraint ck_order_type check (order_type in ('SALE','RENTAL')),
    constraint ck_order_stage check (stage in ('PENDING_RESPONSE','AWAITING_HANDOVER','RENTING','AWAITING_RETURN','AWAITING_SETTLEMENT','COMPLETED','CANCELLED','ABNORMAL_CLOSED')),
    constraint ck_order_parties check (buyer_id <> owner_id),
    constraint ck_order_unit_price check (unit_price_cents > 0),
    constraint ck_order_deposit check (deposit_cents >= 0),
    constraint ck_order_rent check (not (order_type = 'RENTAL') or (
        rent_days is not null and rent_days between 1 and 30
        and start_date is not null and return_due_date is not null
        and return_due_date > start_date
        and base_rent_cents is not null and base_rent_cents >= 0))
);
create index idx_order_buyer on trade_order (buyer_id, created_at desc);
create index idx_order_owner on trade_order (owner_id, created_at desc);
create index idx_order_stage_deadline on trade_order (stage, response_deadline_at);
create index idx_order_item on trade_order (item_id, created_at desc);

create table item_occupancy (
    item_id     bigint primary key references item(id),
    order_id    bigint not null unique references trade_order(id),
    occupied_at timestamptz not null default now(),
    released_at timestamptz
);

create table order_event (
    id         bigint generated always as identity primary key,
    order_id   bigint not null references trade_order(id),
    event_type varchar(32) not null,
    from_stage varchar(20),
    to_stage   varchar(20),
    actor_id   bigint references app_user(id),
    reason     varchar(255),
    details    jsonb,
    created_at timestamptz not null default now()
);
create index idx_order_event_order on order_event (order_id, created_at);

create table order_change (
    id            bigint generated always as identity primary key,
    order_id      bigint not null references trade_order(id),
    change_type   varchar(20) not null,
    proposal      jsonb not null,
    proposed_by   bigint not null references app_user(id),
    status        varchar(12) not null default 'PENDING',
    response_note varchar(255),
    responded_by  bigint references app_user(id),
    responded_at  timestamptz,
    created_at    timestamptz not null default now(),
    constraint ck_change_type check (change_type in ('CANCEL','RESCHEDULE','RETURN_SCHEDULE','AMOUNT_ADJUST')),
    constraint ck_change_status check (status in ('PENDING','ACCEPTED','REJECTED','WITHDRAWN'))
);
create unique index uk_change_pending on order_change (order_id, change_type) where status = 'PENDING';
create index idx_change_order on order_change (order_id, created_at desc);

create table handover_record (
    id            bigint generated always as identity primary key,
    order_id      bigint not null references trade_order(id),
    kind          varchar(10) not null,
    revision      int not null default 1,
    submitted_by  bigint not null references app_user(id),
    checklist     jsonb not null default '[]',
    flaws         text not null default '',
    accessories   jsonb not null default '[]',
    note          text not null default '',
    item_state    varchar(12),
    status        varchar(12) not null default 'SUBMITTED',
    created_at    timestamptz not null default now(),
    constraint uk_handover_revision unique (order_id, kind, revision),
    constraint ck_handover_kind check (kind in ('SALE','RENT_OUT','RETURN')),
    constraint ck_handover_status check (status in ('SUBMITTED','CONFIRMED','SUPERSEDED')),
    constraint ck_handover_item_state check (item_state is null or item_state in ('AVAILABLE','OFF_SHELF'))
);
create index idx_handover_order on handover_record (order_id, kind, revision);

create table handover_confirmation (
    id           bigint generated always as identity primary key,
    handover_id  bigint not null references handover_record(id),
    user_id      bigint not null references app_user(id),
    confirmed_at timestamptz not null default now(),
    constraint uk_handover_confirm unique (handover_id, user_id)
);

create table fund_record (
    id              bigint generated always as identity primary key,
    order_id        bigint not null references trade_order(id),
    fund_type       varchar(16) not null,
    payer_id        bigint not null references app_user(id),
    payee_id        bigint not null references app_user(id),
    amount_cents    bigint not null,
    settlement      varchar(16) not null default 'OFFLINE',
    due_context     varchar(16) not null default 'AT_HANDOVER',
    against_fund_id bigint references fund_record(id),
    note            text not null default '',
    disputed        boolean not null default false,
    created_by      bigint references app_user(id),
    created_at      timestamptz not null default now(),
    constraint ck_fund_type check (fund_type in ('SALE_PAYMENT','RENT','DEPOSIT','DEPOSIT_RETURN','SERVICE_FEE','ADJUSTMENT')),
    constraint ck_fund_settlement check (settlement in ('CASH','QR_DIRECT','OFFLINE','DEPOSIT_OFFSET')),
    constraint ck_fund_due check (due_context in ('AT_HANDOVER','AT_RETURN')),
    constraint ck_fund_amount check (amount_cents >= 0),
    constraint ck_fund_parties check (payer_id <> payee_id)
);
create index idx_fund_order on fund_record (order_id);

create table fund_confirmation (
    id         bigint generated always as identity primary key,
    fund_id    bigint not null references fund_record(id),
    user_id    bigint not null references app_user(id),
    state      varchar(12) not null,
    note       text not null default '',
    created_at timestamptz not null default now(),
    updated_at timestamptz not null default now(),
    constraint uk_fund_confirm unique (fund_id, user_id),
    constraint ck_fund_confirm_state check (state in ('DECLARED','CONFIRMED'))
);
```

关键字段说明：

- `order_no`：`OD` + 17 位时间戳 + 3 位随机数字，服务端生成，唯一约束冲突时重试。
- `source_demand_id` 不加外键（`rental_demand` 在 V5 创建，晚于本表），创建订单时服务层校验需求存在、属于当前用户且状态 ACTIVE。
- `snapshot`（下单快照，不被后续商品编辑覆盖）：

```json
{
  "title": "黑色西装 M 码（九成新）", "images": ["501", "502"],
  "description": "...", "conditionGrade": "VERY_GOOD", "flaws": "左袖轻微磨痕",
  "accessories": ["衣架"], "category": { "code": "FORMAL_WEAR", "name": "面试正装" },
  "attrs": { "size": "M", "color": "黑" },
  "forSale": true, "salePriceCents": 8000, "forRent": true, "dailyRentCents": 600,
  "depositCents": 1000, "minRentDays": 1, "maxRentDays": 7,
  "serviceFeeCents": 300, "serviceFeeNote": "归还清洁费，归还时支付",
  "owner": { "id": "3", "nickname": "小红", "avatarFileId": null },
  "notice": { "title": "校园租售平台交易与租赁须知", "content": "...", "publishedAt": "2026-10-01T00:00:00Z" }
}
```

- `order_change.proposal` 按类型：
  - CANCEL：`{reason}`
  - RESCHEDULE：`{meetingPlaceId, meetingTime}`
  - RETURN_SCHEDULE：`{returnDate, returnMeetingPlaceId, returnMeetingTime, note?}`
  - AMOUNT_ADJUST：`{fundType: ADJUSTMENT|SERVICE_FEE|DEPOSIT_RETURN, amountCents, payerId, payeeId, settlement, note, againstFundId?}`
- `handover_record.checklist`：`[{label, result: OK|BAD|NA, note?}]`；照片/短视频经 `file_attachment`（`handover_photo` / `handover_video`，`business_id` 为交接单 ID）。
- 款项“已结清”判定：付款方有 `DECLARED` 行、收款方有 `CONFIRMED` 行、`disputed = false`。任一行的声明/确认都可在界面查询，单方声明永远不等于结清。
- 押金抵扣：`ADJUSTMENT` 或 `DEPOSIT_RETURN` 的 `settlement = DEPOSIT_OFFSET` 且 `against_fund_id` 指向押金款项；同一笔押金不能同时按线下支付与押金抵扣重复结算（结构上每笔款项只有一个 settlement）。

## 2. 订单状态机

业务阶段（stage）、争议标记（dispute_flag）、款项确认状态分开存储；“逾期”由 `return_due_date` 与阶段计算展示，不替换阶段。

### 2.1 出售订单

```mermaid
stateDiagram-v2
    [*] --> PENDING_RESPONSE: 创建并占用
    PENDING_RESPONSE --> AWAITING_HANDOVER: 物主接受
    PENDING_RESPONSE --> CANCELLED: 撤回 / 拒绝 / 超时
    AWAITING_HANDOVER --> AWAITING_SETTLEMENT: 出售交接双方确认
    AWAITING_HANDOVER --> CANCELLED: 双方取消且无未处理交付或资金问题
    AWAITING_SETTLEMENT --> COMPLETED: 全部款项结清且无争议
    AWAITING_HANDOVER --> ABNORMAL_CLOSED: 管理员异常关闭
    AWAITING_SETTLEMENT --> ABNORMAL_CLOSED: 管理员异常关闭
```

- 进入 AWAITING_SETTLEMENT：SALE 交接单双方确认。
- 完成条件：SALE 交接单 CONFIRMED + 订单全部款项结清 + `dispute_flag = false`。若付款先结清、交接后确认，可在同一事务内直接推进到 COMPLETED。
- 完成后：商品 → SOLD，释放占用，提示双方评价。商品不重新上架。

### 2.2 租赁订单

```mermaid
stateDiagram-v2
    [*] --> PENDING_RESPONSE: 提交约定（不占用、无款项行）
    PENDING_RESPONSE --> AWAITING_HANDOVER: 物主接受（占用商品、生成约定款项）
    PENDING_RESPONSE --> CANCELLED: 撤回 / 拒绝 / 超时
    AWAITING_HANDOVER --> RENTING: 租出交接确认且 AT_HANDOVER 款项结清
    AWAITING_HANDOVER --> CANCELLED: 双方取消且无未处理交付或资金问题
    RENTING --> AWAITING_RETURN: 归还预约双方确认
    AWAITING_RETURN --> AWAITING_SETTLEMENT: 归还交接双方确认
    RENTING --> AWAITING_SETTLEMENT: 归还交接双方确认
    AWAITING_SETTLEMENT --> COMPLETED: 全部款项结清且押金等式成立且无争议
    RENTING --> ABNORMAL_CLOSED: 管理员异常关闭
    AWAITING_RETURN --> ABNORMAL_CLOSED: 管理员异常关闭
```

- 创建（PENDING_RESPONSE）：商品保持 AVAILABLE（可继续被下单/再约定），无款项行、无订单会话（会话沿用商品会话，见 §3.4）；`response_deadline_at` 后仍未响应 → 自动 CANCELLED。
- 物主接受：占用商品 + 生成约定款项（见 §3.7），进入 AWAITING_HANDOVER。
- 进入 RENTING：RENT_OUT 交接单双方确认 + `due_context = AT_HANDOVER` 的款项（租金、押金、服务费）全部结清；0 元押金显示“无需收取”，无款项行。
- 归还预约：RETURN_SCHEDULE 变更双方确认后进入 AWAITING_RETURN，更新归还日期与归还面交信息。
- 进入 AWAITING_SETTLEMENT：RETURN 交接单双方确认（物主提交时必须填写 `item_state`）。
- 完成条件：RETURN 交接单 CONFIRMED + 订单全部款项结清 + 押金等式成立 + `dispute_flag = false`。
- 押金等式（`deposit_cents > 0` 时）：

```
已确认 DEPOSIT_RETURN 金额合计 + 已确认（settlement = DEPOSIT_OFFSET 且 against 押金）的 ADJUSTMENT 金额合计 == deposit_cents
```

不满足时不完成，提示差额需协商（新增调整款项并确认）。
- 完成后：释放占用；商品按 RETURN 交接单的 `item_state` 恢复 AVAILABLE 或保持 OFF_SHELF（待清洁/维修）；归还预约待对方确认时仍为 RENTING，不伪装成已实际归还。
- 押金为 0：无押金款项行，无需退还记录，仍须完成归还检查。

### 2.3 异常关闭

管理员在任一非终态阶段执行（实物遗失、交易无法恢复等人工处理）。必须记录物品去向、双方资金说明、处置理由；不改变任何未结款项的确认状态，不视为替任何一方确认到账或承认责任。效果：stage → ABNORMAL_CLOSED、释放占用、商品置 `itemAvailability`（默认 OFF_SHELF）、事件 + 通知 + 审计。异常关闭不计入正常完成单量。

## 3. 接口

### 3.1 试算与创建

#### POST /api/v1/orders/quote — 金额试算（登录，需认证）
- 请求（出售）：`{itemId, orderType: "SALE", meetingPlaceId, meetingTime}`
- 请求（租赁）：`{itemId, orderType: "RENTAL", startDate, rentDays, meetingPlaceId, meetingTime}` → `RENTAL_NEGOTIATION_REQUIRED`（租赁走商品会话约定试算，见 §3.4）
- 响应：

```json
{
  "unitPriceCents": 600,
  "rentDays": 2,
  "baseRentCents": 1200,
  "depositCents": 1000,
  "fees": [{ "type": "SERVICE_FEE", "amountCents": 300, "note": "归还清洁费，归还时支付" }],
  "dueAtHandoverCents": 2200,
  "dueAtReturnCents": 300,
  "returnDueDate": "2026-10-27",
  "item": { "title": "黑色西装 M 码（九成新）", "images": ["501"], "conditionGrade": "VERY_GOOD", "flaws": "左袖轻微磨痕" },
  "notice": { "title": "校园租售平台交易与租赁须知", "publishedAt": "2026-10-01T00:00:00Z" }
}
```

- 金额分两段展示，与款项 `due_context` 一致：`dueAtHandoverCents` = 租金 + 押金 + AT_HANDOVER 款项（上例 1200 + 1000 = 2200）；`dueAtReturnCents` = AT_RETURN 款项（上例归还清洁费 300）。两段合计才是订单全部应付，页面必须分开标注收取时点，不得合并成单一“应付总额”。
- 规则：金额全部由服务端按商品当前价格计算，不信前端传入的总价；校验 `startDate ≥ 今天（Asia/Shanghai）`、`1 ≤ rentDays ≤ 30`、不低于品类/商品的 `minRentDays`、不高于 `maxRentDays`（如有）；商品不可交易时返回 `ITEM_OCCUPIED` / `ITEM_NOT_AVAILABLE`；面交点必须为有效面交点。
- 试算不落库；创建订单时服务端重算，与前端 `expectedTotals` 不一致返回 `QUOTE_CHANGED`（details 带最新试算值），要求用户重新确认。

#### POST /api/v1/orders — 创建订单（登录，需认证）
- 请求：试算字段 + `expectedTotals {dueAtHandoverCents, dueAtReturnCents, depositCents, baseRentCents?}` + `idempotencyKey` + `sourceDemandId?`
- 响应：201 `{id, orderNo, stage: "PENDING_RESPONSE", responseDeadlineAt}`
- 前置校验（按序）：
  1. 幂等：`(buyer_id, idempotency_key)` 已存在 → 内容一致返回原订单，不一致 `DUPLICATE_CLIENT_KEY`。
  2. 认证通过（`VERIFICATION_REQUIRED`）；禁新单处罚（`SANCTION_BLOCKED`）。
  3. 仅出售（`orderType = RENTAL` → `RENTAL_NEGOTIATION_REQUIRED`，走 §3.4 约定）；物主不能对自己的商品下单（VALIDATION_ERROR）；限流 ORDER_CREATE（用户键，默认 0=不限）。
  4. 待响应订单数 < 3（`PENDING_ORDER_LIMIT`）。
- 事务内（锁顺序：**先订单行、后商品行**，与 §4.1 全局规则一致）：
  1. 重算金额与 `expectedTotals` 比对（不一致 `QUOTE_CHANGED`）。
  2. 插入订单行（`response_deadline_at = now() + 30 分钟`配置值、写入快照）——插入即持有订单行锁，幂等键唯一约束在此生效。
  3. `SELECT ... FOR UPDATE` 锁商品行，重查审核状态、交易方式、`availability = AVAILABLE`。
  4. 插入 `item_occupancy`；商品 `availability → OCCUPIED`。
  5. 按快照生成款项：`SALE_PAYMENT`（buyer→owner，货款，AT_HANDOVER）。
  6. 创建订单会话（04）、事件 ORDER_CREATED、通知物主。
  7. 任一步失败全部回滚（订单行一并回滚）；`item_occupancy` 唯一约束冲突 → `ITEM_OCCUPIED`。

### 3.2 查询

#### GET /api/v1/orders — 订单列表
- 查询参数：`tab`（bought|sold|rented|rented_out，按当前用户角色映射）、`stage?`、`page`、`size`
- 响应：`{items:[{id, orderNo, orderType, stage, disputeFlag, itemTitle, itemImage, counterparty:{id,nickname}, totalCents, createdAt, updatedAt}], ...}`

#### GET /api/v1/orders/{id} — 订单详情（仅参与者、后台）
- 响应示例：

```json
{
  "id": "1001", "orderNo": "OD20261020120000000123",
  "orderType": "RENTAL", "stage": "AWAITING_HANDOVER", "disputeFlag": false,
  "item": { "id": "88", "title": "黑色西装 M 码（九成新）", "images": ["501", "502"], "categoryName": "面试正装", "conditionGrade": "VERY_GOOD" },
  "buyer": { "id": "2", "nickname": "小明" },
  "owner": { "id": "3", "nickname": "小红" },
  "amounts": { "unitPriceCents": 600, "rentDays": 2, "baseRentCents": 1200, "depositCents": 1000,
    "fees": [{ "type": "SERVICE_FEE", "amountCents": 300, "note": "归还清洁费，归还时支付" }],
    "dueAtHandoverCents": 2200, "dueAtReturnCents": 300 },
  "schedule": { "startDate": "2026-10-25", "returnDueDate": "2026-10-27",
    "meetingPlace": "图书馆前广场", "meetingTime": "2026-10-25T02:00:00Z",
    "returnMeetingPlace": null, "returnMeetingTime": null },
  "funds": [
    { "id": "50", "type": "RENT", "amountCents": 1200, "dueContext": "AT_HANDOVER", "disputed": false, "payerDeclared": false, "payeeConfirmed": false },
    { "id": "51", "type": "DEPOSIT", "amountCents": 1000, "dueContext": "AT_HANDOVER", "disputed": false, "payerDeclared": false, "payeeConfirmed": false },
    { "id": "52", "type": "SERVICE_FEE", "amountCents": 300, "dueContext": "AT_RETURN", "disputed": false, "payerDeclared": false, "payeeConfirmed": false }
  ],
  "handovers": [
    { "kind": "RENT_OUT", "revision": 1, "status": "SUBMITTED",
      "submittedBy": { "id": "3", "nickname": "小红" },
      "confirmations": [{ "userId": "3", "confirmedAt": "2026-10-20T01:10:00Z" }] }
  ],
  "changes": [],
  "timeline": [
    { "type": "ORDER_CREATED", "at": "2026-10-20T01:00:00Z", "actor": null },
    { "type": "ORDER_ACCEPTED", "at": "2026-10-20T01:05:00Z", "actor": { "id": "3" } },
    { "type": "HANDOVER_SUBMITTED", "at": "2026-10-20T01:10:00Z", "actor": { "id": "3" } }
  ],
  "allowedActions": ["proposeCancel", "submitHandover", "declareFund", "confirmFund"]
}
```

- 展示原则：金额构成、当前等待哪一方、下一步操作必须一眼可见；“付款确认”文案为“我已线下支付/我已线下收到/双方已确认”，不出现“平台到账”。

### 3.3 订单动作

#### POST /api/v1/orders/{id}/accept — 物主接受
- 仅物主；stage = PENDING_RESPONSE 且未过 `response_deadline_at`（已过期则同事务内自动取消并返回 `ORDER_RESPONSE_EXPIRED`）。
- 效果：stage → AWAITING_HANDOVER，`accepted_at` 落库，事件 + 通知买方。

#### POST /api/v1/orders/{id}/reject — 物主拒绝
- 请求 `{reason}`（必填）；仅物主，PENDING_RESPONSE。
- 效果：stage → CANCELLED（`cancel_reason` = 拒绝原因，`cancelled_by` = 物主），释放占用，事件 + 通知买方。

#### POST /api/v1/orders/{id}/withdraw — 发起方撤回
- 仅买方/承租方，PENDING_RESPONSE。效果同拒绝（原因记“发起方撤回”）。

#### 状态约束
- 接单后超过预约时间只提醒和标记待跟进，不自动视为完成、违约或无人持有物品。
- 不提供可任意写订单状态的通用接口；每个动作有独立的业务入口与前置校验。

### 3.4 租赁约定（商品会话内发起）

租赁订单不直接下单：`/orders/quote` 与 `/orders` 传 `orderType=RENTAL` → `RENTAL_NEGOTIATION_REQUIRED`；租赁只能经商品会话的约定流程创建。

#### POST /api/v1/conversations/{id}/rental-agreements/quote — 约定试算
- 请求（租客填写）：`{startDate, rentDays, baseRentCents, depositCents, meetingPlaceId, meetingTime, agreementNote?≤200, sourceDemandId?}`
- 响应：与 §3.1 试算同构（`unitPriceCents` 为商品参考价，仅展示；`dueAtHandoverCents = baseRent + deposit`，`dueAtReturnCents` = 商品服务费（AT_RETURN，如有））。
- 校验：参与者且商品会话；物主不能对自己发布且可出租（`forRent`）的商品提交约定；商品 `APPROVED` 且 `AVAILABLE`（`SOLD` → `ITEM_NOT_AVAILABLE`，其他占用 → `ITEM_OCCUPIED`）；`baseRentCents > 0`（分，租客填写的约定总租金）、`depositCents ≥ 0`；租期校验同 §3.1（`startDate ≥ 今天`、`1 ≤ rentDays ≤ 30`、商品 `minRentDays/maxRentDays`）；面交点有效、交接时间不早于当前。试算不落库。

#### POST /api/v1/conversations/{id}/rental-agreements — 提交约定
- 请求：试算字段 + `expectedTotals {dueAtHandoverCents, dueAtReturnCents, depositCents}` + `idempotencyKey`（必填）。金额与服务端试算不符 → `QUOTE_CHANGED`。
- 前置（按序）：幂等前置（同 key 同内容返回原约定不重复处理，不同内容 `DUPLICATE_CLIENT_KEY`）→ 限流（ORDER_CREATE，用户键，默认 0=不限）→ 认证通过/禁新单处罚 → 待响应订单数 < 上限（`PENDING_ORDER_LIMIT`）→ 同商品同租客已有待确认约定 → `AGREEMENT_EXISTS`（撤回后重新提交）。
- 事务内创建订单：stage = PENDING_RESPONSE、`response_deadline_at` = now + 响应窗口、`source_conversation_id` = 商品会话。**商品不占用、不生成款项行、不建立订单会话**（双方继续在商品会话沟通；物主接受时才创建订单会话）。
- 快照：约定条件（note、startDate、rentDays、returnDueDate、meetingPlaceId、meetingTime、baseRentCents、depositCents、serviceFeeCents、serviceFeeNote、serviceUid、两段应付）写入 `snapshot.agreement`；商品与价格快照同 §3.1。
- 事件 `AGREEMENT_SUBMITTED` + 通知物主（含确认截止时间）。
- 后续动作复用 §3.3：物主 `accept`（接受时：占用商品 + 按 `snapshot.agreement` 生成款项——RENT 租金（baseRent，AT_HANDOVER）+ DEPOSIT（deposit > 0，AT_HANDOVER）+ SERVICE_FEE（serviceFee > 0，buyer→平台运营，AT_RETURN）+ 通知租客；不按商品参考价重算）/ `reject {reason}`；租客 `withdraw`；超 `response_deadline_at` 未响应 → 自动 CANCELLED（`ORDER_RESPONSE_EXPIRED`）。

#### GET /api/v1/conversations/{id}/rental-agreements — 约定记录
- 标准分页（`page/size`）；参与者。
- 响应 `{records: Page<Summary>, currentPending: Summary|null}`；`Summary`：`{id, orderNo, stage, rentDays, startDate, returnDueDate, baseRentCents, depositCents, dueAtHandoverCents, agreementNote, meetingPlace, meetingTime, responseDeadlineAt, createdAt, allowedActions}`（`allowedActions`：物主 accept/reject、租客 withdraw，终态为空）。
- `currentPending` = 该会话当前待确认约定（至多 1 条）。

#### GET /api/v1/admin/conversations/{id}/rental-agreements — 后台约定记录
- REVIEWER/ADMIN；无参与者校验（排查会话的约定记录，全量状态）；响应结构同上。

### 3.5 预约变更（双方确认）

#### POST /api/v1/orders/changes — 提出变更
- 请求：`{orderId, changeType, proposal}`（proposal 结构见 §1）
- 响应：201 `{id, status: "PENDING"}`
- 阶段约束：
  - CANCEL：AWAITING_HANDOVER / RENTING / AWAITING_RETURN；且不存在已确认交接单、任何款项声明/确认行、未决争议（否则 `ORDER_STATE_CONFLICT`，提示先处理对应记录）。
  - RESCHEDULE：仅 AWAITING_HANDOVER（改首次面交时间/地点）。
  - RETURN_SCHEDULE：RENTING 或 AWAITING_RETURN（首次归还预约或修改）。
  - AMOUNT_ADJUST：接单后任一非终态。
- 同一订单同一类型只允许一个 PENDING 提议（唯一约束），重复提议 `CONFLICT`。
- 效果：事件 CHANGE_PROPOSED + 通知对方。

#### POST /api/v1/orders/changes/{id}/accept — 对方接受
- 仅对方（非提议人）；同事务内应用效果：
  - CANCEL → 订单 CANCELLED + 释放占用 + 商品恢复 AVAILABLE（审核状态非 APPROVED 时保持原展示规则）
  - RESCHEDULE → 更新 `meeting_place_id` / `meeting_time`
  - RETURN_SCHEDULE → 更新归还日期与归还面交信息；stage RENTING → AWAITING_RETURN
  - AMOUNT_ADJUST → 创建对应 fund_record（ADJUSTMENT / SERVICE_FEE / DEPOSIT_RETURN；DEPOSIT_RETURN 的 `against_fund_id` 指向押金款项，且“已确认退还+抵扣+本笔 ≤ 押金”否则 `FUND_SETTLEMENT_IMBALANCED`；变更接受前重查当前阶段仍允许该变更类型，见 §4.2）
- 事件 + 通知。

#### POST /api/v1/orders/changes/{id}/reject — 对方拒绝
- 请求 `{reason}`；status → REJECTED + 事件 + 通知。

#### POST /api/v1/orders/changes/{id}/withdraw — 提议人撤回
- 仅 PENDING；status → WITHDRAWN + 事件。

### 3.6 交接

#### GET /api/v1/orders/{id}/handovers — 交接单列表
- 响应：`{items:[{id, kind, revision, status, submittedBy, itemState, confirmedBy:string[], createdAt}]}`（全部修订倒序，ID 均为字符串）

#### GET /api/v1/handovers/{id} — 交接单详情
- 响应：`{id, orderId, kind, revision, checklist, flaws, accessories, note, itemState, confirmedBy:string[], photoFileIds:string[], videoFileIds:string[], createdAt}`（ID 均为字符串）
- 权限：订单参与者、后台（查看交接凭证记审计，01 模块）。

#### POST /api/v1/orders/{id}/handovers — 提交/修订交接单
- 请求：`{kind: SALE|RENT_OUT|RETURN, checklist:[{label, result: OK|BAD|NA, note?}], flaws, accessories[], fileIds[], note, itemState?}`
- 响应：201 交接单对象
- 阶段约束：
  - SALE：出售订单的 AWAITING_HANDOVER。
  - RENT_OUT：租赁订单的 AWAITING_HANDOVER。
  - RETURN：租赁订单的 RENTING / AWAITING_RETURN；物主提交时 `itemState`（AVAILABLE|OFF_SHELF）必填。
  - 不符 → `HANDOVER_STAGE_MISMATCH`。
- 修订规则（确认事实永不删除）：
  - 确认行（`handover_confirmation`）绑定其所属修订，任何情况下不删除、不清空，作为历史凭证可查。
  - 允许提交新修订的唯一条件：该 kind **最新修订上不存在对方确认行**（提交前仅提交人自己的确认）。此时旧修订置 SUPERSEDED，其上的确认行保留但不参与完成判定；提交人在新修订上自动记一条自己的确认，对方须对新版本重新确认，原确认不沿用。
  - 双方已确认（status = CONFIRMED）→ 该 kind 内容冻结，不允许再提交新修订（`ORDER_STATE_CONFLICT`“交接已确认冻结”）；发现问题通过补充记录表达：在案件/订单备注中登记，涉及金额走款项异议（§3.7）或 AMOUNT_ADJUST 变更。
- 文件绑定 `handover_photo` / `handover_video`，与交接单同事务。
- 双方确认齐全时同事务执行阶段推进与完成判定（§4.2）。

#### POST /api/v1/handovers/{id}/confirm — 确认交接单
- 仅非提交方参与者；交接单已 SUPERSEDED → `HANDOVER_REVISION_CHANGED`（前端应重新拉取最新版）。
- 效果：写入确认行；双方齐全 → status CONFIRMED + 阶段推进/完成判定 + 事件 HANDOVER_CONFIRMED + 通知对方。

#### GET /api/v1/handovers/template?orderId=&kind= — 检查项模板
- 响应：`{baseChecklist: string[], defects: string[], accessories: string[], aiExtraItems: string[], shootHints: string[]}`
- 来源：品类 `handover_template` + 商品瑕疵/配件描述；AI 建议（10 模块）追加 `aiExtraItems`/`shootHints`（取该商品同 kind 最新成功的交接清单任务输出），无 AI 结果时两者为空数组，只返回固定模板。

### 3.7 款项

#### GET /api/v1/orders/{id}/funds — 订单款项列表
- 响应：`{items:[{id, type, amountCents, payer:{id,nickname}, payee:{id,nickname}, settlement, dueContext, againstFundId, note, disputed, payerDeclared, payeeConfirmed}]}`

#### POST /api/v1/orders/{id}/funds — 新增协商款项
- 请求：`{fundType: ADJUSTMENT|SERVICE_FEE|DEPOSIT_RETURN, amountCents, payerId, payeeId, settlement, note, againstFundId?}`
- 创建路径限制（保证对方有拒绝/作废途径，订单不会因单方新增义务而卡死）：
  - `DEPOSIT_RETURN`：仅物主（payer = owner）可发起，属物主自己的退款义务，承租方无需“同意”；
  - `ADJUSTMENT`：仅**付款方**本人可单方创建（自己承诺支付）；收款方想主张某笔补偿，必须走 §3.5 的 AMOUNT_ADJUST 变更、由付款方接受后才生成款项；
  - `SERVICE_FEE`：不允许双方手动创建；仅系统按订单快照生成（下单时已明示）或经 AMOUNT_ADJUST 变更（payee 为平台运营账号）生成。
- 规则：参与人必须是该订单的 buyer/owner（SERVICE_FEE 的 payee 须为平台运营账号）；DEPOSIT_RETURN / DEPOSIT_OFFSET 调整校验押金余额（见下）。
- 响应：201 款项对象。

#### POST /api/v1/funds/{id}/withdraw — 撤回自认款项（创建方）
- 仅创建方可操作，且该款项为直接创建的 `ADJUSTMENT`（自承诺）或 `DEPOSIT_RETURN`、收款方尚未确认（无 CONFIRMED 行）；撤回删除款项及其确认行，记事件（details 注明 withdrawn）。
- 收款方已确认的款项不可撤回，异议走 dispute。

#### POST /api/v1/funds/{id}/declare — 付款方声明已支付
- 请求 `{note?}`；仅付款方；该款项 `disputed` 时须先 resolve（`FUND_STATE_CONFLICT`）。
- 效果：写付款方 DECLARED 行 + 事件 FUND_DECLARED + 通知收款方 + 完成判定。

#### POST /api/v1/funds/{id}/confirm — 收款方确认收到
- 请求 `{note?}`；仅收款方；可在付款方声明前发生（确认早于声明合法，结清仍需双方齐全）。
- 效果：写收款方 CONFIRMED 行 + 事件 FUND_CONFIRMED + 通知付款方 + 完成判定。

#### POST /api/v1/funds/{id}/dispute — 提出异议
- 请求 `{note}`（必填）；任一方。
- 效果：`disputed = true`、清空该款项全部确认行（需重新声明/确认）、订单 `dispute_flag = true`（暂停自动完成）、事件 + 通知双方。

#### POST /api/v1/funds/{id}/resolve — 解决异议
- 请求 `{note}`；任一方或后台。
- 效果：`disputed = false`；订单无其他未决争议时 `dispute_flag = false`；事件 + 通知。

- 核心款项（货款/租金/押金/约定服务费）由系统按订单快照创建，接口不允许修改其金额；调整一律新增款项并走双方确认。
- 结清判定与完成推进在每次 declare/confirm/resolve 后同事务执行；管理员不能将未结款项改成双方已确认（后台无“代确认”接口，异常关闭除外）。
- 款项 `settlement` 取值：CASH 现金、QR_DIRECT 当面扫码直付、OFFLINE 其他线下方式、DEPOSIT_OFFSET 押金抵扣。
- **押金余额规则（防止多笔未确认退款累计超额）**：已承诺押金 = 已确认 DEPOSIT_RETURN 合计 + 已确认 DEPOSIT_OFFSET 抵扣合计；创建新的 DEPOSIT_RETURN 或 DEPOSIT_OFFSET 调整时，要求 `已承诺押金 + 该押金下全部未确认（无 CONFIRMED 行且未撤回）的同类款项合计 + 本笔金额 ≤ deposit_cents`，否则 `FUND_SETTLEMENT_IMBALANCED`。完成判定时的最终等式（已确认部分之和 = 实收押金）在 §2.2。

### 3.8 管理端

| 接口 | 说明 |
|---|---|
| `GET /admin/orders?stage&orderType&dispute&buyerId&ownerId&itemKeyword&from&to&page` | 后台订单查询 |
| `GET /admin/orders/{id}` | 后台详情：学生端全部字段 + 完整事件流 + 交接附件 + 款项确认明细（含 note）+ 变更历史 + 关联案件 |
| `POST /admin/orders/{id}/abnormal-close` | `{reason, itemWhereabouts, itemAvailability, fundSummary, caseIds[]}`；任一非终态可执行；记审计 |

## 4. 核心机制

### 4.1 并发与一致性

- 占用表 `item_occupancy` 是“是否存在有效占用”的权威来源；商品 `availability` 与其在同一事务更新，列表展示只读商品字段。
- 锁顺序全局统一为**先订单行、后商品行**：凡同时涉及两表的事务（创建订单、接单、取消、交接/款项确认、超时任务、异常关闭）一律先持有订单行锁（创建时插入订单行即持锁），再锁商品行更新占用与 availability；只涉及商品的操作（编辑、上下架、列表）只锁商品行、不取订单锁。所有入口同一顺序，避免死锁；超时扫描用 `FOR UPDATE SKIP LOCKED` 不阻塞持锁的创建/动作事务。
- 超时任务与接单竞态：双方都在事务内重查 `stage + response_deadline_at`；只有仍为 PENDING_RESPONSE 且已到期的订单能被自动取消，接受请求即使先拿到锁也必须检查是否已到期。
- 释放占用只删除“该商品且属于本订单”的记录，不按商品 ID 无条件删除；取消/完成时释放、商品状态、事件、通知同事务。

### 4.2 完成判定（统一入口 `TradeCompletionService.evaluate(orderId)`）

在以下动作的同事务末尾调用：交接确认、款项 declare/confirm/resolve、变更接受、争议解决。

| 订单类型 | 允许来源阶段 | 判定条件 | 目标阶段与动作 |
|---|---|---|---|
| SALE | AWAITING_HANDOVER | SALE 交接 CONFIRMED | AWAITING_SETTLEMENT |
| SALE | AWAITING_SETTLEMENT | 全部款项结清 ∧ !dispute_flag | COMPLETED；商品 → SOLD；释放占用 |
| RENTAL | AWAITING_HANDOVER | RENT_OUT 交接 CONFIRMED ∧ AT_HANDOVER 款项结清 ∧ !dispute_flag | RENTING；商品 → RENTING_OUT |
| RENTAL | RENTING / AWAITING_RETURN | RETURN 交接 CONFIRMED | AWAITING_SETTLEMENT |
| RENTAL | AWAITING_SETTLEMENT | 全部款项结清 ∧ 押金等式 ∧ !dispute_flag | COMPLETED；商品 → itemState；释放占用 |

- **阶段限定**：判定只在“允许来源阶段”内推进对应转换；条件成立但当前阶段不是允许来源（例如 AWAITING_RETURN 时 RENTING 条件仍成立）→ 不转换，防止阶段回退。阶段只沿转换表前进，终态（COMPLETED / CANCELLED / ABNORMAL_CLOSED）一律不再判定。
- 变更接受（RETURN_SCHEDULE 等）应用效果前，同样先重查当前阶段是否属于该变更的允许阶段（§3.5），并发推进时只有一个生效。
- 判定不满足时不做任何阶段变更；判定输入全部来自数据库当前值，不使用内存缓存。
- 存在未决争议（`dispute_flag`）时暂停自动完成与自动上架，仍允许补充证据、沟通与必要的归还操作。

### 4.3 事件与通知

- 所有状态与关键业务动作写 `order_event`（追加写入，不修改）：ORDER_CREATED / ORDER_ACCEPTED / ORDER_REJECTED / ORDER_WITHDRAWN / ORDER_CANCELLED / RESPONSE_TIMEOUT / HANDOVER_SUBMITTED / HANDOVER_CONFIRMED / HANDOVER_SUPERSEDED / CHANGE_PROPOSED / CHANGE_ACCEPTED / CHANGE_REJECTED / CHANGE_WITHDRAWN / FUND_DECLARED / FUND_CONFIRMED / FUND_DISPUTED / FUND_RESOLVED / DISPUTE_OPENED / DISPUTE_RESOLVED / ORDER_COMPLETED / ORDER_ABNORMAL_CLOSED。
- 通知（04 模块的 notification 表，唯一约束去重）：订单创建、接受、拒绝、取消、超时、交接提交/确认、款项声明/确认/异议、变更提议/结果、完成、异常关闭、争议开启/解决、处罚与申诉（06）。
- 时间线接口直接读 `order_event`（最近 50 条）。

## 5. 验收点

- 两个用户并发购买/租用同一物品：只有一个有效占用，另一个收到 `ITEM_OCCUPIED`；`item_occupancy` 无孤儿行。
- 重复点下单（同 idempotencyKey）返回同一订单；同 key 不同内容 `DUPLICATE_CLIENT_KEY`。
- 超时任务与接单同时发生：只产生一个最终结果，不出现“已接受却释放给另一订单”。
- 商品下单后改价：订单金额与快照不变，详情可查快照。
- 对方确认前修改检查内容：生成新修订，旧修订及其确认行保留（不参与判定、不可沿用），双方对新版重新确认；双方确认后交接冻结，异议走补充记录/案件，不再出新修订。
- 只有一方声明已付款/已退押金：保持单方状态，不能完成或显示双方已结清。
- 租出交接完成 → 进入 RENTING 并保留占用，不提前算完成；归还已确认但押金未结清 → 停留 AWAITING_SETTLEMENT，不自动重新出租。
- 押金部分退还、部分抵扣：退还+抵扣=实收押金，抵扣指向具体款项，不重复计入收入。
- 租出中不能出售（商品不可再被新订单占用）；售出后不再流转。
- 物主不能对自己商品下单；待响应订单超 3 笔被拒。
- 异常关闭后物品去向、资金说明可查；有争议或去向不明的商品保持下架。
- 聊天里约定改价不改变订单：金额调整必须走 AMOUNT_ADJUST 变更 + 款项确认。
