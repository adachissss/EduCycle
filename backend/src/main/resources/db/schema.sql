-- schema.sql · 完整建库脚本（幂等：if not exists，启动时重复执行安全；
-- 结构变化直接改本文件，已有库需手动同步或重建数据库）


-- ========== 02 账号认证 ==========

create table if not exists app_user (
    id             bigint generated always as identity primary key,
    username       varchar(32) not null,
    password_hash  varchar(100) not null,
    nickname       varchar(32) not null,
    avatar_file_id bigint,
    school         varchar(64) not null default 'default',
    auth_status    varchar(16) not null default 'UNVERIFIED',
    account_status varchar(16) not null default 'ACTIVE',
    role           varchar(16) not null default 'STUDENT',
    is_demo        boolean not null default false,
    last_login_at  timestamptz,
    created_at     timestamptz not null default now(),
    updated_at     timestamptz not null default now(),
    constraint uk_app_user_username unique (username),
    constraint ck_app_user_auth_status check (auth_status in ('UNVERIFIED','PENDING','VERIFIED','REJECTED')),
    constraint ck_app_user_account_status check (account_status in ('ACTIVE','SUSPENDED','DISABLED')),
    constraint ck_app_user_role check (role in ('STUDENT','REVIEWER','ADMIN'))
);
create index if not exists idx_app_user_auth on app_user (auth_status);

-- ========== 01 基础设施 ==========

create table if not exists file_object (
    id              bigint generated always as identity primary key,
    uploader_id     bigint references app_user(id),
    storage_key     varchar(255) not null,
    mime_type       varchar(128) not null,
    size_bytes      bigint not null,
    purpose         varchar(32) not null,
    visibility      varchar(12) not null default 'PRIVATE',
    retention_until timestamptz,
    created_at      timestamptz not null default now(),
    constraint uk_file_storage_key unique (storage_key),
    constraint ck_file_purpose check (purpose in ('ITEM_IMAGE','HANDOVER_PHOTO','HANDOVER_VIDEO','VERIFICATION_PROOF','EVIDENCE','CHAT_IMAGE','AVATAR')),
    constraint ck_file_visibility check (visibility in ('PRIVATE','AUTHENTICATED','PUBLIC')),
    constraint ck_file_size check (size_bytes > 0)
);
create index if not exists idx_file_uploader on file_object (uploader_id);
create index if not exists idx_file_retention on file_object (retention_until);

create table if not exists file_attachment (
    id            bigint generated always as identity primary key,
    file_id       bigint not null references file_object(id) on delete cascade,
    business_type varchar(32) not null,
    business_id   bigint not null,
    sort          int not null default 0,
    created_at    timestamptz not null default now(),
    constraint uk_file_attachment unique (business_type, business_id, file_id)
);
create index if not exists idx_attachment_business on file_attachment (business_type, business_id, sort);

create table if not exists meeting_place (
    id         bigint generated always as identity primary key,
    name       varchar(64) not null,
    area       varchar(128) not null default '',
    note       varchar(255) not null default '',
    active     boolean not null default true,
    created_at timestamptz not null default now(),
    updated_at timestamptz not null default now(),
    constraint uk_meeting_place_name unique (name)
);

create table if not exists notice (
    id           bigint generated always as identity primary key,
    title        varchar(128) not null,
    content      text not null,
    is_current   boolean not null default false,
    published_by bigint references app_user(id),
    published_at timestamptz not null default now()
);
create unique index if not exists uk_notice_current on notice (is_current) where is_current = true;

create table if not exists audit_log (
    id          bigint generated always as identity primary key,
    actor_id    bigint not null references app_user(id),
    action      varchar(64) not null,
    target_type varchar(32),
    target_id   bigint,
    reason      text,
    details     jsonb,
    created_at  timestamptz not null default now()
);
create index if not exists idx_audit_actor_time on audit_log (actor_id, created_at desc);
create index if not exists idx_audit_action_time on audit_log (action, created_at desc);

-- ========== 02 账号认证（续） ==========

create table if not exists refresh_token (
    id         bigint generated always as identity primary key,
    user_id    bigint not null references app_user(id) on delete cascade,
    token_hash varchar(64) not null,
    expires_at timestamptz not null,
    rotated_at timestamptz,
    revoked_at timestamptz,
    created_at timestamptz not null default now(),
    constraint uk_refresh_token_hash unique (token_hash)
);
create index if not exists idx_refresh_token_user on refresh_token (user_id);
alter table refresh_token add column if not exists rotated_at timestamptz;

create table if not exists account_recovery (
    id              bigint generated always as identity primary key,
    user_id         bigint not null references app_user(id) on delete cascade,
    credential_hash varchar(64) not null,
    expires_at      timestamptz not null,
    used_at         timestamptz,
    created_by      bigint references app_user(id),
    created_at      timestamptz not null default now(),
    constraint uk_account_recovery unique (credential_hash)
);

create table if not exists campus_verification (
    id            bigint generated always as identity primary key,
    user_id       bigint not null references app_user(id) on delete cascade,
    school        varchar(64) not null default 'default',
    full_name     varchar(32) not null,
    student_no    varchar(32) not null,
    proof_file_id bigint not null references file_object(id),
    status        varchar(16) not null default 'PENDING',
    reason        varchar(255),
    submitted_at  timestamptz not null default now(),
    reviewed_by   bigint references app_user(id),
    reviewed_at   timestamptz,
    constraint uk_campus_verification_user unique (user_id),
    constraint ck_campus_verification_status check (status in ('PENDING','APPROVED','REJECTED'))
);
create unique index if not exists uk_campus_verification_approved
    on campus_verification (school, student_no) where status = 'APPROVED';


-- ========== 03 品类与商品 ==========

create table if not exists category (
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


create table if not exists item (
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
create index if not exists idx_item_list on item (category_id, review_status, availability, created_at desc);
create index if not exists idx_item_owner on item (owner_id, availability, created_at desc);

-- ========== 04 会话、消息与通知 ==========

create table if not exists conversation (
    id              bigint generated always as identity primary key,
    kind            varchar(8) not null,
    item_id         bigint references item(id),
    order_id        bigint,
    source_demand_id bigint,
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
-- 已有库结构演进（幂等）：会话来源求租 / 求租沟通会话（无商品，等选定商品后再谈交易）
alter table conversation add column if not exists source_demand_id bigint;
create index if not exists idx_conversation_demand on conversation (source_demand_id);
alter table conversation drop constraint if exists ck_conv_kind;
alter table conversation add constraint ck_conv_kind check (kind in ('ITEM','ORDER','DEMAND'));
alter table conversation drop constraint if exists ck_conv_ref;
alter table conversation add constraint ck_conv_ref check (
    (kind = 'ITEM' and item_id is not null and order_id is null)
    or (kind = 'ORDER' and order_id is not null and item_id is null)
    or (kind = 'DEMAND' and order_id is null and source_demand_id is not null)
);
create unique index if not exists uk_conv_item on conversation (item_id, participant1_id, participant2_id) where kind = 'ITEM';
create unique index if not exists uk_conv_order on conversation (order_id) where kind = 'ORDER';
create unique index if not exists uk_conv_demand on conversation (source_demand_id, participant1_id, participant2_id) where kind = 'DEMAND';
create index if not exists idx_conv_participant on conversation (participant1_id, created_at desc);

create table if not exists chat_message (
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
        or (content_type = 'TRADE' and trade_event_id is not null and text is not null)),
    constraint uk_msg_client unique (conversation_id, client_msg_id)
);
create index if not exists idx_msg_conv on chat_message (conversation_id, id desc);
-- 已有库结构演进（幂等）：交易卡片消息
alter table chat_message add column if not exists trade_event_id bigint;
alter table chat_message drop constraint if exists ck_msg_type;
alter table chat_message add constraint ck_msg_type check (content_type in ('TEXT','IMAGE','TRADE'));
alter table chat_message drop constraint if exists ck_msg_content;
alter table chat_message add constraint ck_msg_content check (
    (content_type = 'TEXT' and text is not null)
    or (content_type = 'IMAGE' and file_id is not null)
    or (content_type = 'TRADE' and trade_event_id is not null and text is not null));
-- 卡片消息按 order_event 幂等：同一事件仅一条卡片
create unique index if not exists uk_msg_trade_event on chat_message (trade_event_id) where trade_event_id is not null;

create table if not exists conversation_read (
    conversation_id    bigint not null references conversation(id),
    user_id            bigint not null references app_user(id),
    last_read_message_id bigint not null default 0,
    updated_at         timestamptz not null default now(),
    primary key (conversation_id, user_id)
);

create table if not exists notification (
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
create unique index if not exists uk_notification on notification (user_id, event_key);
create index if not exists idx_notification_user on notification (user_id, created_at desc);

-- ========== 05 交易（订单、占用、变更、交接、款项） ==========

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
    constraint ck_order_unit_price check (unit_price_cents > 0),
    constraint ck_order_deposit check (deposit_cents >= 0),
    constraint ck_order_rent check (not (order_type = 'RENTAL') or (
        rent_days is not null and rent_days between 1 and 30
        and start_date is not null and return_due_date is not null
        and return_due_date > start_date
        and base_rent_cents is not null and base_rent_cents >= 0))
);
-- 已有库结构演进（幂等，新库建表即满足；须先于引用新列的索引）
alter table trade_order add column if not exists source_conversation_id bigint;
alter table trade_order add column if not exists effective_return_at timestamptz;
alter table trade_order add column if not exists effective_return_place_id bigint references meeting_place(id);
-- 面交地点支持学生自行填写：与平台面交点（*_place_id）二选一，文本长度 ≤ 40
alter table trade_order add column if not exists meeting_place_text varchar(40);
alter table trade_order add column if not exists return_meeting_place_text varchar(40);
alter table trade_order add column if not exists effective_return_place_text varchar(40);
alter table trade_order alter column unit_price_cents drop not null;
alter table trade_order add column if not exists agreement_revision int not null default 0;
alter table trade_order add column if not exists owner_confirmed_at timestamptz;
alter table trade_order add column if not exists buyer_confirmed_at timestamptz;
-- 发起方：买卖任意一方均可发起；历史数据视为物主发起
alter table trade_order add column if not exists initiator_id bigint references app_user(id);
update trade_order set initiator_id = owner_id where initiator_id is null;
alter table trade_order alter column initiator_id set not null;
-- 幂等键归属发起方
alter table trade_order drop constraint if exists uk_order_idempotency;
alter table trade_order add constraint uk_order_idempotency unique (initiator_id, idempotency_key);
-- 阶段集合移除 AWAITING_SETTLEMENT（完成只由交接双方确认驱动）
alter table trade_order drop constraint if exists ck_order_stage;
alter table trade_order add constraint ck_order_stage check (stage in ('PENDING_RESPONSE','AWAITING_HANDOVER','RENTING','AWAITING_RETURN','COMPLETED','CANCELLED','ABNORMAL_CLOSED'));
create index if not exists idx_order_buyer on trade_order (buyer_id, created_at desc);
create index if not exists idx_order_owner on trade_order (owner_id, created_at desc);
create index if not exists idx_order_stage_deadline on trade_order (stage, response_deadline_at);
create index if not exists idx_order_item on trade_order (item_id, created_at desc);
create index if not exists idx_order_source_conv on trade_order (source_conversation_id);
-- 每个商品会话至多一份待双方确认的约定（出售与租赁共用）
drop index if exists uk_order_pending_rental;
create unique index if not exists uk_order_pending_conv on trade_order (source_conversation_id)
    where stage = 'PENDING_RESPONSE';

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
    settlement_summary jsonb,
    status        varchar(12) not null default 'SUBMITTED',
    created_at    timestamptz not null default now(),
    constraint uk_handover_revision unique (order_id, kind, revision),
    constraint ck_handover_kind check (kind in ('SALE','RENT_OUT','RETURN')),
    constraint ck_handover_status check (status in ('SUBMITTED','CONFIRMED','SUPERSEDED')),
    constraint ck_handover_item_state check (item_state is null or item_state in ('AVAILABLE','OFF_SHELF'))
);
create index if not exists idx_handover_order on handover_record (order_id, kind, revision);
-- 已有库结构演进（幂等）
alter table handover_record add column if not exists settlement_summary jsonb;

create table if not exists handover_confirmation (
    id           bigint generated always as identity primary key,
    handover_id  bigint not null references handover_record(id),
    user_id      bigint not null references app_user(id),
    confirmed_at timestamptz not null default now(),
    constraint uk_handover_confirm unique (handover_id, user_id)
);

create table if not exists fund_record (
    id              bigint generated always as identity primary key,
    order_id        bigint not null references trade_order(id),
    fund_type       varchar(16) not null,
    payer_id        bigint not null references app_user(id),
    payee_id        bigint not null references app_user(id),
    amount_cents    bigint not null,
    settlement      varchar(16) not null default 'OFFLINE',
    due_context     varchar(16) not null default 'AT_HANDOVER',
    against_fund_id bigint references fund_record(id),
    source_change_id bigint references order_change(id),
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
create index if not exists idx_fund_order on fund_record (order_id);

create table if not exists fund_confirmation (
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

-- ---------- 06 治理：举报 / 纠纷 / 处罚 / 申诉 ----------

create table if not exists case_record (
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
create index if not exists idx_case_status on case_record (status, created_at desc);
create index if not exists idx_case_target on case_record (target_user_id, status);
create index if not exists idx_case_order on case_record (order_id);

create table if not exists sanction (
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
create index if not exists idx_sanction_user on sanction (user_id, status);
create index if not exists idx_sanction_expire on sanction (status, expires_at);

create table if not exists appeal (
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

-- ---------- 07 服务台账 ----------

create table if not exists service_ledger (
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
create unique index if not exists uk_ledger_fund on service_ledger (fund_id) where fund_id is not null;
create index if not exists idx_ledger_time on service_ledger (created_at desc);

-- ---------- 08 求租需求 ----------
create table if not exists rental_demand (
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
    meeting_place_text   varchar(40),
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
create index if not exists idx_demand_list on rental_demand (category_id, status, expires_at);
create index if not exists idx_demand_publisher on rental_demand (publisher_id, status);
alter table rental_demand add column if not exists meeting_place_text varchar(40);

-- 求租反向联系（物主主动联系求租者）：每个（需求, 物主）一条，只承载一笔成交
create table if not exists demand_contact (
    id              bigint generated always as identity primary key,
    demand_id       bigint not null references rental_demand(id),
    owner_id        bigint not null references app_user(id),   -- 联系人（发起联系的认证用户）
    item_id         bigint references item(id),                  -- 联系时可选带上的商品
    conversation_id bigint not null references conversation(id),
    status          varchar(12) not null default 'OPEN',
    order_id        bigint references trade_order(id),
    created_at      timestamptz not null default now(),
    constraint uk_contact_demand_owner unique (demand_id, owner_id),
    constraint ck_contact_status check (status in ('OPEN','ORDERED','CLOSED'))
);
create index if not exists idx_contact_demand on demand_contact (demand_id, status);
alter table demand_contact alter column item_id drop not null;
-- 会话记录来源需求（rental_demand 在上文创建，外键在此补齐；幂等重建）
alter table conversation drop constraint if exists fk_conversation_source_demand;
alter table conversation add constraint fk_conversation_source_demand
    foreign key (source_demand_id) references rental_demand(id);

-- ---------- 09 评价 ----------
create table if not exists review (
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
create index if not exists idx_review_target on review (target_id, status);

-- ---------- 10 AI 任务（09 运营统计读取调用指标） ----------
create table if not exists ai_task (
    id                bigint generated always as identity primary key,
    flow_type         varchar(20) not null,
    initiator_id      bigint not null references app_user(id),
    ref_type          varchar(16),
    ref_id            bigint,
    input_summary     jsonb not null default '{}',
    prompt_config_key varchar(64) not null,
    model_id          varchar(64) not null,
    output            jsonb,
    status            varchar(12) not null default 'PENDING',
    error_message     text,
    duration_ms       int,
    created_at        timestamptz not null default now(),
    finished_at       timestamptz,
    constraint ck_ai_status check (status in ('PENDING','PROCESSING','SUCCEEDED','FAILED')),
    constraint ck_ai_ref check (ref_type is null or ref_type in ('ITEM','DEMAND','ORDER','MESSAGE','CATEGORY'))
);
create index if not exists idx_ai_task_user on ai_task (initiator_id, flow_type, created_at desc);
create index if not exists idx_ai_task_status on ai_task (status);

-- ---------- 11 用户反馈与工单 ----------
create table if not exists support_ticket (
    id bigint generated always as identity primary key,
    user_id bigint not null references app_user(id),
    client_request_id varchar(64) not null,
    category varchar(16) not null,
    title varchar(80) not null,
    page_path varchar(200),
    status varchar(16) not null default 'OPEN',
    version integer not null default 0,
    message_count integer not null default 0,
    created_at timestamptz not null default now(),
    updated_at timestamptz not null default now(),
    constraint uk_ticket_request unique(user_id, client_request_id),
    constraint ck_ticket_category check(category in ('BUG','SUGGESTION','OTHER')),
    constraint ck_ticket_status check(status in ('OPEN','IN_PROGRESS','RESOLVED','CLOSED'))
);
create index if not exists idx_ticket_user on support_ticket(user_id, updated_at desc, id desc);
create index if not exists idx_ticket_status on support_ticket(status, updated_at desc, id desc);

create table if not exists support_message (
    id bigint generated always as identity primary key,
    ticket_id bigint not null references support_ticket(id),
    author_id bigint not null references app_user(id),
    admin_reply boolean not null default false,
    content text not null,
    file_ids jsonb not null default '[]',
    status varchar(16),
    created_at timestamptz not null default now(),
    constraint ck_support_message_status check(status is null or status in ('OPEN','IN_PROGRESS','RESOLVED','CLOSED'))
);
create index if not exists idx_support_message_ticket on support_message(ticket_id, id);

alter table file_object drop constraint if exists ck_file_purpose;
alter table file_object add constraint ck_file_purpose check
    (purpose in ('ITEM_IMAGE','HANDOVER_PHOTO','HANDOVER_VIDEO','VERIFICATION_PROOF','EVIDENCE','CHAT_IMAGE','AVATAR','SUPPORT_IMAGE'));
alter table notification drop constraint if exists ck_notification_ref;
alter table notification add constraint ck_notification_ref check
    (ref_type is null or ref_type in ('ORDER','ITEM','FUND','CASE','SANCTION','VERIFICATION','DEMAND','TICKET'));

-- ---------- 12 快捷匿名反馈（不落库提交者身份） ----------
create table if not exists user_feedback (
    id         bigint generated always as identity primary key,
    category   varchar(16) not null,
    content    varchar(1000) not null,
    created_at timestamptz not null default now(),
    constraint ck_feedback_category check (category in ('BUG','SUGGESTION','OTHER')),
    constraint ck_feedback_content check (char_length(content) between 1 and 1000)
);
create index if not exists idx_feedback_created on user_feedback (created_at desc, id desc);
