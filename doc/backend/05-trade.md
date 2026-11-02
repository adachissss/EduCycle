# 校循环 AI 后端 · 05 交易模块（订单、占用、交接、线下结算）

模块包 `com.educycle.trade`。职责：租售订单、聊天交易约定（发送/修改/确认）、物品占用、取消变更、交接单、归还、完成条件判定、异常关闭。

边界：**交易状态的唯一入口**。所有订单阶段变更、占用释放、完成判定都在本模块事务内完成；messaging 只留痕（含交易卡片消息）、governance 只登记争议与限制、ledger 只记账，均不自行改订单状态。

核心原则：出售与租赁统一走商品会话内的交易约定；款项（货款/租金/押金）由双方**线下处理**，平台不经过手、不逐笔登记确认，完成判定只依据交接双方确认与交接单内的线下结算声明。

## 1. 数据表（db/schema.sql）

```sql
create table if not exists trade_order (
    id                    bigint generated always as identity primary key,
    order_no              varchar(32) not null,
    buyer_id              bigint not null references app_user(id),
    owner_id              bigint not null references app_user(id),
    initiator_id          bigint not null references app_user(id),
    item_id               bigint not null references item(id),
    source_demand_id      bigint,
    source_conversation_id bigint,
    order_type            varchar(8) not null,
    stage                 varchar(20) not null default 'PENDING_RESPONSE',
    dispute_flag          boolean not null default false,
    unit_price_cents      bigint,
    rent_days             smallint,
    base_rent_cents       bigint,
    deposit_cents         bigint not null default 0,
    start_date            date,
    return_due_date       date,
    meeting_place_id      bigint references meeting_place(id),
    meeting_place_text    varchar(40),
    meeting_time          timestamptz,
    return_meeting_place_id bigint references meeting_place(id),
    return_meeting_place_text varchar(40),
    return_meeting_time   timestamptz,
    effective_return_at   timestamptz,
    effective_return_place_id bigint references meeting_place(id),
    effective_return_place_text varchar(40),
    snapshot              jsonb not null,
    idempotency_key       varchar(64) not null,
    response_deadline_at  timestamptz not null,
    agreement_revision    int not null default 0,
    owner_confirmed_at    timestamptz,
    buyer_confirmed_at    timestamptz,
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
    constraint uk_order_idempotency unique (initiator_id, idempotency_key),
    constraint ck_order_type check (order_type in ('SALE','RENTAL')),
    constraint ck_order_stage check (stage in ('PENDING_RESPONSE','AWAITING_HANDOVER','RENTING','AWAITING_RETURN','COMPLETED','CANCELLED','ABNORMAL_CLOSED')),
    constraint ck_order_parties check (buyer_id <> owner_id),
    constraint ck_order_unit_price check (unit_price_cents is null or unit_price_cents > 0),
    constraint ck_order_deposit check (deposit_cents >= 0),
    constraint ck_order_rent check (not (order_type = 'RENTAL') or (
        rent_days is not null and rent_days between 1 and 30
        and start_date is not null and return_due_date is not null
        and return_due_date > start_date
        and base_rent_cents is not null and base_rent_cents >= 0))
);
create index if not exists idx_order_buyer on trade_order (buyer_id, created_at desc);
create index if not exists idx_order_owner on trade_order (owner_id, created_at desc);
create index if not exists idx_order_stage_deadline on trade_order (stage, response_deadline_at);
create index if not exists idx_order_item on trade_order (item_id, created_at desc);

create table if not exists item_occupancy (
    item_id     bigint primary key references item(id),
    order_id    bigint not null unique references trade_order(id),
    occupied_at timestamptz not null default now(),
    released_at timestamptz
);

create table if not exists order_event (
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
create index if not exists idx_order_event_order on order_event (order_id, created_at);

create table if not exists order_change (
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
create unique index if not exists uk_change_pending on order_change (order_id, change_type) where status = 'PENDING';
create index if not exists idx_change_order on order_change (order_id, created_at desc);

create table if not exists handover_record (
    id                bigint generated always as identity primary key,
    order_id          bigint not null references trade_order(id),
    kind              varchar(10) not null,
    revision          int not null default 1,
    submitted_by      bigint not null references app_user(id),
    checklist         jsonb not null default '[]',
    flaws             text not null default '',
    accessories       jsonb not null default '[]',
    note              text not null default '',
    item_state        varchar(12),
    settlement_summary jsonb,
    status            varchar(12) not null default 'SUBMITTED',
    created_at        timestamptz not null default now(),
    constraint uk_handover_revision unique (order_id, kind, revision),
    constraint ck_handover_kind check (kind in ('SALE','RENT_OUT','RETURN')),
    constraint ck_handover_status check (status in ('SUBMITTED','CONFIRMED','SUPERSEDED')),
    constraint ck_handover_item_state check (item_state is null or item_state in ('AVAILABLE','OFF_SHELF'))
);
create index if not exists idx_handover_order on handover_record (order_id, kind, revision);

create table if not exists handover_confirmation (
    id           bigint generated always as identity primary key,
    handover_id  bigint not null references handover_record(id),
    user_id      bigint not null references app_user(id),
    confirmed_at timestamptz not null default now(),
    constraint uk_handover_confirm unique (handover_id, user_id)
);
```

关键字段说明：

- `order_no`：`OD` + 17 位时间戳 + 3 位随机数字，服务端生成，唯一约束冲突时重试。
- `source_conversation_id`：发起约定的会话（ITEM 商品会话或 DEMAND 求租沟通会话）；交易卡片消息写回该会话；一笔交易只对应一个会话。
- `buyer_id` / `owner_id`：`owner_id` 恒为商品物主、`buyer_id` 恒为会话另一方，不随发起人变化。
- `initiator_id`：约定发起方（物主或买方）。发起方提交条款即确认自己那一份；对方确认同一修订后锁定。
- `uk_order_idempotency (initiator_id, idempotency_key)`：幂等键归发起方。
- `agreement_revision` / `owner_confirmed_at` / `buyer_confirmed_at`：约定修订号与双方确认时间；修改约定时修订号 +1 并清空两个确认时间。双方确认**同一修订**才锁定。
- `snapshot`（约定快照，不被后续商品编辑覆盖）：商品与价格快照 + `snapshot.agreement`（约定条件：listPriceCents、finalPriceCents、baseRentCents、depositCents、rentDays、startDate、returnDueDate、meetingPlaceId/meetingPlaceText/Time、returnMeetingPlaceId/returnMeetingPlaceText/Time、dueAtHandoverCents、dueAtReturnCents、agreementNote）。出售订单 `unit_price_cents` = 最终价；租赁订单 `unit_price_cents` 为空。
- `order_change.proposal`：CANCEL `{reason}`；RETURN_SCHEDULE `{direction, returnDate, returnMeetingTime, returnMeetingPlaceId|returnMeetingPlaceText, rentAdjustmentCents, note?}`。
- `handover_record.checklist`：`[{label, result: OK|BAD|NA, note?}]`；照片/短视频经 `file_attachment`（`handover_photo` / `handover_video`，`business_id` 为交接单 ID）。
- `handover_record.settlement_summary`：线下款项处理声明 `{offlineSettled: boolean, depositRefundCents?, depositDeductionCents?, deductionReason?}`。RETURN 且押金 > 0 时物主必填退还/扣减明细，且 `depositRefundCents + depositDeductionCents == deposit_cents`、扣减 > 0 时 `deductionReason` 必填。
- 历史表 `fund_record` / `fund_confirmation` 保留（台账服务费的取数与历史数据），订单流程不再产生订单款项行。

## 2. 订单状态机

业务阶段（stage）、争议标记（dispute_flag）分开存储；“逾期”由 `return_due_date` 与阶段计算展示，不替换阶段。

### 2.1 出售订单

```mermaid
stateDiagram-v2
    [*] --> PENDING_RESPONSE: 任一方发起约定（不占用）
    PENDING_RESPONSE --> AWAITING_HANDOVER: 双方确认同一修订（占用商品）
    PENDING_RESPONSE --> CANCELLED: 拒绝 / 撤回 / 超时
    AWAITING_HANDOVER --> COMPLETED: 出售交接双方确认
    AWAITING_HANDOVER --> CANCELLED: 双方同意取消
    AWAITING_HANDOVER --> ABNORMAL_CLOSED: 管理员异常关闭
    COMPLETED --> [*]: 商品 SOLD，释放占用
```

- 锁定条件：`owner_confirmed_at` 与 `buyer_confirmed_at` 均非空（同一修订）→ 同事务占用商品（OCCUPIED）+ 进入 AWAITING_HANDOVER。
- 完成条件：SALE 交接单 CONFIRMED + `dispute_flag = false`。完成后商品 → SOLD，释放占用，提示双方评价。商品不重新上架。

### 2.2 租赁订单

```mermaid
stateDiagram-v2
    [*] --> PENDING_RESPONSE: 任一方发起约定（不占用）
    PENDING_RESPONSE --> AWAITING_HANDOVER: 双方确认同一修订（占用商品）
    PENDING_RESPONSE --> CANCELLED: 拒绝 / 撤回 / 超时
    AWAITING_HANDOVER --> RENTING: 租出交接双方确认
    AWAITING_HANDOVER --> CANCELLED: 双方同意取消
    RENTING --> AWAITING_RETURN: 归还交接已提交
    AWAITING_RETURN --> COMPLETED: 归还交接双方确认
    RENTING --> ABNORMAL_CLOSED: 管理员异常关闭
    AWAITING_RETURN --> ABNORMAL_CLOSED: 管理员异常关闭
    COMPLETED --> [*]: 释放占用，商品按 item_state 恢复
```

- 创建（PENDING_RESPONSE）：商品保持 AVAILABLE（可继续被新约定）；`response_deadline_at = min(now + 响应窗口(24h 配置), 面交时间)`，到期未双方确认 → 自动 CANCELLED（事件 RESPONSE_TIMEOUT）。
- 进入 RENTING：RENT_OUT 交接单双方确认；商品 → RENTING_OUT；通知承租方租期开始。
- 归还：RETURN 交接单提交后进入 AWAITING_RETURN（仍属租出中）；双方确认 → COMPLETED。
- 完成条件：RETURN 交接单 CONFIRMED（物主提交时 `item_state` 必填，押金 > 0 时 `settlement_summary` 必含退还/扣减明细）+ `dispute_flag = false`。
- 完成后：释放占用；商品按 RETURN 交接单的 `item_state` 恢复 AVAILABLE 或保持 OFF_SHELF（待清洁/维修）。
- 押金为 0：`settlement_summary` 只需 `offlineSettled`，无需退还/扣减明细。

### 2.3 异常关闭

管理员在任一非终态阶段执行（实物遗失、交易无法恢复等人工处理）。必须记录物品去向、双方资金说明、处置理由；不改变任何线下款项事实的认定，不视为替任何一方确认到账或承认责任。效果：stage → ABNORMAL_CLOSED、释放占用、商品置 `itemAvailability`（默认 OFF_SHELF）、事件 + 通知 + 审计。异常关闭不计入正常完成单量。

## 3. 接口

### 3.1 交易约定（商品会话 / 求租沟通会话内发起，出售/租赁统一）

#### POST /api/v1/conversations/{id}/agreements — 发送约定
- 请求：`{orderType: SALE|RENTAL, itemId?（DEMAND 必填）, finalPriceCents?（SALE，分）, baseRentCents?（RENTAL，分）, depositCents?（RENTAL）, rentDays?（RENTAL）, startDate?（RENTAL）, meetingPlaceId? / meetingPlaceText?≤40（平台面交点或自定义地点，二选一必填其一，id 优先）, meetingTime, returnMeetingPlaceId? / returnMeetingPlaceText?≤40（RENTAL，缺省同面交点）, returnMeetingTime?（RENTAL，缺省=面交时刻+租期）, agreementNote?≤200, sourceDemandId?, idempotencyKey}`
- 发起资格：`ITEM` 会话任一参与者（物主或买方）；`DEMAND` 会话仅联系人物主（必须在请求中 `itemId` 选择自己的在租商品）；`ORDER` 会话不适用。认证通过、账号未停用。
- 订单归属：`owner_id` 恒为商品物主、`buyer_id` 恒为会话另一方；`initiator_id` 记录发起方，`initiatedBy` 为 `OWNER|BUYER`。`DEMAND` 会话要求 `buyer_id` 为求租需求发布者。
- 前置（按序）：幂等前置（同 key 同内容返回原约定，不同内容 `DUPLICATE_CLIENT_KEY`）→ 限流（ORDER_CREATE，按发起人计）→ 认证通过/禁新单处罚（`VERIFICATION_REQUIRED` / `SANCTION_BLOCKED`）→ 求租需求可用（如带 `sourceDemandId`，`DEMAND_NOT_ACTIVE`，文案区分已成交/已过期）→ 同会话无其他待确认约定（`AGREEMENT_EXISTS`）。
- 校验：商品 `APPROVED` 且 `AVAILABLE`（`SOLD` → `ITEM_NOT_AVAILABLE`，其他占用 → `ITEM_OCCUPIED`）；`DEMAND` 会话必须有 `itemId`、商品属于发起人、启用出租、仅支持 RENTAL；`ITEM` 会话交易方式与商品一致（不可售时发 SALE → `ITEM_NOT_AVAILABLE`）；`finalPriceCents > 0` / `baseRentCents > 0`、`depositCents ≥ 0`；租期校验（`startDate ≥ 今天`、`1 ≤ rentDays ≤ 30`、商品 `minRentDays/maxRentDays`）；面交点有效（传 id 时校验启用）或自定义地点 1–40 字、交接时间不早于当前。
- 金额两段：`dueAtHandoverCents` = SALE 最终价 / RENTAL 总租金+押金；`dueAtReturnCents` 当前恒为 0（线下处理，平台无服务费代收）。
- 事务内创建订单：stage = PENDING_RESPONSE、`agreement_revision = 1`、`response_deadline_at = min(now+24h, meetingTime)`、`source_conversation_id` = 会话、`item_id` = ITEM 会话商品 / DEMAND 请求 `itemId`、`initiator_id` = 发起人、写快照；发起方提交即记录本人确认。**商品不占用**（双方确认才占用）。
- 同事务：事件 `AGREEMENT_SENT`（含 `initiatorId` / `initiatedBy`）+ 通知对方 + 写交易卡片消息（messaging，见 §4.3）。

#### PATCH /api/v1/conversations/{id}/agreements/{agreementId} — 修改约定
- 请求：`{revision, ...同发送的金额/时间字段}`；参与者（买卖双方）均可。
- 仅 PENDING_RESPONSE；`revision` 必须等于当前修订号（`QUOTE_CHANGED`）。
- 效果：修订号 +1、清空双方确认并记录修改方对新修订的确认、按最新面交时间重算截止；事件 `AGREEMENT_UPDATED` + 通知对方（“此前的确认已失效”）+ 新交易卡片消息。

#### GET /api/v1/conversations/{id}/agreements — 约定记录
- 查询参数 `page/size`；参与者。
- 响应 `{records: Page<Summary>, currentPending: Summary|null}`；`Summary`：`{id, orderNo, orderType, stage, terms{listPriceCents, finalPriceCents, baseRentCents, depositCents, rentDays, startDate, returnDueDate, meetingPlaceId/Time, returnMeetingPlaceId/Time, dueAtHandoverCents, responseDeadlineAt, agreementNote}, itemId, itemTitle, agreementRevision, initiatorId, initiatedBy, ownerConfirmed, buyerConfirmed, locked, createdAt, allowedActions}`。
- `allowedActions`：PENDING_RESPONSE 发起方 `[withdraw, edit]`（对方修改导致本人确认失效时补 `confirm`），对方 `[confirm, edit, reject]`（已确认则 `[edit]`）；AWAITING_HANDOVER 物主 `[submitHandover, proposeCancel]`、对方 `[proposeCancel]`；RENTING 物主 `[submitHandover, requestReturnChange, proposeCancel]`、承租方 `[requestReturnChange, proposeCancel]`；AWAITING_RETURN 双方 `[proposeCancel]`；存在 PENDING 变更时隐藏 `submitHandover/requestReturnChange/proposeCancel`，由变更卡片操作；终态 `[]`。
- `currentPending` = 该会话当前待双方确认的约定（至多 1 条）。

#### GET /api/v1/admin/conversations/{id}/agreements — 后台约定记录
- REVIEWER/ADMIN；无参与者校验；响应结构同上（allowedActions 按后台视角为空）。

### 3.2 查询

#### GET /api/v1/orders — 订单列表
- 查询参数：`tab`（bought|sold|rented|rented_out，按当前用户角色映射）、`stage?`、`page`、`size`
- 响应：`{items:[{id, orderNo, orderType, stage, disputeFlag, itemTitle, itemImage, counterparty:{id,nickname}, totalCents, createdAt, updatedAt}], ...}`（`totalCents` = 面交处理金额：SALE 最终价 / RENTAL 租金+押金）

#### GET /api/v1/orders/{id} — 订单详情（仅参与者、后台）
- 响应示例：

```json
{
  "id": "1001", "orderNo": "OD20261020120000000123",
  "orderType": "RENTAL", "stage": "AWAITING_HANDOVER", "disputeFlag": false,
  "sourceConversationId": "88",
  "item": { "id": "88", "title": "黑色西装 M 码（九成新）", "images": ["501", "502"], "categoryName": "面试正装", "conditionGrade": "VERY_GOOD" },
  "buyer": { "id": "2", "nickname": "小明" },
  "owner": { "id": "3", "nickname": "小红" },
  "initiatorId": "3", "initiatedBy": "OWNER",
  "amounts": { "unitPriceCents": null, "rentDays": 2, "baseRentCents": 1200, "depositCents": 1000, "totalCents": 2200 },
  "agreement": { "revision": 2, "ownerConfirmed": true, "buyerConfirmed": false, "locked": false, "listPriceCents": "1500", "finalPriceCents": null, "baseRentCents": "1200", "depositCents": "1000", "dueAtHandoverCents": "2200", "dueAtReturnCents": "0", "agreementNote": "" },
  "schedule": { "startDate": "2026-10-25", "returnDueDate": "2026-10-27",
    "meetingPlace": "图书馆前广场", "meetingTime": "2026-10-25T02:00:00Z",
    "returnMeetingPlace": null, "returnMeetingTime": null },
  "handovers": [
    { "kind": "RENT_OUT", "revision": 1, "status": "SUBMITTED",
      "submittedBy": "小红", "itemState": null, "settlementSummary": null,
      "createdAt": "2026-10-20T01:10:00Z" }
  ],
  "changes": [],
  "timeline": [
    { "type": "AGREEMENT_SENT", "at": "2026-10-20T01:00:00Z", "actorId": "3" },
    { "type": "AGREEMENT_LOCKED", "at": "2026-10-20T01:05:00Z", "actorId": "2" }
  ],
  "allowedActions": ["submitHandover", "proposeCancel"]
}
```

- 展示原则：金额构成、当前等待哪一方、下一步操作必须一眼可见；“结算”文案为“面交时支付 / 线下处理”，不出现“平台到账”。

### 3.3 约定动作

#### POST /api/v1/orders/{id}/accept — 确认约定（双方通用）
- 请求 `{revision}`；仅参与者；PENDING_RESPONSE。
- `revision` 必须等于当前修订号，否则 `QUOTE_CHANGED`（对修改前内容的确认不生效）。
- 仅单方确认：写 `owner_confirmed_at` / `buyer_confirmed_at`，事件 `AGREEMENT_CONFIRMED` + 通知对方 + 卡片消息。
- 双方确认同一修订：同事务锁定——锁商品行重查（`APPROVED` + `AVAILABLE` + 交易方式，冲突 `ITEM_OCCUPIED` / `ITEM_NOT_AVAILABLE`）→ 写 `item_occupancy` + 商品 OCCUPIED → stage → AWAITING_HANDOVER，事件 `AGREEMENT_LOCKED` + 通知 + 卡片消息。
- 发起方发送/修改时自动记录本人确认，通常由对方执行本接口完成锁定；本人已确认当前修订的重复请求幂等返回。
- 已过期（`response_deadline_at` 前已被超时任务取消）→ `ORDER_RESPONSE_EXPIRED`。

#### POST /api/v1/orders/{id}/reject — 拒绝约定
- 请求 `{reason}`（必填）；**仅非发起方**（相对 `initiator_id`）；PENDING_RESPONSE。
- 效果：stage → CANCELLED（`cancel_reason` = 拒绝原因），释放占用（未锁定则无占用），事件 `AGREEMENT_REJECTED` + 通知 + 卡片消息。

#### POST /api/v1/orders/{id}/withdraw — 撤回约定
- 仅发起方；PENDING_RESPONSE。效果同拒绝（原因记“发起方撤回”，事件 `AGREEMENT_WITHDRAWN`）。撤回后商品不锁定，任一方可修改后重新发起。

#### 状态约束
- 确认后超过面交时间只提醒和标记待跟进，不自动视为完成、违约或无人持有物品。
- 不提供可任意写订单状态的通用接口；每个动作有独立的业务入口与前置校验。

### 3.4 订单变更（双方确认：CANCEL / RETURN_SCHEDULE）

#### POST /api/v1/orders/changes — 提出变更
- 请求：`{orderId, changeType: "CANCEL"|"RETURN_SCHEDULE", proposal}`
- `CANCEL`：`proposal:{reason?}`；阶段 AWAITING_HANDOVER / RENTING / AWAITING_RETURN；不存在已确认交接单（否则 `ORDER_STATE_CONFLICT`）。
- `RETURN_SCHEDULE`（提前/延期归还）：仅 RENTING、租赁订单；`proposal:{returnDate:"YYYY-MM-DD", returnMeetingTime:ISO, returnMeetingPlaceId|returnMeetingPlaceText, rentAdjustmentCents, note?}`（地点二选一，id 优先，文本 ≤40）。
  - 新归还时间必须晚于当前时间且不同于当前生效归还时间；早于当前生效时间为提前归还，`rentAdjustmentCents ≤ 0`；晚于为延期归还，`rentAdjustmentCents ≥ 0`（分，负数=退还，正数=补收，线下处理）。
  - 归还面交点必须启用；备注 ≤200。
- 同一订单同时只允许一条 PENDING 变更（任意类型）；重复提议 `ORDER_STATE_CONFLICT`。
- 效果：事件 `CHANGE_PROPOSED` + 通知对方；不改订单时间/金额。

#### POST /api/v1/orders/changes/{id}/accept — 对方接受
- 仅对方（非提议人）。
- `CANCEL`：订单 CANCELLED + 释放占用 + 商品恢复 AVAILABLE（审核状态非 APPROVED 时保持原展示规则）+ 事件 + 通知。
- `RETURN_SCHEDULE`：重查仍为 RENTING；写 `trade_order.effective_return_at` / `effective_return_place_id` / `effective_return_place_text`；原约定快照不变；事件 `CHANGE_ACCEPTED` + 通知 + 会话系统消息。
- 新归还时间已过 → `VALIDATION_ERROR`，需重新申请。

#### POST /api/v1/orders/changes/{id}/reject — 对方拒绝
- 请求 `{reason}`；status → REJECTED + 事件 + 通知；订单生效归还时间不变。

#### POST /api/v1/orders/changes/{id}/withdraw — 提议人撤回
- 仅 PENDING；status → WITHDRAWN + 事件 + 通知。

#### 生效归还时间
- `effective_return_at` / `effective_return_place_id`+`effective_return_place_text` 为空时使用约定快照的 `return_meeting_time` / `return_meeting_place_id`+`return_meeting_place_text`；确认归还变更后改用生效值（id 与文本成对生效，不混用旧值）。
- 订单详情 `schedule.returnDueDate/returnMeetingTime/returnMeetingPlace/returnMeetingPlaceId` 返回生效值；交接页、下一步提示均按生效时间展示。

### 3.5 交接

#### GET /api/v1/orders/{id}/handovers — 交接单列表
- 响应：`[{id, kind, revision, status, submittedBy, itemState, settlementSummary, confirmedBy:string[], createdAt}]`（全部修订倒序，ID 均为字符串）

#### GET /api/v1/handovers/{id} — 交接单详情
- 响应：`{id, orderId, kind, revision, checklist, flaws, accessories, note, itemState, settlementSummary, confirmedBy:string[], photoFileIds:string[], videoFileIds:string[], createdAt}`（ID 均为字符串）
- 权限：订单参与者、后台（查看交接凭证记审计，01 模块）。

#### POST /api/v1/orders/{id}/handovers — 提交/修订交接单
- 请求：`{kind: SALE|RENT_OUT|RETURN, checklist:[{label, result: OK|BAD|NA, note?}], flaws?, accessories[], fileIds[], note?, itemState?（RETURN 物主必填）, settlementSummary: {offlineSettled, depositRefundCents?, depositDeductionCents?, deductionReason?}}`
- RETURN 存在待确认的 `RETURN_SCHEDULE` 变更 → `ORDER_STATE_CONFLICT`“请先处理待确认的归还变更”。
- 响应：201 交接单对象
- 阶段约束：
  - SALE：出售订单的 AWAITING_HANDOVER。
  - RENT_OUT：租赁订单的 AWAITING_HANDOVER。
  - RETURN：租赁订单的 RENTING / AWAITING_RETURN；物主提交时 `itemState`（AVAILABLE|OFF_SHELF）必填。
  - 不符 → `HANDOVER_STAGE_MISMATCH`。
- 线下结算声明校验：
  - `offlineSettled` 必填（款项已线下处理）；
  - RETURN 且押金 > 0 且物主提交：`depositRefundCents + depositDeductionCents == deposit_cents`（`HANDOVER_SETTLEMENT_INVALID`）；`depositDeductionCents > 0` 时 `deductionReason` 必填。
- 修订规则（确认事实永不删除）：
  - 确认行（`handover_confirmation`）绑定其所属修订，任何情况下不删除、不清空，作为历史凭证可查。
  - 允许提交新修订的唯一条件：该 kind **最新修订上不存在对方确认行**（提交前仅提交人自己的确认）。此时旧修订置 SUPERSEDED，其上的确认行保留但不参与完成判定；提交人在新修订上自动记一条自己的确认，对方须对新版本重新确认，原确认不沿用。
  - 双方已确认（status = CONFIRMED）→ 该 kind 内容冻结，不允许再提交新修订（`ORDER_STATE_CONFLICT`“交接已确认冻结”）；发现问题通过案件登记，涉及金额在案件/备注中说明。
- 文件绑定 `handover_photo` / `handover_video`，与交接单同事务。
- 双方确认齐全时同事务执行阶段推进与完成判定（§4.2）。

#### POST /api/v1/handovers/{id}/confirm — 确认交接单
- 仅非提交方参与者；交接单已 SUPERSEDED → `HANDOVER_REVISION_CHANGED`（前端应重新拉取最新版）。
- 效果：写入确认行；双方齐全 → status CONFIRMED + 阶段推进/完成判定 + 事件 HANDOVER_CONFIRMED + 通知对方 + 卡片消息。

#### GET /api/v1/handovers/template?orderId=&kind= — 检查项模板
- 响应：`{baseChecklist: string[], defects: string[], accessories: string[], aiExtraItems: string[], shootHints: string[]}`
- 来源：品类 `handover_template` + 商品瑕疵/配件描述；AI 建议（10 模块）追加 `aiExtraItems`/`shootHints`（取该商品同 kind 最新成功的交接清单任务输出），无 AI 结果时两者为空数组，只返回固定模板。

### 3.6 管理端

| 接口 | 说明 |
|---|---|
| `GET /admin/orders?stage&orderType&dispute&buyerId&ownerId&itemKeyword&from&to&page` | 后台订单查询 |
| `GET /admin/orders/{id}` | 后台详情：学生端全部字段 + 完整事件流 + 交接附件与结算声明 + 变更历史 + 关联案件 |
| `POST /admin/orders/{id}/abnormal-close` | `{reason, itemWhereabouts, itemAvailability, fundSummary, caseIds[]}`；任一非终态可执行；记审计 |

## 4. 核心机制

### 4.1 并发与一致性

- 占用表 `item_occupancy` 是“是否存在有效占用”的权威来源；商品 `availability` 与其在同一事务更新，列表展示只读商品字段。
- 锁顺序全局统一为**先订单行、后商品行**：凡同时涉及两表的事务（确认锁定、取消、交接确认、超时任务、异常关闭）一律先持有订单行锁，再锁商品行更新占用与 availability；只涉及商品的操作（编辑、上下架、列表）只锁商品行、不取订单锁。所有入口同一顺序，避免死锁；超时扫描用 `FOR UPDATE SKIP LOCKED` 不阻塞持锁的动作事务。
- 超时任务与确认竞态：双方都在事务内重查 `stage + response_deadline_at`；只有仍为 PENDING_RESPONSE 且已到期的订单能被自动取消，确认请求即使先拿到锁也必须检查是否已到期。
- 锁定竞态：多个会话（不同买家）对同一商品同时达成双方确认时，后到者在 `occupyForLock` 的商品行锁重查 + `item_occupancy` 唯一约束处失败（`ITEM_OCCUPIED`），整单回滚回 PENDING_RESPONSE 前的状态由发起方重试或撤回。
- 释放占用只删除“该商品且属于本订单”的记录，不按商品 ID 无条件删除；取消/完成时释放、商品状态、事件、通知同事务。

### 4.2 完成判定（统一入口 `TradeCompletionService.evaluate(orderId)`）

在交接确认、变更接受、争议解决的同事务末尾调用：

| 订单类型 | 来源阶段 | 判定条件 | 目标阶段与动作 |
|---|---|---|---|
| SALE | AWAITING_HANDOVER | SALE 交接 CONFIRMED ∧ !dispute_flag | COMPLETED；商品 → SOLD；释放占用 |
| RENTAL | AWAITING_HANDOVER | RENT_OUT 交接 CONFIRMED ∧ !dispute_flag | RENTING；商品 → RENTING_OUT |
| RENTAL | RENTING | RETURN 交接已提交 | AWAITING_RETURN（保留占用） |
| RENTAL | RENTING / AWAITING_RETURN | RETURN 交接 CONFIRMED ∧ !dispute_flag | COMPLETED；商品 → itemState；释放占用 |

- **阶段限定**：判定只在“来源阶段”内推进对应转换，阶段只沿转换表前进，终态（COMPLETED / CANCELLED / ABNORMAL_CLOSED）一律不再判定。
- 判定不满足时不做任何阶段变更；判定输入全部来自数据库当前值，不使用内存缓存。
- 存在未决争议（`dispute_flag`）时暂停自动完成与自动上架，仍允许补充证据、沟通与必要的归还操作。

### 4.3 事件、通知与交易卡片

- 所有状态与关键业务动作写 `order_event`（追加写入，不修改）：AGREEMENT_SENT / AGREEMENT_UPDATED / AGREEMENT_CONFIRMED / AGREEMENT_LOCKED / AGREEMENT_REJECTED / AGREEMENT_WITHDRAWN / RESPONSE_TIMEOUT / HANDOVER_SUBMITTED / HANDOVER_CONFIRMED / HANDOVER_SUPERSEDED / CHANGE_PROPOSED / CHANGE_ACCEPTED / CHANGE_REJECTED / CHANGE_WITHDRAWN / DISPUTE_OPENED / DISPUTE_RESOLVED / ORDER_RENTING / ORDER_COMPLETED / ORDER_ABNORMAL_CLOSED。`AGREEMENT_SENT` 的 details 含 `initiatorId` / `initiatedBy`。
- 通知（04 模块的 notification 表，唯一约束去重）：约定发送/修改/确认/锁定/拒绝/撤回、超时、交接提交/确认、取消提议/结果、完成、异常关闭、争议开启/解决、处罚与申诉（06）。
- 时间线接口直接读 `order_event`（最近 50 条）。
- **交易卡片消息**（messaging 模块 `TradeCardMessagePort` 适配器）：上述事件同事务在源商品会话写入一条 `content_type = TRADE` 的 `chat_message`（`trade_event_id` 关联事件，`client_msg_id = "trade-" + eventId`，部分唯一索引保证按事件幂等）。消息列表接口对 TRADE 消息按 `trade_event_id` 富化 `trade` 对象（当前订单最新状态视图：阶段、约定 terms、修订与双方确认、发起方 `initiatorId`/`initiatedBy`、交接 kind/status、各自 allowedActions），因此卡片内容随订单最新态刷新，读取卡片不代表同意约定。

## 5. 验收点

- 两个会话对同一商品同时达成双方确认：只有一个成功占用，另一个 `ITEM_OCCUPIED`；`item_occupancy` 无孤儿行。
- 重复发送（同 idempotencyKey）返回同一约定；同 key 不同内容 `DUPLICATE_CLIENT_KEY`。
- 超时任务与确认同时发生：只产生一个最终结果，不出现“已锁定却超时取消”。
- 商品改价/改租期：已发送约定的金额不变，修改必须走约定修订（修订号 +1、清空确认）。
- 对修改前修订的确认：`QUOTE_CHANGED`，不生效；双方确认新版后锁定，修改接口拒绝（`ORDER_STATE_CONFLICT`）。
- 对方确认前修改检查项：生成新修订，旧修订及其确认行保留（不参与判定、不可沿用）；双方确认后交接冻结，不再出新修订。
- 租出交接完成 → 进入 RENTING 并保留占用，不提前算完成。
- 押金部分退还、部分扣减：退还+扣减=押金，扣减有原因，写交接单 `settlement_summary`，不产生平台款项行。
- 租出中不能出售（商品不可再被新约定占用）；售出后不再流转。
- 买卖任一方在商品会话发起约定：订单物主/买方归属不随发起人变化，`initiatedBy` 正确；对同一幂等键重复提交返回原约定，同 key 不同内容 `DUPLICATE_CLIENT_KEY`。
- 求租沟通会话内发起约定：必须选择自己的在租商品，订单 `source_conversation_id` 为该 DEMAND 会话，商品记录在 `item_id`；同一需求同一联系人的沟通/约定/订单始终一个会话。
- 发起方撤回成功、非发起方拒绝成功；拒绝/撤回后任一方可重新发起；同会话至多一个待确认约定（`AGREEMENT_EXISTS`）。
- 修改约定后旧确认失效，双方确认同一修订后锁定。
- 异常关闭后物品去向、资金说明可查；有争议或去向不明的商品保持下架。
- 完成不依赖逐笔款项记录；平台服务费只在台账模块按服务台账口径统计，订单不产生服务费收入。
