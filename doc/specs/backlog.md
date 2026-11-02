# 待实现需求（规格冻结）

本文只描述**尚未实现**的需求。实现完成后：把对应内容并入 `doc/backend/05-trade.md`、`doc/backend/08-demand.md`、`doc/api.md` 与前端模块文档，然后删除本文中的该条目。

四项需求按依赖顺序排列，建议按此顺序实现。

---

## 1. 交易约定改为双方均可发起（统一）

### 1.1 目标

商品会话里，买方和物主都可以发起交易约定；一条约定由一方发起、另一方确认，拒绝后可重新发起，双方都能修改条款。

### 1.2 规则

- **发起资格**：`ITEM` 会话的任一参与者，认证通过、账号未停用；`ORDER` 会话不适用（只读订单沟通）。
- **条款**：发起方填写全部条款（成交价 / 租金 / 押金 / 租期 / 面交点与时间），与现在物主发起完全一致，不区分“报价”和“确认价”。
- **订单归属不随发起人变化**：`trade_order.owner_id` 恒为商品物主、`buyer_id` 恒为会话另一方；新增 `initiator_id` 记录是谁发起。
- **确认**：双方各自确认，确认同一修订才锁定。
- **修改**：任一方可改（沿用现有 `PATCH`），修订号 +1 并清空双方确认。
- **拒绝**：仅**对方**可拒绝（相对发起人）。
- **撤回**：仅**发起方**可撤回。
- **重新发起**：拒绝/撤回后可直接再次发起（现有“同会话至多一个待确认约定”的限制保留）。
- **幂等键归属**：由 `owner_id` 改为 `initiator_id`。

### 1.3 改动点

**数据库**（`schema.sql`，空库脚本直接改）

```sql
-- trade_order
initiator_id bigint not null references app_user(id),
-- 唯一约束由 (owner_id, idempotency_key) 改为 (initiator_id, idempotency_key)
```

**后端**

- `TradeAgreementService.send`：参数由 `sellerId` 改为 `actorId`；校验从“必须是物主”改为“必须是会话参与者”；`item` 仍从会话取；`buyerId/ownerId` 按商品与参与者推导。
- `TradeOrderService.allowedActions`：按“是否发起人”而非“是否物主”返回：
  - 发起人：`[withdraw, edit]`（已确认则 `[withdraw, edit]`）
  - 对方：`[confirm, edit, reject]`（已确认则 `[edit]`）
- 限流 `ORDER_CREATE` 改为按发起人计。
- 通知、交易卡片、`AGREEMENT_SENT` 事件补充发起人信息；`DemandQueryPort.isOrderableDemand` 仍按 `buyerId`（求租发布者）校验。
- `OrderDto` / `TradeAgreementDto` 增加 `initiatorId`、`initiatedBy: OWNER|BUYER`。

**前端**

- 会话页「发起约定」入口对所有参与者开放（现在只有物主可见）。
- 约定卡片与交易卡片显示“你发起 / 对方发起”。
- 订单详情显示发起方。

### 1.4 边界

- 发起人必须是会话参与者，不能替对方发起。
- 发起后商品仍不占用，双方确认才锁货（不变）。
- 同一会话仍只允许一个待确认约定。

### 1.5 验收

1. 买方在会话里发起约定，物主能看到并确认/拒绝/修改。
2. 物主发起时，买方同样可确认/拒绝/修改。
3. 发起方撤回成功，对方拒绝成功；拒绝后任一方可重新发起。
4. 双方确认同一修订后锁定；修改后旧确认失效。
5. 同一幂等键重复提交返回原约定；不同内容报 `DUPLICATE_CLIENT_KEY`。

---

## 2. 求租反向下单（物主主动联系求租者）

### 2.1 目标

物主在求租墙看到需求后，主动选择自己的一件在租商品联系求租者，直接建立会话；后续约定、订单、交接完全复用现有租赁流程。

### 2.2 已确认决策

| 编号 | 决策 | 结论 |
|---|---|---|
| A1 | 需求成交后其他会话 | 显示“交易已完成”，系统强制取消，无法再发起约定，强行发起报“交易已完成” |
| A2 | 会话粒度 | 以订单为单位：每个（需求, 物主）一个会话，只承载一笔成交；不同物主各自独立会话 |
| A3 | 需求结束后的会话 | 仍可聊天，但不能再发起约定 |
| A4 | 物主没有在租商品时 | 点「联系」后抽屉空态提示“你还没有在租商品”，给“去发布商品”入口 |
| B | 约定发起方 | 双方均可，规则同第 1 节 |
| 入口 | 位置 | 求租墙卡片右下角「联系」按钮；需求详情页同样按钮兜底 |

### 2.3 数据模型

```sql
-- conversation：记录来源需求
alter table conversation add column source_demand_id bigint references rental_demand(id);

create table demand_contact (
    id              bigint generated always as identity primary key,
    demand_id       bigint not null references rental_demand(id),
    owner_id        bigint not null references app_user(id),
    item_id         bigint not null references item(id),
    conversation_id bigint not null references conversation(id),
    status          varchar(12) not null default 'OPEN',   -- OPEN / ORDERED / CLOSED
    order_id        bigint references trade_order(id),      -- 成交后回填
    created_at      timestamptz not null default now(),
    constraint uk_contact_demand_owner unique (demand_id, owner_id)
);
create index idx_contact_demand on demand_contact (demand_id, status);
create index idx_conversation_demand on conversation (source_demand_id);
```

`uk_contact_demand_owner` 落实 A2：一个物主对一条需求只能有一个会话。

### 2.4 接口

**POST `/api/v1/demands/{id}/contact`**（学生端）

```json
// 请求
{ "itemId": "88", "message": "你好，这件西装可以租给你，方便明天面交吗？" }
// 201 新建 / 200 已存在
{ "conversationId": "120", "contactId": "7" }
```

校验顺序：

1. 登录 + 认证通过 + 账号未停用
2. 需求存在、`ACTIVE`、未过期（否则 `DEMAND_NOT_ACTIVE`）
3. 需求发布者 ≠ 我（否则 `VALIDATION_ERROR`“不能联系自己的求租”）
4. 商品存在、`ownerId = 我`、`APPROVED`、`forRent = true`、`AVAILABLE`、`categoryId` 与需求一致
5. 已有 `demand_contact(demand, owner)` → 直接返回原会话（幂等，不新建）
6. 建/复用 `ITEM` 会话（同一商品同两人复用），写入 `source_demand_id`，建 `demand_contact`，可选写入首条消息，通知求租者

**GET `/api/v1/demands/{id}/contacts`**（发布者、后台）

```json
[{ "id":"7", "owner":{"id":"3","nickname":"小红","avatarFileId":"501"},
   "item":{"id":"88","title":"黑色西装 M 码","image":"502","dailyRentCents":"600"},
   "conversationId":"120", "status":"OPEN", "orderId":null, "createdAt":"..." }]
```

**GET `/api/v1/conversations/{id}`**：返回值增加 `sourceDemand: {id, title, status}`（无则 null）。

### 2.5 状态联动（A1）

触发点：订单 `COMPLETED` 且 `source_demand_id` 非空。

同一事务内：

1. 需求 → `RESOLVED`，`resolved_at = now`
2. 该需求下其他 `demand_contact` → `CLOSED`；成交的那条 → `ORDERED` 并回填 `order_id`
3. 其他会话中**未终态订单** → `CANCELLED`（原因“求租已成交”），释放占用，商品按规则恢复 `AVAILABLE`，写事件与通知
4. 其他会话中**待确认约定** → 直接取消（随订单取消）
5. 通知其他物主：`DEMAND_RESOLVED`
6. 前端按“需求已解决 + 本会话无已完成订单”显示横幅：**“该求租已通过其他物主完成交易，本会话已结束（仍可聊天）”**

发约定时：需求非 ACTIVE → 报 `DEMAND_NOT_ACTIVE`，文案区分“已成交”与“已过期”。

### 2.6 页面

1. **求租墙卡片**：右下角「联系」按钮（自己发布的不显示）；未认证点击提示先认证
2. **需求详情页**：物主「联系 TA」；发布者新增「回应你的物主」列表（商品、昵称、时间、状态）
3. **联系抽屉**：列出自己在租且可用的同品类商品；空态按 A4 处理；可选填招呼语
4. **会话页**：头部标注“来自求租：XXX”；需求结束后显示横幅，禁用「发起约定」
5. **订单详情**：显示“来源求租：XXX”，可跳回需求
6. **管理端需求详情**：可见回应列表

### 2.7 通知

| 事件 | 接收人 | 文案 |
|---|---|---|
| 物主联系 | 求租者 | “XX 想出租《商品》给你” |
| 求租已成交 | 其他物主 | “该求租已结束” |

### 2.8 验收

1. 物主在求租墙点「联系」→ 选商品 → 会话建立，求租者收到通知
2. 重复点击返回原会话，不重复创建
3. 非本人商品、不可租商品、非 ACTIVE 需求、自己的需求 → 明确报错
4. 多个物主可分别联系同一需求，各自独立会话
5. 任一订单完成 → 需求「已解决」，其余会话显示结束横幅、不能再发约定、其他物主收到通知
6. 其余会话仍可正常聊天
7. 订单详情可回溯来源需求

### 2.9 风险

强制取消其他进行中订单是较强动作（可能已锁货），实现时必须：同事务释放占用、恢复商品状态、写 `ORDER_CANCELLED` 事件、通知双方，并在会话里留下系统消息说明原因。

---

## 3. 交接确认按钮强化（前端 P0）

### 3.1 问题

约定双方确认后，订单详情页的交接入口是 `primary ghost` 浅色按钮，埋在第三张卡片里；对方提交后，确认按钮藏在交接单页最底部，用户不知道该点哪里。

### 3.2 方案（只做订单详情页）

**① 顶部“下一步”行动条**（状态条下方）

| 阶段 | 我的处境 | 文案 | 主按钮 |
|---|---|---|---|
| 待交接 | 我没提交 | 下一步：完成面交后提交交接单 | 提交交接单 |
| 待交接 | 对方已提交、我没确认 | 对方已提交交接单，等待你确认 | 确认交接单 |
| 租出中 | 临近归还 | 下一步：归还时提交归还交接单 | 提交归还交接单 |
| 待归还 | 对方已提交归还单 | 对方已提交归还交接单，等待你确认 | 确认交接单 |
| 待确认约定 | 未双方确认 | 保持现有提示 | 确认约定 |

**② 按钮层级**：主操作用实心 `primary` + `size="large"` + 图标；次要 `default`；破坏性（拒绝、取消、纠纷）用 `text`，靠右。

**③ 交接单页**：提交/确认按钮改为底部固定操作栏（sticky），从详情页进入时自动滚动到确认区。

### 3.3 数据来源

订单详情接口已返回 `handovers`（kind、status、submittedBy）与 `allowedActions`，前端即可判断，**不需要改后端**。判断逻辑从交接单页抽取复用，避免两套。

### 3.4 验收

1. 双方确认约定后，订单详情首屏可见“下一步”行动条与实心主按钮
2. 对方提交交接单后，我在详情页看到“确认交接单”按钮，点击直接到确认位置
3. 手机上按钮无需滚到页面底部才能看到确认入口

---

## 4. 浏览器提醒（前端 P1，默认配置）

### 4.1 范围

- 仅**聊天消息**触发
- 形式：站内弹窗 + 标题闪烁；提示音默认关闭
- 默认：弹窗开、声音关
- **不做**桌面系统通知（需 HTTPS），不做 Web Push

### 4.2 规则

- 轮询发现聊天未读数**增加**时触发（现有 15s 轮询）
- 同一会话 30 秒内只弹一次，显示最新一条并折叠“+N 条”
- 用户正在该会话页时不弹
- 点击弹窗进入对应会话
- 标签页标题显示未读数，切回后恢复
- 提醒设置（弹窗/声音）存 `localStorage`，入口放顶栏

### 4.3 验收

1. 收到新消息时右上角弹出提示，点击可进会话
2. 连续多条只弹一次并显示条数
3. 关闭弹窗开关后不再提示；声音开关生效
4. 标签页标题出现未读数，切回后恢复

---

## 5. 明确不做

- 管理员新增/删除品类（维持现状：只能改配置，加品类写库）
- 需求续期、匹配主动通知、管理端回应列表（归 P1/P2）
- 新增 `DEMAND` 会话类型（复用 `ITEM`）
- 桌面系统通知、Web Push
- 交接 CTA 的订单列表页快捷操作（P1，暂不做）

---

## 6. 实现顺序

1. **第 1 项**（约定双方发起）：动 `trade_order` 与 05 核心，先做，后面求租依赖它。
2. **第 2 项**（求租反向下单）：建表 + 接口 + 页面 + 状态联动。
3. **第 3 项**（交接 CTA）：纯前端。
4. **第 4 项**（浏览器提醒）：纯前端。

每项单独提交；完成后同步更新对应模块文档与 `doc/api.md`，并从本文删除。
