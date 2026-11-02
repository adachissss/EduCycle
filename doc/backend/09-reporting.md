# 校循环 AI 后端 · 09 评价与运营统计模块

模块包 `com.educycle.reporting`。职责：完成订单双方互评、评价展示与治理、运营统计（漏斗、租售金额、周转、平台收支、纠纷、AI 指标）、后台概览。

边界：读取事实数据，优先使用 SQL 聚合，不另建数据仓库。演示账号（`app_user.is_demo = true`）默认不计入统计；需要查看时显式传 `includeDemo = true`。

## 1. 数据表（db/schema.sql）

```sql
create table review (
    id          bigint generated always as identity primary key,
    order_id    bigint not null references trade_order(id),
    reviewer_id bigint not null references app_user(id),
    target_id   bigint not null references app_user(id),
    score       smallint not null,
    content     text not null default '',
    status      varchar(8) not null default 'VISIBLE',
    created_at  timestamptz not null default now(),
    constraint uk_review unique (order_id, reviewer_id),
    constraint ck_review_score check (score between 1 and 5),
    constraint ck_review_status check (status in ('VISIBLE','HIDDEN'))
);
create index idx_review_target on review (target_id, status);
```

## 2. 评价接口

### 2.1 学生端

#### POST /api/v1/orders/{id}/reviews
- 请求：`{score: 1-5, content?}`（≤ 200 字）
- 规则：订单 COMPLETED；评价人是订单参与者且非 target；被评价人 = 对方；每人每单一次（唯一约束）。
- 响应：201 评价对象。

#### GET /api/v1/orders/{id}/reviews
- 响应：`{items:[{id, reviewerNickname, score, content, status, createdAt}]}`（仅参与者与后台）
- 可见性：学生端参与者仅见 VISIBLE；后台见全部状态（含 HIDDEN）

#### GET /api/v1/users/{id}/reviews — 公开评价
- 查询参数：`page`、`size`
- 响应：`{items:[{score, content, createdAt, orderType}], avgScore, count}`（仅 VISIBLE）
- 用途：公开用户主页、商品详情物主卡展示履约评价。

### 2.2 管理端

| 接口 | 说明 |
|---|---|
| `GET /admin/reviews?status&page` | 评价列表 |
| `POST /admin/reviews/{id}/hide` | `{reason}` 隐藏被举报评价；记审计 |
| `POST /admin/reviews/{id}/show` | 恢复显示；记审计 |

## 3. 运营统计（管理端）

### 3.1 后台概览

#### GET /api/v1/admin/overview
- 响应：`{pendingVerifications, pendingItems, pendingDemands, openCases, pendingAppeals, overduePendingOrders, newOrders24h, activeItems}`
- 供后台首页待办使用；各计数为当前时刻快照。

### 3.2 转化漏斗

#### GET /api/v1/admin/reports/funnel?from&to
- 批次口径：统计期内发布商品（`item.created_at` 在区间内）为同一批次，关联其商品/会话/订单；观察截止为当前时间。不把不同时间窗的独立总量直接相除。
- 响应：

```json
{
  "batch": { "from": "2026-10-20", "to": "2026-10-26", "itemsInBatch": 34 },
  "itemsPublished": 34,
  "itemsApproved": 30,
  "consultations": 18,
  "ordersCreated": 9,
  "ordersAccepted": 7,
  "handoversDone": 6,
  "completed": { "sale": 3, "rental": 2 }
}
```

- 定义：
  - consultations：批次内商品上“学生首次发送有效消息”形成的会话数（同一学生同一商品不重复累计）。
  - ordersCreated / ordersAccepted / handoversDone / completed：批次商品关联订单，按阶段计数。
  - completed 中 rental 只计已完成（归还结清）租赁，租出中不算。

### 3.3 汇总统计

#### GET /api/v1/admin/reports/summary?from&to&includeDemo
- 响应：

```json
{
  "period": { "from": "2026-10-20", "to": "2026-10-26" },
  "orders": { "created": 12, "completedSale": 3, "completedRental": 2 },
  "amounts": {
    "saleAmountCents": 24000,
    "rentAmountCents": 5400,
    "avgDailyRentCents": 675
  },
  "avgCycleHours": { "sale": 160, "firstRental": 96 },
  "platform": { "serviceIncomeCents": 3600, "serviceCostCents": 800, "serviceNetCents": 2800 },
  "disputes": { "count": 1, "rate": 0.083 },
  "reviews": { "count": 5, "avgScore": 4.6, "distribution": { "1": 0, "2": 0, "3": 0, "4": 1, "5": 4 } },
  "ai": { "calls": 42, "successRate": 0.95, "avgDurationMs": 3200, "adoptions": 18 }
}
```

- 口径（与主方案 §9 一致）：
  - saleAmountCents：已完成出售订单的约定最终价（`unit_price_cents`，聊天约定协商结果）合计，不含押金与平台服务费。
  - rentAmountCents：已完成租赁订单的约定租金（`base_rent_cents`）合计，不含押金与服务费（款项线下处理，平台不登记逐笔调整）。
  - avgDailyRentCents：确认租金 ÷ 对应计费天数合计，不直接平均挂牌日租价。
  - avgCycleHours：商品通过审核并上架至首次完成交易的时长；sale 与 firstRental 分别展示。
  - platform：service_ledger 的 INCOME / EXPENSE 合计；不把交易额记成平台收入；未录入成本时 net 不展示为净利润。
  - disputes.rate：同一订单创建批次中发生纠纷的订单数 ÷ 该批次有效订单数，批次与观察截止时间随 from/to 明确。
  - reviews：已评价完成订单的分数分布与均分，附评价数量。
  - ai：调用成功率、耗时、建议采纳次数（用户在 AI 草稿基础上未改动核心字段即提交计采纳，口径可配置）；审核准确率需人工标注样本，不在本接口自动给出。

### 3.4 单件资产周转

#### GET /api/v1/admin/reports/item-lifecycle?itemId
- 响应：

```json
{
  "itemId": "88",
  "rentals": [
    { "orderNo": "OD...1", "rentDays": 2, "rentCents": 1200, "completedAt": "2026-10-21T00:00:00Z" }
  ],
  "sale": { "orderNo": "OD...9", "amountCents": 7000, "completedAt": "2026-10-25T00:00:00Z" },
  "totalRentDays": 2, "totalRentCents": 1200, "lifecycleTotalCents": 8200
}
```

- 单件资产收益归属物主；lifecycleTotal = 确认租金 + 最终出售货款（未售出则为 null 并仅展示租金部分）。

## 4. 验收点

- 未成交订单不能评价；每人每单仅评价一次；评价对象只能是对方。
- 漏斗使用相同商品发布批次与观察截止时间，不把不同时间窗总量相除。
- 租出不算租赁已完成；交易额不记成平台收入；押金不出现在任何收入合计。
- 演示账号数据默认不计入统计，导出中可识别（is_demo）。
- 每个指标可追溯数据来源（SQL 与表一一对应，代码评审可查）。
