# 校循环 AI 后端 · 03 品类与商品模块

模块包 `com.educycle.catalog`。职责：品类配置（属性定义、基础检查模板、参考参数）、商品发布/编辑/列表/详情/上下架、商品审核。

边界：维护“实物描述与审核状态”；实物占用（AVAILABLE/OCCUPIED/RENTING_OUT/SOLD 的流转）由 trade（05）在事务中更新，本模块只读展示、只处理物主/管理员的上下架动作。

## 1. 数据表（db/schema.sql）

```sql
create table category (
    id                bigint generated always as identity primary key,
    code              varchar(32) not null,
    name              varchar(64) not null,
    sale_enabled      boolean not null default true,
    rental_enabled    boolean not null default true,
    attribute_schema  jsonb not null default '[]',
    handover_template jsonb not null default '[]',
    reference_price   jsonb,
    sort              int not null default 0,
    created_at        timestamptz not null default now(),
    updated_at        timestamptz not null default now(),
    constraint uk_category_code unique (code)
);

insert into category (code, name, sale_enabled, rental_enabled, attribute_schema, handover_template, reference_price, sort) values
 ('TEXTBOOK', '教材教辅', true, true,
  '[{"key":"title","label":"书名","type":"text","required":true},
    {"key":"isbn","label":"ISBN","type":"text","required":false},
    {"key":"edition","label":"版次","type":"text","required":false},
    {"key":"publisher","label":"出版社","type":"text","required":false}]',
  '["核对书名与版次一致","检查有无缺页、破损","检查有无笔记或标注","检查随书讲义/资料是否齐全"]',
  '{"saleRange":[200,15000],"dailyRentRange":[100,500]}', 1),
 ('FORMAL_WEAR', '面试正装', true, true,
  '[{"key":"size","label":"尺码","type":"select","options":["XS","S","M","L","XL","XXL","3XL"],"required":true},
    {"key":"color","label":"颜色","type":"text","required":false}]',
  '["检查污渍、异味","检查纽扣、拉链、里衬","核对尺码与颜色","检查衣架/防尘袋等配件"]',
  '{"saleRange":[3000,30000],"dailyRentRange":[500,1500]}', 2),
 ('DIGITAL_ACCESSORY', '数码配件', true, true,
  '[{"key":"brand","label":"品牌","type":"text","required":true},
    {"key":"model","label":"型号","type":"text","required":false},
    {"key":"interface","label":"接口","type":"select","options":["USB-C","Lightning","USB-A","其他"],"required":false}]',
  '["检查外观破损","检查接口完好","检查数据线/包装等配件","通电测试基本功能"]',
  '{"saleRange":[500,20000],"dailyRentRange":[200,1000]}', 3);
```

- `attribute_schema`：数组，元素 `{key, label, type: text|select, options?, required}`；商品 `attrs` 按此校验（必填、类型、枚举值）。
- `handover_template`：基础检查项文案数组，作为交接单模板（05）；后台可修改，已生成的交接单不受影响。
- `reference_price`：`{saleRange:[min,max], dailyRentRange:[min,max]}`（分），仅作为 AI 双轨定价与运营的参考参数，不是成交价。
- 品类配置修改（含模板、开关）只影响后续行为，不覆盖已有订单快照。

```sql
create table item (
    id                bigint generated always as identity primary key,
    owner_id          bigint not null references app_user(id),
    category_id       bigint not null references category(id),
    title             varchar(80) not null,
    description       text not null default '',
    condition_grade   varchar(16) not null,
    flaws             text not null default '',
    accessories       jsonb not null default '[]',
    for_sale          boolean not null default false,
    sale_price_cents  bigint,
    for_rent          boolean not null default false,
    daily_rent_cents  bigint,
    deposit_cents     bigint not null default 0,
    min_rent_days     smallint,
    max_rent_days     smallint,
    service_fee_cents bigint not null default 0,
    service_fee_note  varchar(128) not null default '',
    attrs             jsonb not null default '{}',
    review_status     varchar(16) not null default 'DRAFT',
    review_reason     varchar(255),
    reviewed_by       bigint references app_user(id),
    reviewed_at       timestamptz,
    availability      varchar(16) not null default 'AVAILABLE',
    published_at      timestamptz,
    created_at        timestamptz not null default now(),
    updated_at        timestamptz not null default now(),
    search_text       text not null generated always as (title || ' ' || description) stored,
    constraint ck_item_grade check (condition_grade in ('LIKE_NEW','VERY_GOOD','GOOD','FAIR')),
    constraint ck_item_review_status check (review_status in ('DRAFT','PENDING','APPROVED','REJECTED')),
    constraint ck_item_availability check (availability in ('AVAILABLE','OCCUPIED','RENTING_OUT','SOLD','OFF_SHELF')),
    constraint ck_item_trade_mode check (for_sale or for_rent),
    constraint ck_item_sale_price check (not for_sale or (sale_price_cents is not null and sale_price_cents > 0)),
    constraint ck_item_rent_price check (not for_rent or (daily_rent_cents is not null and daily_rent_cents > 0)),
    constraint ck_item_deposit check (deposit_cents >= 0),
    constraint ck_item_fee check (service_fee_cents >= 0),
    constraint ck_item_rent_days check (min_rent_days is null or min_rent_days >= 1),
    constraint ck_item_rent_range check (min_rent_days is null or max_rent_days is null or max_rent_days >= min_rent_days)
);
create index idx_item_list on item (category_id, review_status, availability, created_at desc);
create index idx_item_owner on item (owner_id, availability, created_at desc);
```

字段与状态说明：

- 一条 `item` 代表一件实物，库存恒为 1；“仅出售 / 仅出租 / 租售皆可”由 `for_sale` / `for_rent` 表达，至少启用一种（数据库约束）。
- `condition_grade`：LIKE_NEW 全新/几乎全新、VERY_GOOD 九成新、GOOD 七成新、FAIR 五成新及以下（展示文案由前端负责）。
- `accessories`：配件清单（字符串数组），发布时填写，交接时逐项核对。
- `service_fee_cents` / `service_fee_note`：租赁归还后的清洁等服务费，发布时明示（如“3 元/次”），作为约定参考项写入订单快照；款项线下处理，平台不经手；为 0 表示不提供。
- `review_status`（审核）与 `availability`（可交易）分离存储：
  - DRAFT 草稿、PENDING 待审、APPROVED 通过、REJECTED 驳回；
  - AVAILABLE 可用、OCCUPIED 已占用（交易约定双方确认同一修订后占用；待确认期间不占用）、RENTING_OUT 租出中、SOLD 已售出、OFF_SHELF 已下架（物主主动、待清洁/维修、违规下架）。
- 商品图片存 `file_attachment`（`business_type='item_image'`，按 `sort` 排序，最多 9 张）；卡片首图取 `sort=0`。
- 列表查询使用 `search_text` 的 `ILIKE`；数据量增长后再评估 pg_trgm 索引。
- 已有关联订单的商品不物理删除；被订单快照引用的图片文件永久保留（编辑替换图片时旧文件 `retention_until` 置空）。

## 2. 接口

### 2.1 学生端

#### GET /api/v1/categories
- 响应：`[{id, code, name, saleEnabled, rentalEnabled, attributeSchema}]`，供发布表单渲染。

#### GET /api/v1/items — 商品列表
- 查询参数：`keyword`、`categoryId`、`mode`（sale|rent，缺省=全部）、`priceMin`、`priceMax`（分，仅 `mode` 明确时有效，作用于该模式单价）、`page`、`size`
- 过滤：`review_status = 'APPROVED'` 且 `availability IN ('AVAILABLE','OCCUPIED','RENTING_OUT')`（占用的商品展示但标注状态，避免误导为可立即购买）。
- 响应：`{items:[{id, title, images[≤3], categoryId, categoryName, conditionGrade, forSale, salePriceCents, forRent, dailyRentCents, availability, owner:{id, nickname, avatarFileId}}], page, size, total}`

#### GET /api/v1/items/mine — 我的商品
- 查询参数：`status`（all|draft|pending|approved|rejected|off_shelf|sold|occupied|renting_out，缺省 all）
- 响应：列表 + `reviewStatus`、`reviewReason`、完整图片。

#### POST /api/v1/items — 发布商品
- 请求：`{categoryId, title, description, conditionGrade, flaws, accessories[], imageFileIds[], attrs, forSale, salePriceCents?, forRent, dailyRentCents?, depositCents?, minRentDays?, maxRentDays?, serviceFeeCents?, serviceFeeNote?, submit}`
- 响应：201 `{id, reviewStatus}`
- 规则：
  - 需认证通过，否则 `VERIFICATION_REQUIRED`；处于发布限制（PUBLISH_BAN）期间 `SANCTION_BLOCKED`。
  - 至少一种交易方式；启用出售需售价 > 0；启用出租需日租 > 0、押金 ≥ 0、`minRentDays` ≥ 1。
  - 品类的 `sale_enabled` / `rental_enabled` 必须对应开启，否则 VALIDATION_ERROR。
  - `attrs` 按品类 `attribute_schema` 校验：必填项、select 取值范围；未知 key 拒绝。
  - 图片必须是本人上传的 `item_image`，数量 ≤ 9，按传入顺序写 `sort`。
  - `submit=true` 进入 PENDING 并通知后台；`false` 保存为 DRAFT。
  - 文件绑定与商品创建同事务。

#### GET /api/v1/items/{id} — 商品详情
- 响应：`{id, title, description, conditionGrade, flaws, accessories, images[], categoryId, categoryName, attrs, forSale, salePriceCents, forRent, dailyRentCents, depositCents, minRentDays, maxRentDays, serviceFeeCents, serviceFeeNote, availability, publishedAt, owner:{id, nickname, avatarFileId, rating:{avgScore, count}|null}}`
- 可见性：他人只能看到 `APPROVED` 的商品，否则 404；物主与后台可见全部状态（物主/后台视角额外返回 `reviewStatus`、`reviewReason`）。
- `owner.rating` 由评价模块（09）提供，未实现期间为 null。

#### PATCH /api/v1/items/{id} — 编辑（物主）
- 请求：同发布字段的部分集合（缺省不变更）。
- 规则：
  - `OCCUPIED` / `RENTING_OUT` / `SOLD` 状态下不允许编辑（CONFLICT）。
  - 价格类字段（售价、日租、押金、服务费）变更不触发重审；内容类字段（标题、描述、图片、品类、瑕疵、属性、配件）变更使 `review_status` 回到 PENDING（重审期间保持可交易，已有订单按快照履行；驳回则下架并通知）。
  - 更换图片时旧图片文件保留（`retention_until` 置空）。

#### POST /api/v1/items/{id}/publish — 提交审核（物主）
- 仅 DRAFT → PENDING；其余状态 CONFLICT。

#### POST /api/v1/items/{id}/shelf — 上下架（物主）
- 请求 `{on}`
- 下架：仅 `availability = AVAILABLE` 可下架（占用中/租出中/已售出 CONFLICT）→ OFF_SHELF。下架只阻止新交易，不取消已有订单。
- 上架：需 `reviewStatus = APPROVED` 且当前 OFF_SHELF → AVAILABLE。

#### GET /api/v1/users/{id}/items — 公开用户主页商品
- 登录用户可访问；只返回该物主 `APPROVED` 且 `AVAILABLE` 的商品（在售/在租），分页 `page/size`。
- 用于公开用户主页的“在售/在租”Tab。

### 2.2 管理端（REVIEWER 或 ADMIN）

| 接口 | 说明 |
|---|---|
| `GET /admin/items?reviewStatus&availability&categoryId&keyword&page` | 后台商品查询（含草稿与驳回） |
| `GET /admin/items/{id}` | 后台详情：学生端字段 + 物主信息 + 审核信息 + 关联订单数 |
| `POST /admin/items/{id}/approve` | 审核通过；首次通过写 `published_at`；通知物主；记审计 |
| `POST /admin/items/{id}/reject` | `{reason}` 必填；通知物主；记审计 |
| `POST /admin/items/{id}/takedown` | `{reason}` 违规下架 → OFF_SHELF；OCCUPIED/RENTING_OUT 商品不允许直接下架（CONFLICT“商品处于交易中，请走案件处理”）；记审计 |
| `GET /admin/categories`、`POST /admin/categories`、`PUT /admin/categories/{id}` | 品类配置维护：新增品类（code 唯一）；修改租售开关、属性定义、检查模板、参考参数、排序；修改不影响已生成数据 |

## 3. 核心逻辑

- 列表与详情均为单条 SQL 聚合（join 物主、取首图），无 N+1。
- 审核动作与 `app_user` 无关（商品审核独立于认证审核）。
- 重审判定字段集合：`title, description, imageFileIds, categoryId, flaws, attrs, accessories`。
- 展示文案（成色、状态）由前端映射；后端只返回枚举。

## 4. 验收点

- 未认证用户发布 → `VERIFICATION_REQUIRED`。
- 一条商品记录同时含售价与日租（租售皆可）。
- 改价格不重审；改标题/图片/品类/瑕疵触发重审，且已有订单金额与快照不变。
- 占用中、租出中的商品不能下架、不能编辑、不能被新订单占用（占用由 05 校验）。
- 违规下架不影响进行中的订单与正在使用的实物。
- 图片超限、类型不符、非本人文件被拒绝。
- 品类关闭出租后，该品类商品不能再启用出租方式（已有商品与订单不受影响）。
