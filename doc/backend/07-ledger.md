# 校循环 AI 后端 · 07 服务台账与导出模块

模块包 `com.educycle.ledger`。职责：平台服务收支记录（清洁费等）、线下款项台账查询、CSV 导出。

边界：**商品持有者收益、平台服务收入和押金记录必须分开。** 本模块只记录“谁、以什么身份、多少金额、谁确认”；不对接支付、不持有余额；是否满足结清由 trade（05）判定。只有平台实际提供服务且确认收取的金额进入平台收入台账；押金和物主收入（货款/租金）不进入平台收入。

## 1. 数据表（V5__governance_ledger.sql）

```sql
create table service_ledger (
    id               bigint generated always as identity primary key,
    item_name        varchar(64) not null,
    direction        varchar(8) not null,
    amount_cents     bigint not null,
    order_id         bigint references trade_order(id),
    fund_id          bigint references fund_record(id),
    provider_id      bigint not null references app_user(id),
    payee_id         bigint not null references app_user(id),
    confirmed_by     bigint not null references app_user(id),
    evidence_file_id bigint references file_object(id),
    note             text not null default '',
    created_at       timestamptz not null default now(),
    constraint ck_ledger_direction check (direction in ('INCOME','EXPENSE')),
    constraint ck_ledger_amount check (amount_cents >= 0)
);
create unique index uk_ledger_fund on service_ledger (fund_id) where fund_id is not null;
create index idx_ledger_time on service_ledger (created_at desc);
```

写入规则：

- INCOME（服务费收入）：SERVICE_FEE 款项双方确认结清、且收款方为平台运营账号（`educycle.platform.service-uid`）时，由 05 的完成判定同事务 upsert（`fund_id` 唯一约束保证同一业务来源唯一入账）。
- EXPENSE（成本）：清洁耗材、物料打印等由后台手工录入，须附凭证或说明。
- 手工录入只允许 EXPENSE；INCOME 只能由款项确认产生，防止重复记账。
- 利润口径：录入成本后才能计算；不把收入相加后称为净利润（展示在 09 统计）。

## 2. 接口（管理端，REVIEWER 或 ADMIN）

### 2.1 台账查询

#### GET /api/v1/admin/ledger/funds — 线下款项台账
- 查询参数：`from`、`to`（日期，必填）、`fundType`、`orderNo`、`settlement`、`confirmed`（true=双方已确认）、`page`、`size`
- 响应：`{items:[{orderNo, fundId, type, amountCents, payerNickname, payeeNickname, settlement, dueContext, payerDeclaredAt, payeeConfirmedAt, note}], ...}`
- 用途：核对货款/租金/押金/退押金/调整的真实确认情况；押金单列，不计入任何收入合计。

#### GET /api/v1/admin/ledger/service — 服务收支台账
- 查询参数：`from`、`to`、`direction`、`page`、`size`
- 响应：`{items:[{id, itemName, direction, amountCents, orderNo|null, fundId|null, providerNickname, payeeNickname, confirmedByNickname, evidenceFileId|null, note, createdAt}], ...}`

#### POST /api/v1/admin/ledger/service — 录入成本
- 请求：`{itemName, amountCents, orderId?, providerId, payeeId, evidenceFileId?, note}`
- 规则：`direction` 固定 EXPENSE；itemName 1–64；凭证文件（evidence）可选但推荐；记审计。
- 响应：201 台账行。

### 2.2 导出

#### GET /api/v1/admin/ledger/export — CSV 导出
- 查询参数：`type`（FUNDS | SERVICE | ORDERS）、`from`、`to`（必填）、以及对应台账的筛选参数。
- 响应：`text/csv` 附件流，`Content-Disposition: attachment; filename="educycle-<type>-<from>-<to>.csv"`。
- 规则：
  - 导出范围与后台权限一致，遵循页面筛选条件；默认脱敏（学号前 4 后 2、姓名中间 `*`）。
  - 涉及演示账号（`is_demo = true`）的行带“演示标记”列，导出时可识别、不参与运营统计合计（09）。
  - 单次导出上限 10000 行；超范围返回 `VALIDATION_ERROR`。
  - 单元格以 `=、+、-、@` 开头的用户文本前置 `'` 转义，防止表格软件公式注入；CRLF 换行；UTF-8 带 BOM。
  - 导出动作记审计（操作者、类型、范围、行数）。

列定义（三类导出金额各自分列，不合并求和）：

| type | 列 |
|---|---|
| FUNDS | 订单号、款项类型（货款/租金/押金/退押金/服务费/调整）、金额（分）、付款人、收款人、结算方式、收取时点、声明时间、确认时间、备注 |
| SERVICE | 日期、服务项目、方向（收入/支出）、金额（分）、关联订单号、提供者、收款人、确认人、备注 |
| ORDERS | 订单号、类型、阶段、创建时间、完成时间、买方昵称、物主昵称、货款/租金金额、押金、服务费 |
