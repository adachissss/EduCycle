-- V2__item_messaging.sql · 对应 03 品类与商品 + 04 会话/消息/通知（见 00-overview §6 迁移计划）

-- ========== 03 品类与商品 ==========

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

-- ========== 04 会话、消息与通知 ==========

create table conversation (
    id              bigint generated always as identity primary key,
    kind            varchar(8) not null,
    item_id         bigint references item(id),
    order_id        bigint,
    participant1_id bigint not null references app_user(id),
    participant2_id bigint not null references app_user(id),
    status          varchar(8) not null default 'ACTIVE',
    created_at      timestamptz not null default now(),
    constraint ck_conv_kind check (kind in ('ITEM','ORDER')),
    constraint ck_conv_participants check (participant1_id < participant2_id),
    constraint ck_conv_ref check (
        (kind = 'ITEM' and item_id is not null and order_id is null)
        or (kind = 'ORDER' and order_id is not null and item_id is null)
    )
);
create unique index uk_conv_item on conversation (item_id, participant1_id, participant2_id) where kind = 'ITEM';
create unique index uk_conv_order on conversation (order_id) where kind = 'ORDER';
create index idx_conv_participant on conversation (participant1_id, created_at desc);

create table chat_message (
    id              bigint generated always as identity primary key,
    conversation_id bigint not null references conversation(id),
    sender_id       bigint not null references app_user(id),
    content_type    varchar(8) not null default 'TEXT',
    text            text,
    file_id         bigint references file_object(id),
    client_msg_id   varchar(64) not null,
    status          varchar(8) not null default 'VISIBLE',
    created_at      timestamptz not null default now(),
    constraint ck_msg_type check (content_type in ('TEXT','IMAGE')),
    constraint ck_msg_content check ((content_type = 'TEXT' and text is not null) or (content_type = 'IMAGE' and file_id is not null)),
    constraint uk_msg_client unique (conversation_id, client_msg_id)
);
create index idx_msg_conv on chat_message (conversation_id, id desc);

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
