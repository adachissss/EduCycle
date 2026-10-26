# 校循环 AI 后端 · 06 举报、纠纷、处罚与申诉模块

模块包 `com.educycle.governance`。职责：内容举报、履约纠纷、L1–L4 违规处置、72 小时申诉与复核、订单争议标记联动。

边界：可限制新交易、登记争议；**不替双方确认收款、不裁定赔偿金额**。出现争议不抹掉订单原状态，也不自动清空物品占用；资金与物损争议只记录双方协商结果（款项侧走 05 的 dispute/resolve）。

## 1. 数据表（db/schema.sql）

```sql
create table case_record (
    id             bigint generated always as identity primary key,
    kind           varchar(16) not null,
    reporter_id    bigint not null references app_user(id),
    target_user_id bigint references app_user(id),
    ref_type       varchar(16) not null,
    ref_id         bigint not null,
    order_id       bigint references trade_order(id),
    reason_type    varchar(32) not null,
    description    text not null default '',
    status         varchar(12) not null default 'OPEN',
    result         text,
    resolved_by    bigint references app_user(id),
    resolved_at    timestamptz,
    created_at     timestamptz not null default now(),
    constraint ck_case_kind check (kind in ('CONTENT_REPORT','DISPUTE')),
    constraint ck_case_status check (status in ('OPEN','PROCESSING','RESOLVED','DISMISSED')),
    constraint ck_case_ref check (ref_type in ('ITEM','MESSAGE','USER','ORDER','DEMAND')),
    constraint ck_case_order check (kind = 'CONTENT_REPORT' or order_id is not null)
);
create index idx_case_status on case_record (status, created_at desc);
create index idx_case_target on case_record (target_user_id, status);
create index idx_case_order on case_record (order_id);

create table sanction (
    id            bigint generated always as identity primary key,
    user_id       bigint not null references app_user(id),
    case_id       bigint references case_record(id),
    level         varchar(4) not null,
    sanction_type varchar(24) not null,
    reason        text not null,
    effective_at  timestamptz not null default now(),
    expires_at    timestamptz,
    status        varchar(8) not null default 'ACTIVE',
    lifted_by     bigint references app_user(id),
    lifted_at     timestamptz,
    created_by    bigint not null references app_user(id),
    created_at    timestamptz not null default now(),
    constraint ck_sanction_level check (level in ('L1','L2','L3','L4')),
    constraint ck_sanction_type check (sanction_type in ('PUBLISH_BAN','ITEM_TAKEDOWN','NEW_ORDER_BAN','ACCOUNT_SUSPENDED')),
    constraint ck_sanction_status check (status in ('ACTIVE','EXPIRED','LIFTED'))
);
create index idx_sanction_user on sanction (user_id, status);
create index idx_sanction_expire on sanction (status, expires_at);

create table appeal (
    id              bigint generated always as identity primary key,
    sanction_id     bigint not null references sanction(id),
    appellant_id    bigint not null references app_user(id),
    content         text not null,
    evidence_file_ids jsonb not null default '[]',
    submitted_at    timestamptz not null default now(),
    review_due_at   timestamptz not null,
    status          varchar(8) not null default 'PENDING',
    result          varchar(12),
    review_note     text,
    reviewed_by     bigint references app_user(id),
    reviewed_at     timestamptz,
    constraint uk_appeal_sanction unique (sanction_id),
    constraint ck_appeal_status check (status in ('PENDING','REVIEWED')),
    constraint ck_appeal_result check (result is null or result in ('UPHOLDED','REDUCED','REVERSED'))
);
```

字段说明：

- 案件两类：`CONTENT_REPORT`（内容举报，对象为商品/消息/用户/求租）与 `DISPUTE`（履约争议，必须关联订单）。订单争议开启时同事务置 `trade_order.dispute_flag = true`（暂停自动完成），案件 RESOLVED/DISMISSED 时重算该标记（无未决案件且无款项异议 → false）。
- `reason_type`：PROHIBITED 违禁品、LOW_PRICE_BAIT 低价引流、OFFLINE_INDUCE 诱导站外、SPAM 刷屏、MISMATCH 与描述不符、NO_SHOW 爽约、DAMAGE 物品损坏、FRAUD 涉诈、PRIVACY 隐私泄露、OTHER 其他。
- 处罚按“一条 sanction = 一个限制类型”存储；一次处置可产生多条（L2 = ITEM_TAKEDOWN + PUBLISH_BAN）。`expires_at` 为空表示至人工撤销（L4 常见）。
- 申诉每笔处罚一次（唯一约束）；`review_due_at = submitted_at + 48h`（复核目标，仅展示与提醒，到时不自动裁定）。

## 2. 接口

### 2.1 学生端

#### POST /api/v1/cases — 举报/发起纠纷
- 请求：`{kind: CONTENT_REPORT|DISPUTE, targetType: ITEM|MESSAGE|USER|ORDER|DEMAND, targetId, reasonType, description, evidenceFileIds[]}`
- 响应：201 `{id, status: "OPEN"}`
- 规则：需认证通过；DISPUTE 必须 `targetType = ORDER` 且发起人是订单参与者；限流 CASE_CREATE（用户键，默认 0=不限）；证据文件须为本人上传的 evidence 类型。
- 效果：案件 OPEN；DISPUTE 关联订单置 `dispute_flag = true` + 事件 DISPUTE_OPENED；通知被举报方/订单对方。

#### GET /api/v1/cases/mine — 我的案件
- 查询参数：`tab`（REPORTED 我发起的 | INVOLVED 涉及我的）、`page`、`size`

#### GET /api/v1/cases/{id} — 案件详情
- 权限：发起人、被举报人、订单参与者、后台。
- 响应：`{id, kind, targetType, targetId, reasonType, description, status, result, reporter:{id,nickname}, targetUser:{id,nickname}|null, order:{id,orderNo,stage}|null, evidence:[{fileId}], createdAt, resolvedAt}`

#### GET /api/v1/sanctions/me — 我的处罚
- 响应：`{active:[{id, level, type, reason, effectiveAt, expiresAt}], recent:[...]}`（recent 为 30 天内非 ACTIVE）

#### POST /api/v1/sanctions/{id}/appeals — 申诉
- 请求：`{content, evidenceFileIds[]}`
- 响应：201 `{id, status: "PENDING", reviewDueAt}`
- 规则：仅被处罚本人；每笔处罚一次（CONFLICT）；须在 `sanction.effective_at + 72h`（配置 appeal-window）内，超窗 `APPEAL_WINDOW_CLOSED`。
- 效果：通知后台审核人员；`review_due_at = submitted_at + 48h`。

### 2.2 管理端（REVIEWER 或 ADMIN）

| 接口 | 说明 |
|---|---|
| `GET /admin/cases?kind&status&reasonType&page` | 案件列表（含证据计数） |
| `GET /admin/cases/{id}` | 案件详情：学生端字段 + 证据附件 + 关联处罚/申诉 + 订单事件流（如有）；查看证据记审计 |
| `POST /admin/cases/{id}/process` | `{status: PROCESSING\|RESOLVED\|DISMISSED, result}`；结案时重算订单 `dispute_flag` + 事件 DISPUTE_RESOLVED + 通知双方；记审计 |
| `POST /admin/cases/{id}/sanction` | `{level, sanctionTypes: string[], reason, durationDays?}` 对案件相关用户处罚；记审计 |
| `GET /admin/sanctions?status&userId&page` | 处罚列表 |
| `POST /admin/sanctions/{id}/lift` | `{reason}` 提前撤销；记审计 |
| `GET /admin/appeals?status&page` | 申诉列表：`{items:[{id, user:{id,nickname}, sanction:{level,type,reason}, content, submittedAt, reviewDueAt, overdue}]}` |
| `POST /admin/appeals/{id}/review` | `{result: UPHOLDED\|REDUCED\|REVERSED, note, reduced?}`；记审计 + 通知申诉人 |

处罚接口规则（`/admin/cases/{id}/sanction` 与撤销）：

| level | 适用 | 限制类型 | 期限 |
|---|---|---|---|
| L1 | 首次轻微、图文不规范 | 可为空（仅提醒整改留痕） | — |
| L2 | 重复刷屏、诱导站外、爽约一次 | ITEM_TAKEDOWN、PUBLISH_BAN | 1–3 天 |
| L3 | 两次爽约、未如实标注瑕疵、骚扰 | NEW_ORDER_BAN、PUBLISH_BAN、ITEM_TAKEDOWN | 7 天 |
| L4 | 伪造身份、涉诈、泄露隐私、损毁不处理 | ACCOUNT_SUSPENDED（+ 其他） | 至人工撤销 |

- 生效效果（同事务）：
  - ITEM_TAKEDOWN：该用户所有 `availability = AVAILABLE` 的商品置 OFF_SHELF（可追溯：审计 + 案件关联）。
  - PUBLISH_BAN / NEW_ORDER_BAN：不改动业务实体，限制由 §3.1 能力判断推导。
  - ACCOUNT_SUSPENDED：`app_user.account_status → SUSPENDED`（推导与恢复规则见 §3.1）。
- 撤销（lift）：ACTIVE → LIFTED；同事务重算账号状态（§3.1）。
- 申诉复核效果：UPHOLDED 维持；REDUCED 按 `reduced {level?, sanctionTypes?, durationDays?}` 更新处罚；REVERSED 处罚置 LIFTED（含账号状态恢复）。
- 申诉提交截止提醒任务见 [01 §4](01-infrastructure.md)。

## 3. 核心逻辑

### 3.1 统一能力判断（所有模块唯一入口）

governance 提供 `UserCapabilityService`；catalog / trade / demand / messaging / reporting 一律经该服务判断，不直接查 sanction 表。能力按“账号状态 + 全部生效处罚（status = ACTIVE 且未过期）”取交集——多条处罚叠加时按最严生效，各自到期各自恢复：

| 能力 | 条件 |
|---|---|
| 登录、查看资料/通知/订单 | `account_status ≠ DISABLED` |
| 查看会话与消息（含订单会话） | `account_status ≠ DISABLED` |
| 发送消息 | 非 SUSPENDED 可发；SUSPENDED 用户仅可在**已有订单会话**内发送（履约沟通），不能发起新的商品咨询 |
| 发布/上架商品、发布求租 | `VERIFIED` ∧ 非 SUSPENDED ∧ 无生效 PUBLISH_BAN |
| 创建订单 | `VERIFIED` ∧ 非 SUSPENDED ∧ 无生效 NEW_ORDER_BAN |
| 提交评价 | `VERIFIED` ∧ 非 SUSPENDED |
| 履行已有订单（接单/取消/变更/交接/款项/归还/提纠纷） | `account_status ≠ DISABLED`（SUSPENDED 不阻断履约） |
| 发起申诉与案件 | `account_status ≠ DISABLED` |

- SUSPENDED 语义：禁止一切“新业务”入口，保留履约与申诉——有进行中的租赁仍能完成归还与纠纷处理。
- DISABLED 语义：只读账号，所有写操作拒绝（`FORBIDDEN`），必要履约由管理员代操作（异常关闭等后台接口）。
- 账号状态推导：存在生效 ACCOUNT_SUSPENDED → `SUSPENDED`；最后一条过期/撤销/复核撤销时恢复 `ACTIVE`（已被人工 DISABLED 的不恢复）。其他限制类型不改变账号状态。
- 每次处罚过期（[01](01-infrastructure.md) 定时任务）、撤销、申诉复核都在同事务内重算一次账号状态。
- 信用分不在本期实现；若运营启用，须同时提供初始分、扣分范围与恢复规则（见主方案 §6.6）。

## 4. 验收点

- 处罚后仍有进行中的租赁：受限用户仍能归还、提交证据、申诉（限制类型只按能力生效，不一刀切）。
- 处罚叠加：PUBLISH_BAN（未到期）+ ACCOUNT_SUSPENDED 的用户，撤销暂停后发布仍被 PUBLISH_BAN 阻止；两者都到期后全部恢复，无需额外操作。
- 超窗申诉被拒（`APPEAL_WINDOW_CLOSED`）；每笔处罚仅一次申诉。
- 纠纷开启不自动完成订单、不释放占用；纠纷解决后自动完成判定恢复（由 05 在下一笔确认动作时重算）。
- 处罚生效立即限制对应能力；到期/撤销后自动恢复；ITEM_TAKEDOWN 批量下架可追溯（审计 + 案件关联）。
- 复核结果维持/减轻/撤销均留痕并通知申诉人；后台处置必填理由。
