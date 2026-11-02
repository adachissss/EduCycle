# 校循环 AI 后端 · 04 会话、消息与通知模块

模块包 `com.educycle.messaging`。职责：商品咨询会话、订单会话、文字/图片消息、未读与补读、系统通知。

边界：校验会话成员、持久化消息、提供查询；**不通过发送聊天改变订单状态**（订单动作、金额调整必须走 05 的正式流程）。

## 1. 数据表（db/schema.sql）

```sql
create table conversation (
    id              bigint generated always as identity primary key,
    kind            varchar(8) not null,
    item_id         bigint references item(id),
    order_id        bigint,
    source_demand_id bigint references rental_demand(id),
    participant1_id bigint not null references app_user(id),
    participant2_id bigint not null references app_user(id),
    status          varchar(8) not null default 'ACTIVE',
    created_at      timestamptz not null default now(),
    constraint ck_conv_kind check (kind in ('ITEM','ORDER','DEMAND')),
    constraint ck_conv_participants check (participant1_id < participant2_id),
    constraint ck_conv_ref check (
        (kind = 'ITEM' and item_id is not null and order_id is null)
        or (kind = 'ORDER' and order_id is not null and item_id is null)
        or (kind = 'DEMAND' and order_id is null and source_demand_id is not null)
    )
);
create unique index uk_conv_item on conversation (item_id, participant1_id, participant2_id) where kind = 'ITEM';
create unique index uk_conv_order on conversation (order_id) where kind = 'ORDER';
create index idx_conv_participant on conversation (participant1_id, created_at desc);
create index idx_conversation_demand on conversation (source_demand_id);
create unique index uk_conv_demand on conversation (source_demand_id, participant1_id, participant2_id)
    where kind = 'DEMAND';

create table chat_message (
    id              bigint generated always as identity primary key,
    conversation_id bigint not null references conversation(id),
    sender_id       bigint not null references app_user(id),
    content_type    varchar(8) not null default 'TEXT',
    text            text,
    file_id         bigint references file_object(id),
    trade_event_id  bigint,
    client_msg_id   varchar(64) not null,
    status          varchar(8) not null default 'VISIBLE',
    created_at      timestamptz not null default now(),
    constraint ck_msg_type check (content_type in ('TEXT','IMAGE','TRADE')),
    constraint ck_msg_content check (
        (content_type = 'TEXT' and text is not null)
        or (content_type = 'IMAGE' and file_id is not null)
        or (content_type = 'TRADE' and text is not null and trade_event_id is not null)),
    constraint uk_msg_client unique (conversation_id, client_msg_id)
);
create index idx_msg_conv on chat_message (conversation_id, id desc);
create unique index uk_msg_trade_event on chat_message (trade_event_id) where trade_event_id is not null;

create table conversation_read (
    conversation_id    bigint not null references conversation(id),
    user_id            bigint not null references app_user(id),
    last_read_message_id bigint not null default 0,
    updated_at         timestamptz not null default now(),
    primary key (conversation_id, user_id)
);

create table notification (
    id         bigint generated always as identity primary key,
    user_id    bigint not null references app_user(id),
    event_type varchar(32) not null,
    event_key  varchar(64) not null,
    ref_type   varchar(16),
    ref_id     bigint,
    title      varchar(128) not null,
    body       text not null default '',
    read_at    timestamptz,
    created_at timestamptz not null default now(),
    constraint ck_notification_ref check (ref_type is null or ref_type in ('ORDER','ITEM','FUND','CASE','SANCTION','VERIFICATION','DEMAND'))
);
create unique index uk_notification on notification (user_id, event_key);
create index idx_notification_user on notification (user_id, created_at desc);
```

说明：

- 会话参与者固定两人，`participant1_id < participant2_id` 保证唯一表示；ITEM 会话按“商品 + 两人”去重（同一咨询者对同一商品只有一个会话）；DEMAND 会话按“需求 + 两人”唯一，`item_id` 为可选的优先商品（正向匹配带入，发起约定时可改）；求租双方在同一会话内沟通、选商品、发起约定，订单来源会话即该 DEMAND 会话（一笔交易一个会话）。ORDER 会话为历史兼容（新流程不再创建，交易使用来源 ITEM/DEMAND 会话）。
- `order_id` 不加外键（`trade_order` 在 V3 创建，晚于本表），服务层校验订单存在与参与者身份。
- `source_demand_id`：来源求租（08 §4）；联系求租者建立的 DEMAND 会话与匹配进入的 ITEM 会话均写入，需求结束后会话仍可聊天；不能再发起约定。
- 消息内容不可由用户修改（无编辑接口）；`status = HIDDEN` 为后台隐藏违规内容，参与者看到“该消息已被隐藏”，后台案件界面仍可查看原文。
- `content_type = TRADE` 为交易卡片消息：05 模块在约定/交接/取消等事件的事务内写入（`trade_event_id` = `order_event` 行 ID，`client_msg_id = "trade-" + trade_event_id`，`uk_msg_trade_event` 部分唯一索引保证同一事件只写一条）；`text` 为卡片摘要（“【交易约定】…”）。消息列表接口对 TRADE 消息按 `trade_event_id` 富化 `trade` 对象（订单当前状态视图），卡片内容随订单最新态刷新。
- 未读口径：对方发送 + `status = VISIBLE`（隐藏消息不计）+ `id > coalesce(conversation_read.last_read_message_id, 0)`；自己发的消息不计未读。
- 业务系统消息（如“该求租已通过其他物主完成交易”）由系统通知账号 `system` 写入 TEXT 消息；该账号在首次写入时按需创建（不可登录、`DISABLED`、不参与交易），仅业务服务内部调用，不开放发送接口。
- 已读游标只进不退：`update ... set last_read_message_id = greatest(last_read_message_id, :messageId)` 原子推进，重复/乱序上报不回退。
- 通知按“用户 + 事件实例”（`event_key`）唯一：同一事件实例的重复扫描不重复通知；同一事件类型在不同发生时刻（同一商品再次审核通过、同一订单多次修订、争议解决后再次开启）可多次通知。
- `event_key` 由写入方生成为“事件类型 + 动作实例标识”：订单相关事件取该动作写入的 `order_event` 行 ID（每次动作一行，天然唯一）；审核类事件（商品/求租/认证）取“对象 ID + 审核时间戳”。

## 2. 接口

### 2.1 学生端

#### GET /api/v1/conversations — 会话列表
- 查询参数：`page`、`size`
- 响应：`{items:[{id, kind: ITEM|ORDER|DEMAND, partner:{id, nickname, avatarFileId}, item:{id, title, imageFileId}|null, order:{id, orderNo, orderType, stage}|null, sourceDemand:{id, title, status, publisherId}|null, lastMessage:{id, type, text, createdAt}|null, unreadCount, status}], page, size, total}`
- 按最近一条消息时间倒序。

#### POST /api/v1/conversations — 获取或创建会话
- 请求：`{kind: ITEM|ORDER|DEMAND, itemId? | orderId?, sourceDemandId?}`（ITEM/DEMAND 用 itemId，ORDER 用 orderId；DEMAND 还需 sourceDemandId，仅求租发布者可创建，itemId 为优先商品）
- 响应：会话对象（同列表元素，`unreadCount: 0`）
- 规则：需认证通过；ITEM 会话中商品须为 APPROVED 且非 SOLD（否则 404/ITEM_NOT_AVAILABLE）；DEMAND 会话要求求租 ACTIVE、发布者为当前用户、商品属于对方且可租（否则 `DEMAND_NOT_ACTIVE` / `ITEM_OCCUPIED`），同一需求同一两人幂等返回并更新优先商品；ORDER 会话须为订单参与者（历史兼容，新流程不再创建）。

#### GET /api/v1/conversations/{id}/messages — 消息查询
- 查询参数：`beforeId`（取该 ID 更早的消息，按 ID 倒序翻页历史）、`afterId`（取该 ID 更新的消息，按 ID 正序拉新）、`limit`（≤ 50，默认 20）；两者互斥，均不传 = 最新 limit 条。
- 响应：`{messages:[{id, senderId, type: TEXT|IMAGE|TRADE, text|null, fileId|null, hidden, trade?, createdAt}], hasMoreOlder}`（`hasMoreOlder` 表示还有更早消息）。
- `trade`（仅 TRADE 消息）：按 `trade_event_id` 富化的订单当前状态视图 `{eventType, orderId, targetId, summary, orderType, stage, itemTitle, agreement{revision, ownerConfirmedAt, buyerConfirmedAt, locked, finalPriceCents, baseRentCents, depositCents, rentDays, startDate, returnDueDate, meetingPlace, meetingTime, returnMeetingPlace, returnMeetingTime, responseDeadlineAt, agreementNote}, handover{kind, revision, status, submittedBy, itemState, settlementSummary}|null, allowedActions[string]}`；订单已删除/异常时缺省，前端回退展示 `text`。
- 权限：参与者（`allowedActions` 按查看者视角计算）。

#### POST /api/v1/conversations/{id}/messages — 发送消息
- 请求：`{text? | fileId?, clientMsgId}`（text 与 fileId 二选一；fileId 须为本人上传的 chat_image）
- 响应：201 消息对象；同一 `clientMsgId` 重发返回原消息（200，不重复入库）。
- 规则：参与者；限流默认 300 条/分钟/用户（`RATE_LIMITED`）；图片附件与消息同事务绑定。

#### GET /api/v1/conversations/unread-count — 全局未读统计
- 响应：`{count, conversationCount}`：`count` = 全部会话未读消息总数，`conversationCount` = 存在未读的会话数；口径同各会话未读（对方发送 + VISIBLE + 超过游标）。供角标轮询，非按会话聚合的重复统计。

#### POST /api/v1/conversations/{id}/read — 已读
- 请求：`{messageId}` → 204；原子推进 `conversation_read.last_read_message_id`（只进不退）。

#### GET /api/v1/notifications — 通知列表
- 查询参数：`page`、`size`、`unreadOnly`
- 响应：`{items:[{id, eventType, refType, refId, title, body, readAt, createdAt}], ...}`

#### POST /api/v1/notifications/{id}/read / POST /api/v1/notifications/read-all
- 204；仅本人通知。

#### GET /api/v1/notifications/unread-count
- 响应：`{count}`

### 2.2 管理端（REVIEWER 或 ADMIN）

| 接口 | 说明 |
|---|---|
| `GET /admin/conversations?kind&participantId&page` | 会话排查列表 |
| `GET /admin/conversations/{id}` | 会话详情（双方 + 关联商品/订单） |
| `GET /admin/conversations/{id}/messages?beforeId&limit` | 消息原文（含 HIDDEN；TRADE 消息同样富化 `trade` 视图，`allowedActions` 为空） |
| `GET /admin/conversations/{id}/agreements` | 商品会话的交易约定记录（当前待确认 + 历史，结构同学生端） |
| `POST /admin/messages/{id}/hide` | `{reason}` 隐藏消息；记审计 |
| `POST /admin/messages/{id}/show` | 恢复显示；记审计 |

## 3. 核心逻辑

- 补读机制：前端聊天页可见时每 3–5 秒以 `afterId = 本地最后消息 ID` 拉取新消息（正序，与本地已有消息按 ID 去重）；翻页历史用 `beforeId = 当前页最早消息 ID` 取更早消息；非聊天页低频拉取通知；页面隐藏时暂停。后端只做短轮询支撑，不做长连接与推送承诺。
- 通知事件类型（供各模块写入，格式 `对象_动作`）：
  - 交易约定：AGREEMENT_SENT、AGREEMENT_UPDATED、AGREEMENT_CONFIRMED、AGREEMENT_LOCKED、AGREEMENT_REJECTED、AGREEMENT_WITHDRAWN、RESPONSE_TIMEOUT
  - 交接：HANDOVER_SUBMITTED、HANDOVER_CONFIRMED
  - 取消变更：CHANGE_PROPOSED、CHANGE_ACCEPTED、CHANGE_REJECTED
  - 订单：ORDER_RENTING、ORDER_COMPLETED
  - 治理：DISPUTE_OPENED、DISPUTE_RESOLVED、SANCTION_ISSUED、APPEAL_REVIEWED
  - 其他：VERIFICATION_APPROVED、VERIFICATION_REJECTED、ITEM_APPROVED、ITEM_REJECTED、DEMAND_APPROVED、DEMAND_EXPIRED、APPEAL_DEADLINE_REMINDER
- 通知 `ref_type`/`ref_id` 指向事件对象供前端跳转（如 HANDOVER_CONFIRMED 的 ref 为交接单 ID）；去重由 `event_key` 承担（见 §1 说明）。
- 订单创建、认证审核、商品审核等业务事件在对应模块的事务内写入通知。

## 4. 验收点

- 非参与者查询会话、发送消息 → 403/404。
- 同一 `clientMsgId` 重复提交返回原消息，不产生重复记录；同一 key 不同内容 → `DUPLICATE_CLIENT_KEY`。
- 刷新、重新登录后消息与未读数可恢复；按游标翻页无遗漏。
- 同一业务事件对同一接收人不重复通知。
- 后台隐藏的消息学生端不可见原文，后台排查界面可见。
- 聊天中达成任何口头约定都不改变订单：订单阶段、金额仅能由 05 的正式动作变更。
