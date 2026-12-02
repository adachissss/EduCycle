-- EduCycle · MySQL 8.4，启动时在空库初始化表结构。
-- 外键、检查和索引随表定义创建。条件唯一约束使用可为空的生成列。
-- 时间戳列以 UTC 存储，业务日期由应用按 Asia/Shanghai 解释。

create table if not exists app_user (
    id             bigint auto_increment primary key,
    username       varchar(32) not null,
    password_hash  varchar(100) not null,
    nickname       varchar(32) not null,
    avatar_file_id bigint,
    school         varchar(64) not null default 'default',
    auth_status    varchar(16) not null default 'UNVERIFIED',
    account_status varchar(16) not null default 'ACTIVE',
    role           varchar(16) not null default 'STUDENT',
    is_demo        boolean not null default false,
    last_login_at  datetime(6),
    created_at     datetime(6) not null default current_timestamp(6),
    updated_at     datetime(6) not null default current_timestamp(6),
    constraint uk_app_user_username unique (username),
    constraint ck_app_user_auth_status check (auth_status in ('UNVERIFIED','PENDING','VERIFIED','REJECTED')),
    constraint ck_app_user_account_status check (account_status in ('ACTIVE','SUSPENDED','DISABLED')),
    constraint ck_app_user_role check (role in ('STUDENT','REVIEWER','ADMIN')),
    key idx_app_user_auth (auth_status)
) engine=InnoDB default charset=utf8mb4 collate=utf8mb4_0900_as_cs;

create table if not exists file_object (
    id              bigint auto_increment primary key,
    uploader_id     bigint,
    storage_key     varchar(255) not null,
    mime_type       varchar(128) not null,
    size_bytes      bigint not null,
    purpose         varchar(32) not null,
    visibility      varchar(12) not null default 'PRIVATE',
    retention_until datetime(6),
    created_at      datetime(6) not null default current_timestamp(6),
    constraint uk_file_storage_key unique (storage_key),
    constraint ck_file_visibility check (visibility in ('PRIVATE','AUTHENTICATED','PUBLIC')),
    constraint ck_file_size check (size_bytes > 0),
    constraint ck_file_purpose check
    (purpose in ('ITEM_IMAGE','HANDOVER_PHOTO','HANDOVER_VIDEO','VERIFICATION_PROOF','EVIDENCE','CHAT_IMAGE','AVATAR','SUPPORT_IMAGE')),
    constraint file_object_uploader_id_fkey foreign key (uploader_id) references app_user (id),
    key idx_file_uploader (uploader_id),
    key idx_file_retention (retention_until)
) engine=InnoDB default charset=utf8mb4 collate=utf8mb4_0900_as_cs;

create table if not exists file_attachment (
    id            bigint auto_increment primary key,
    file_id       bigint not null,
    business_type varchar(32) not null,
    business_id   bigint not null,
    sort          int not null default 0,
    created_at    datetime(6) not null default current_timestamp(6),
    constraint uk_file_attachment unique (business_type, business_id, file_id),
    constraint file_attachment_file_id_fkey foreign key (file_id) references file_object (id) on delete cascade,
    key idx_attachment_business (business_type, business_id, sort)
) engine=InnoDB default charset=utf8mb4 collate=utf8mb4_0900_as_cs;

create table if not exists meeting_place (
    id         bigint auto_increment primary key,
    name       varchar(64) not null,
    area       varchar(128) not null default '',
    note       varchar(255) not null default '',
    active     boolean not null default true,
    created_at datetime(6) not null default current_timestamp(6),
    updated_at datetime(6) not null default current_timestamp(6),
    constraint uk_meeting_place_name unique (name)
) engine=InnoDB default charset=utf8mb4 collate=utf8mb4_0900_as_cs;

create table if not exists notice (
    id           bigint auto_increment primary key,
    title        varchar(128) not null,
    content      text not null,
    is_current   boolean not null default false,
    published_by bigint,
    published_at datetime(6) not null default current_timestamp(6),
    current_slot tinyint generated always as (case when is_current = true then 1 else null end) virtual,
    constraint notice_published_by_fkey foreign key (published_by) references app_user (id),
    unique key uk_notice_current (current_slot)
) engine=InnoDB default charset=utf8mb4 collate=utf8mb4_0900_as_cs;

create table if not exists audit_log (
    id          bigint auto_increment primary key,
    actor_id    bigint not null,
    action      varchar(64) not null,
    target_type varchar(32),
    target_id   bigint,
    reason      text,
    details     json,
    created_at  datetime(6) not null default current_timestamp(6),
    constraint audit_log_actor_id_fkey foreign key (actor_id) references app_user (id),
    key idx_audit_actor_time (actor_id, created_at desc),
    key idx_audit_action_time (action, created_at desc)
) engine=InnoDB default charset=utf8mb4 collate=utf8mb4_0900_as_cs;

create table if not exists refresh_token (
    id         bigint auto_increment primary key,
    user_id    bigint not null,
    token_hash varchar(64) not null,
    expires_at datetime(6) not null,
    rotated_at datetime(6),
    revoked_at datetime(6),
    created_at datetime(6) not null default current_timestamp(6),
    constraint uk_refresh_token_hash unique (token_hash),
    constraint refresh_token_user_id_fkey foreign key (user_id) references app_user (id) on delete cascade,
    key idx_refresh_token_user (user_id)
) engine=InnoDB default charset=utf8mb4 collate=utf8mb4_0900_as_cs;

create table if not exists account_recovery (
    id              bigint auto_increment primary key,
    user_id         bigint not null,
    credential_hash varchar(64) not null,
    expires_at      datetime(6) not null,
    used_at         datetime(6),
    created_by      bigint,
    created_at      datetime(6) not null default current_timestamp(6),
    constraint uk_account_recovery unique (credential_hash),
    constraint account_recovery_user_id_fkey foreign key (user_id) references app_user (id) on delete cascade,
    constraint account_recovery_created_by_fkey foreign key (created_by) references app_user (id)
) engine=InnoDB default charset=utf8mb4 collate=utf8mb4_0900_as_cs;

create table if not exists campus_verification (
    id            bigint auto_increment primary key,
    user_id       bigint not null,
    school        varchar(64) not null default 'default',
    full_name     varchar(32) not null,
    student_no    varchar(32) not null,
    proof_file_id bigint not null,
    status        varchar(16) not null default 'PENDING',
    reason        varchar(255),
    submitted_at  datetime(6) not null default current_timestamp(6),
    reviewed_by   bigint,
    reviewed_at   datetime(6),
    approved_user_id bigint generated always as (case when status = 'APPROVED' then user_id else null end) virtual,
    constraint uk_campus_verification_user unique (user_id),
    constraint ck_campus_verification_status check (status in ('PENDING','APPROVED','REJECTED')),
    constraint campus_verification_user_id_fkey foreign key (user_id) references app_user (id) on delete cascade,
    constraint campus_verification_proof_file_id_fkey foreign key (proof_file_id) references file_object (id),
    constraint campus_verification_reviewed_by_fkey foreign key (reviewed_by) references app_user (id),
    unique key uk_campus_verification_approved (approved_user_id, student_no)
) engine=InnoDB default charset=utf8mb4 collate=utf8mb4_0900_as_cs;

create table if not exists category (
    id                bigint auto_increment primary key,
    code              varchar(32) not null,
    name              varchar(64) not null,
    sale_enabled      boolean not null default true,
    rental_enabled    boolean not null default true,
    attribute_schema  json not null default (json_array()),
    handover_template json not null default (json_array()),
    reference_price   json,
    sort              int not null default 0,
    created_at        datetime(6) not null default current_timestamp(6),
    updated_at        datetime(6) not null default current_timestamp(6),
    constraint uk_category_code unique (code)
) engine=InnoDB default charset=utf8mb4 collate=utf8mb4_0900_as_cs;

create table if not exists item (
    id                bigint auto_increment primary key,
    owner_id          bigint not null,
    category_id       bigint not null,
    title             varchar(80) not null,
    description       text not null default (''),
    condition_grade   varchar(16) not null,
    flaws             text not null default (''),
    accessories       json not null default (json_array()),
    for_sale          boolean not null default false,
    sale_price_cents  bigint,
    for_rent          boolean not null default false,
    daily_rent_cents  bigint,
    deposit_cents     bigint not null default 0,
    min_rent_days     smallint,
    max_rent_days     smallint,
    service_fee_cents bigint not null default 0,
    service_fee_note  varchar(128) not null default '',
    attrs             json not null default (json_object()),
    review_status     varchar(16) not null default 'DRAFT',
    review_reason     varchar(255),
    reviewed_by       bigint,
    reviewed_at       datetime(6),
    availability      varchar(16) not null default 'AVAILABLE',
    published_at      datetime(6),
    created_at        datetime(6) not null default current_timestamp(6),
    updated_at        datetime(6) not null default current_timestamp(6),
    search_text       text generated always as (concat(title, ' ', description)) stored not null,
    constraint ck_item_grade check (condition_grade in ('LIKE_NEW','VERY_GOOD','GOOD','FAIR')),
    constraint ck_item_review_status check (review_status in ('DRAFT','PENDING','APPROVED','REJECTED')),
    constraint ck_item_availability check (availability in ('AVAILABLE','OCCUPIED','RENTING_OUT','SOLD','OFF_SHELF')),
    constraint ck_item_trade_mode check (for_sale or for_rent),
    constraint ck_item_sale_price check (not for_sale or (sale_price_cents is not null and sale_price_cents > 0)),
    constraint ck_item_rent_price check (not for_rent or (daily_rent_cents is not null and daily_rent_cents > 0)),
    constraint ck_item_deposit check (deposit_cents >= 0),
    constraint ck_item_fee check (service_fee_cents >= 0),
    constraint ck_item_rent_days check (min_rent_days is null or min_rent_days >= 1),
    constraint ck_item_rent_range check (min_rent_days is null or max_rent_days is null or max_rent_days >= min_rent_days),
    constraint item_owner_id_fkey foreign key (owner_id) references app_user (id),
    constraint item_category_id_fkey foreign key (category_id) references category (id),
    constraint item_reviewed_by_fkey foreign key (reviewed_by) references app_user (id),
    key idx_item_list (category_id, review_status, availability, created_at desc),
    key idx_item_owner (owner_id, availability, created_at desc)
) engine=InnoDB default charset=utf8mb4 collate=utf8mb4_0900_as_cs;

create table if not exists rental_demand (
    id                   bigint auto_increment primary key,
    publisher_id         bigint not null,
    category_id          bigint not null,
    title                varchar(80) not null,
    purpose              text not null default (''),
    start_date           date not null,
    return_date          date not null,
    max_daily_rent_cents bigint not null,
    required_attrs       json not null default (json_object()),
    deposit_budget_cents bigint,
    meeting_place_id     bigint,
    meeting_place_text   varchar(40),
    status               varchar(16) not null default 'PENDING',
    review_reason        varchar(255),
    reviewed_by          bigint,
    reviewed_at          datetime(6),
    expires_at           datetime(6) not null,
    resolved_at          datetime(6),
    created_at           datetime(6) not null default current_timestamp(6),
    updated_at           datetime(6) not null default current_timestamp(6),
    constraint ck_demand_status check (status in ('DRAFT','PENDING','ACTIVE','RESOLVED','CLOSED','EXPIRED')),
    constraint ck_demand_range check (return_date > start_date),
    constraint ck_demand_budget check (max_daily_rent_cents > 0),
    constraint rental_demand_publisher_id_fkey foreign key (publisher_id) references app_user (id),
    constraint rental_demand_category_id_fkey foreign key (category_id) references category (id),
    constraint rental_demand_meeting_place_id_fkey foreign key (meeting_place_id) references meeting_place (id),
    constraint rental_demand_reviewed_by_fkey foreign key (reviewed_by) references app_user (id),
    key idx_demand_list (category_id, status, expires_at),
    key idx_demand_publisher (publisher_id, status)
) engine=InnoDB default charset=utf8mb4 collate=utf8mb4_0900_as_cs;

create table if not exists conversation (
    id               bigint auto_increment primary key,
    kind             varchar(8) not null,
    item_id          bigint,
    order_id         bigint,
    source_demand_id bigint,
    participant1_id  bigint not null,
    participant2_id  bigint not null,
    status           varchar(8) not null default 'ACTIVE',
    created_at       datetime(6) not null default current_timestamp(6),
    item_scope_id bigint generated always as (case when kind = 'ITEM' then item_id else null end) virtual,
    order_scope_id bigint generated always as (case when kind = 'ORDER' then order_id else null end) virtual,
    demand_scope_id bigint generated always as (case when kind = 'DEMAND' then source_demand_id else null end) virtual,
    constraint ck_conv_participants check (participant1_id < participant2_id),
    constraint ck_conv_kind check (kind in ('ITEM','ORDER','DEMAND')),
    constraint ck_conv_ref check (
    (kind = 'ITEM' and item_id is not null and order_id is null)
    or (kind = 'ORDER' and order_id is not null and item_id is null)
    or (kind = 'DEMAND' and order_id is null and source_demand_id is not null)
),
    constraint fk_conversation_source_demand
    foreign key (source_demand_id) references rental_demand(id),
    constraint conversation_item_id_fkey foreign key (item_id) references item (id),
    constraint conversation_participant1_id_fkey foreign key (participant1_id) references app_user (id),
    constraint conversation_participant2_id_fkey foreign key (participant2_id) references app_user (id),
    key idx_conversation_demand (source_demand_id),
    unique key uk_conv_item (item_scope_id, participant1_id, participant2_id),
    unique key uk_conv_order (order_scope_id),
    unique key uk_conv_demand (demand_scope_id, participant1_id, participant2_id),
    key idx_conv_participant (participant1_id, created_at desc)
) engine=InnoDB default charset=utf8mb4 collate=utf8mb4_0900_as_cs;

create table if not exists chat_message (
    id              bigint auto_increment primary key,
    conversation_id bigint not null,
    sender_id       bigint not null,
    content_type    varchar(8) not null default 'TEXT',
    text            text,
    file_id         bigint,
    trade_event_id  bigint,
    client_msg_id   varchar(64) not null,
    status          varchar(8) not null default 'VISIBLE',
    created_at      datetime(6) not null default current_timestamp(6),
    constraint uk_msg_client unique (conversation_id, client_msg_id),
    constraint ck_msg_type check (content_type in ('TEXT','IMAGE','TRADE')),
    constraint ck_msg_content check (
    (content_type = 'TEXT' and text is not null)
    or (content_type = 'IMAGE' and file_id is not null)
    or (content_type = 'TRADE' and trade_event_id is not null and text is not null)),
    constraint chat_message_conversation_id_fkey foreign key (conversation_id) references conversation (id),
    constraint chat_message_sender_id_fkey foreign key (sender_id) references app_user (id),
    constraint chat_message_file_id_fkey foreign key (file_id) references file_object (id),
    key idx_msg_conv (conversation_id, id desc),
    unique key uk_msg_trade_event (trade_event_id)
) engine=InnoDB default charset=utf8mb4 collate=utf8mb4_0900_as_cs;

create table if not exists conversation_read (
    conversation_id      bigint not null,
    user_id              bigint not null,
    last_read_message_id bigint not null default 0,
    updated_at           datetime(6) not null default current_timestamp(6),
    primary key (conversation_id, user_id),
    constraint conversation_read_conversation_id_fkey foreign key (conversation_id) references conversation (id),
    constraint conversation_read_user_id_fkey foreign key (user_id) references app_user (id)
) engine=InnoDB default charset=utf8mb4 collate=utf8mb4_0900_as_cs;

create table if not exists notification (
    id         bigint auto_increment primary key,
    user_id    bigint not null,
    event_type varchar(32) not null,
    event_key  varchar(64) not null,
    ref_type   varchar(16),
    ref_id     bigint,
    title      varchar(128) not null,
    body       text not null default (''),
    read_at    datetime(6),
    created_at datetime(6) not null default current_timestamp(6),
    constraint ck_notification_ref check
    (ref_type is null or ref_type in ('ORDER','ITEM','FUND','CASE','SANCTION','VERIFICATION','DEMAND','TICKET')),
    constraint notification_user_id_fkey foreign key (user_id) references app_user (id),
    unique key uk_notification (user_id, event_key),
    key idx_notification_user (user_id, created_at desc)
) engine=InnoDB default charset=utf8mb4 collate=utf8mb4_0900_as_cs;

create table if not exists trade_order (
    id                          bigint auto_increment primary key,
    order_no                    varchar(32) not null,
    buyer_id                    bigint not null,
    owner_id                    bigint not null,
    initiator_id                bigint not null,
    item_id                     bigint not null,
    source_demand_id            bigint,
    source_conversation_id      bigint,
    order_type                  varchar(8) not null,
    stage                       varchar(20) not null default 'PENDING_RESPONSE',
    dispute_flag                boolean not null default false,
    unit_price_cents            bigint,
    rent_days                   smallint,
    base_rent_cents             bigint,
    deposit_cents               bigint not null default 0,
    start_date                  date,
    return_due_date             date,
    meeting_place_id            bigint,
    meeting_place_text          varchar(40),
    meeting_time                datetime(6),
    return_meeting_place_id     bigint,
    return_meeting_place_text   varchar(40),
    return_meeting_time         datetime(6),
    effective_return_at         datetime(6),
    effective_return_place_id   bigint,
    effective_return_place_text varchar(40),
    snapshot                    json not null,
    idempotency_key             varchar(64) not null,
    response_deadline_at        datetime(6) not null,
    agreement_revision          int not null default 0,
    owner_confirmed_at          datetime(6),
    buyer_confirmed_at          datetime(6),
    accepted_at                 datetime(6),
    handover_at                 datetime(6),
    returned_at                 datetime(6),
    completed_at                datetime(6),
    cancelled_at                datetime(6),
    cancel_reason               varchar(255),
    cancelled_by                bigint,
    abnormal_closed_at          datetime(6),
    abnormal_reason             text,
    abnormal_details            json,
    created_at                  datetime(6) not null default current_timestamp(6),
    updated_at                  datetime(6) not null default current_timestamp(6),
    pending_conversation_id bigint generated always as (case when stage = 'PENDING_RESPONSE' then source_conversation_id else null end) virtual,
    constraint uk_order_no unique (order_no),
    constraint ck_order_type check (order_type in ('SALE','RENTAL')),
    constraint ck_order_parties check (buyer_id <> owner_id),
    constraint ck_order_unit_price check (unit_price_cents > 0),
    constraint ck_order_deposit check (deposit_cents >= 0),
    constraint ck_order_rent check (not (order_type = 'RENTAL') or (
        rent_days is not null and rent_days between 1 and 30
        and start_date is not null and return_due_date is not null
        and return_due_date > start_date
        and base_rent_cents is not null and base_rent_cents >= 0)),
    constraint uk_order_idempotency unique (initiator_id, idempotency_key),
    constraint ck_order_stage check (stage in ('PENDING_RESPONSE','AWAITING_HANDOVER','RENTING','AWAITING_RETURN','COMPLETED','CANCELLED','ABNORMAL_CLOSED')),
    constraint trade_order_buyer_id_fkey foreign key (buyer_id) references app_user (id),
    constraint trade_order_owner_id_fkey foreign key (owner_id) references app_user (id),
    constraint trade_order_initiator_id_fkey foreign key (initiator_id) references app_user (id),
    constraint trade_order_item_id_fkey foreign key (item_id) references item (id),
    constraint trade_order_meeting_place_id_fkey foreign key (meeting_place_id) references meeting_place (id),
    constraint trade_order_return_meeting_place_id_fkey foreign key (return_meeting_place_id) references meeting_place (id),
    constraint trade_order_effective_return_place_id_fkey foreign key (effective_return_place_id) references meeting_place (id),
    constraint trade_order_cancelled_by_fkey foreign key (cancelled_by) references app_user (id),
    key idx_order_buyer (buyer_id, created_at desc),
    key idx_order_owner (owner_id, created_at desc),
    key idx_order_stage_deadline (stage, response_deadline_at),
    key idx_order_item (item_id, created_at desc),
    key idx_order_source_conv (source_conversation_id),
    unique key uk_order_pending_conv (pending_conversation_id)
) engine=InnoDB default charset=utf8mb4 collate=utf8mb4_0900_as_cs;

create table if not exists item_occupancy (
    item_id     bigint primary key,
    order_id    bigint not null unique,
    occupied_at datetime(6) not null default current_timestamp(6),
    released_at datetime(6),
    constraint item_occupancy_item_id_fkey foreign key (item_id) references item (id),
    constraint item_occupancy_order_id_fkey foreign key (order_id) references trade_order (id)
) engine=InnoDB default charset=utf8mb4 collate=utf8mb4_0900_as_cs;

create table if not exists order_event (
    id         bigint auto_increment primary key,
    order_id   bigint not null,
    event_type varchar(32) not null,
    from_stage varchar(20),
    to_stage   varchar(20),
    actor_id   bigint,
    reason     varchar(255),
    details    json,
    created_at datetime(6) not null default current_timestamp(6),
    constraint order_event_order_id_fkey foreign key (order_id) references trade_order (id),
    constraint order_event_actor_id_fkey foreign key (actor_id) references app_user (id),
    key idx_order_event_order (order_id, created_at)
) engine=InnoDB default charset=utf8mb4 collate=utf8mb4_0900_as_cs;

create table if not exists order_change (
    id            bigint auto_increment primary key,
    order_id      bigint not null,
    change_type   varchar(20) not null,
    proposal      json not null,
    proposed_by   bigint not null,
    status        varchar(12) not null default 'PENDING',
    response_note varchar(255),
    responded_by  bigint,
    responded_at  datetime(6),
    created_at    datetime(6) not null default current_timestamp(6),
    pending_order_id bigint generated always as (case when status = 'PENDING' then order_id else null end) virtual,
    constraint ck_change_type check (change_type in ('CANCEL','RESCHEDULE','RETURN_SCHEDULE','AMOUNT_ADJUST')),
    constraint ck_change_status check (status in ('PENDING','ACCEPTED','REJECTED','WITHDRAWN')),
    constraint order_change_order_id_fkey foreign key (order_id) references trade_order (id),
    constraint order_change_proposed_by_fkey foreign key (proposed_by) references app_user (id),
    constraint order_change_responded_by_fkey foreign key (responded_by) references app_user (id),
    unique key uk_change_pending (pending_order_id, change_type),
    key idx_change_order (order_id, created_at desc)
) engine=InnoDB default charset=utf8mb4 collate=utf8mb4_0900_as_cs;

create table if not exists handover_record (
    id                 bigint auto_increment primary key,
    order_id           bigint not null,
    kind               varchar(10) not null,
    revision           int not null default 1,
    submitted_by       bigint not null,
    checklist          json not null default (json_array()),
    flaws              text not null default (''),
    accessories        json not null default (json_array()),
    note               text not null default (''),
    item_state         varchar(12),
    settlement_summary json,
    status             varchar(12) not null default 'SUBMITTED',
    created_at         datetime(6) not null default current_timestamp(6),
    constraint uk_handover_revision unique (order_id, kind, revision),
    constraint ck_handover_kind check (kind in ('SALE','RENT_OUT','RETURN')),
    constraint ck_handover_status check (status in ('SUBMITTED','CONFIRMED','SUPERSEDED')),
    constraint ck_handover_item_state check (item_state is null or item_state in ('AVAILABLE','OFF_SHELF')),
    constraint handover_record_order_id_fkey foreign key (order_id) references trade_order (id),
    constraint handover_record_submitted_by_fkey foreign key (submitted_by) references app_user (id),
    key idx_handover_order (order_id, kind, revision)
) engine=InnoDB default charset=utf8mb4 collate=utf8mb4_0900_as_cs;

create table if not exists handover_confirmation (
    id           bigint auto_increment primary key,
    handover_id  bigint not null,
    user_id      bigint not null,
    confirmed_at datetime(6) not null default current_timestamp(6),
    constraint uk_handover_confirm unique (handover_id, user_id),
    constraint handover_confirmation_handover_id_fkey foreign key (handover_id) references handover_record (id),
    constraint handover_confirmation_user_id_fkey foreign key (user_id) references app_user (id)
) engine=InnoDB default charset=utf8mb4 collate=utf8mb4_0900_as_cs;

create table if not exists fund_record (
    id               bigint auto_increment primary key,
    order_id         bigint not null,
    fund_type        varchar(16) not null,
    payer_id         bigint not null,
    payee_id         bigint not null,
    amount_cents     bigint not null,
    settlement       varchar(16) not null default 'OFFLINE',
    due_context      varchar(16) not null default 'AT_HANDOVER',
    against_fund_id  bigint,
    source_change_id bigint,
    note             text not null default (''),
    disputed         boolean not null default false,
    created_by       bigint,
    created_at       datetime(6) not null default current_timestamp(6),
    constraint ck_fund_type check (fund_type in ('SALE_PAYMENT','RENT','DEPOSIT','DEPOSIT_RETURN','SERVICE_FEE','ADJUSTMENT')),
    constraint ck_fund_settlement check (settlement in ('CASH','QR_DIRECT','OFFLINE','DEPOSIT_OFFSET')),
    constraint ck_fund_due check (due_context in ('AT_HANDOVER','AT_RETURN')),
    constraint ck_fund_amount check (amount_cents >= 0),
    constraint ck_fund_parties check (payer_id <> payee_id),
    constraint fund_record_order_id_fkey foreign key (order_id) references trade_order (id),
    constraint fund_record_payer_id_fkey foreign key (payer_id) references app_user (id),
    constraint fund_record_payee_id_fkey foreign key (payee_id) references app_user (id),
    constraint fund_record_against_fund_id_fkey foreign key (against_fund_id) references fund_record (id),
    constraint fund_record_source_change_id_fkey foreign key (source_change_id) references order_change (id),
    constraint fund_record_created_by_fkey foreign key (created_by) references app_user (id),
    key idx_fund_order (order_id)
) engine=InnoDB default charset=utf8mb4 collate=utf8mb4_0900_as_cs;

create table if not exists fund_confirmation (
    id         bigint auto_increment primary key,
    fund_id    bigint not null,
    user_id    bigint not null,
    state      varchar(12) not null,
    note       text not null default (''),
    created_at datetime(6) not null default current_timestamp(6),
    updated_at datetime(6) not null default current_timestamp(6),
    constraint uk_fund_confirm unique (fund_id, user_id),
    constraint ck_fund_confirm_state check (state in ('DECLARED','CONFIRMED')),
    constraint fund_confirmation_fund_id_fkey foreign key (fund_id) references fund_record (id),
    constraint fund_confirmation_user_id_fkey foreign key (user_id) references app_user (id)
) engine=InnoDB default charset=utf8mb4 collate=utf8mb4_0900_as_cs;

create table if not exists case_record (
    id             bigint auto_increment primary key,
    kind           varchar(16) not null,
    reporter_id    bigint not null,
    target_user_id bigint,
    ref_type       varchar(16) not null,
    ref_id         bigint not null,
    order_id       bigint,
    reason_type    varchar(32) not null,
    description    text not null default (''),
    status         varchar(12) not null default 'OPEN',
    result         text,
    resolved_by    bigint,
    resolved_at    datetime(6),
    created_at     datetime(6) not null default current_timestamp(6),
    constraint ck_case_kind check (kind in ('CONTENT_REPORT','DISPUTE')),
    constraint ck_case_status check (status in ('OPEN','PROCESSING','RESOLVED','DISMISSED')),
    constraint ck_case_ref check (ref_type in ('ITEM','MESSAGE','USER','ORDER','DEMAND')),
    constraint ck_case_order check (kind = 'CONTENT_REPORT' or order_id is not null),
    constraint case_record_reporter_id_fkey foreign key (reporter_id) references app_user (id),
    constraint case_record_target_user_id_fkey foreign key (target_user_id) references app_user (id),
    constraint case_record_order_id_fkey foreign key (order_id) references trade_order (id),
    constraint case_record_resolved_by_fkey foreign key (resolved_by) references app_user (id),
    key idx_case_status (status, created_at desc),
    key idx_case_target (target_user_id, status),
    key idx_case_order (order_id)
) engine=InnoDB default charset=utf8mb4 collate=utf8mb4_0900_as_cs;

create table if not exists sanction (
    id            bigint auto_increment primary key,
    user_id       bigint not null,
    case_id       bigint,
    level         varchar(4) not null,
    sanction_type varchar(24) not null,
    reason        text not null,
    effective_at  datetime(6) not null default current_timestamp(6),
    expires_at    datetime(6),
    status        varchar(8) not null default 'ACTIVE',
    lifted_by     bigint,
    lifted_at     datetime(6),
    created_by    bigint not null,
    created_at    datetime(6) not null default current_timestamp(6),
    constraint ck_sanction_level check (level in ('L1','L2','L3','L4')),
    constraint ck_sanction_type check (sanction_type in ('PUBLISH_BAN','ITEM_TAKEDOWN','NEW_ORDER_BAN','ACCOUNT_SUSPENDED')),
    constraint ck_sanction_status check (status in ('ACTIVE','EXPIRED','LIFTED')),
    constraint sanction_user_id_fkey foreign key (user_id) references app_user (id),
    constraint sanction_case_id_fkey foreign key (case_id) references case_record (id),
    constraint sanction_lifted_by_fkey foreign key (lifted_by) references app_user (id),
    constraint sanction_created_by_fkey foreign key (created_by) references app_user (id),
    key idx_sanction_user (user_id, status),
    key idx_sanction_expire (status, expires_at)
) engine=InnoDB default charset=utf8mb4 collate=utf8mb4_0900_as_cs;

create table if not exists appeal (
    id                bigint auto_increment primary key,
    sanction_id       bigint not null,
    appellant_id      bigint not null,
    content           text not null,
    evidence_file_ids json not null default (json_array()),
    submitted_at      datetime(6) not null default current_timestamp(6),
    review_due_at     datetime(6) not null,
    status            varchar(8) not null default 'PENDING',
    result            varchar(12),
    review_note       text,
    reviewed_by       bigint,
    reviewed_at       datetime(6),
    constraint uk_appeal_sanction unique (sanction_id),
    constraint ck_appeal_status check (status in ('PENDING','REVIEWED')),
    constraint ck_appeal_result check (result is null or result in ('UPHOLDED','REDUCED','REVERSED')),
    constraint appeal_sanction_id_fkey foreign key (sanction_id) references sanction (id),
    constraint appeal_appellant_id_fkey foreign key (appellant_id) references app_user (id),
    constraint appeal_reviewed_by_fkey foreign key (reviewed_by) references app_user (id)
) engine=InnoDB default charset=utf8mb4 collate=utf8mb4_0900_as_cs;

create table if not exists service_ledger (
    id               bigint auto_increment primary key,
    item_name        varchar(64) not null,
    direction        varchar(8) not null,
    amount_cents     bigint not null,
    order_id         bigint,
    fund_id          bigint,
    provider_id      bigint not null,
    payee_id         bigint not null,
    confirmed_by     bigint not null,
    evidence_file_id bigint,
    note             text not null default (''),
    created_at       datetime(6) not null default current_timestamp(6),
    constraint ck_ledger_direction check (direction in ('INCOME','EXPENSE')),
    constraint ck_ledger_amount check (amount_cents >= 0),
    constraint service_ledger_order_id_fkey foreign key (order_id) references trade_order (id),
    constraint service_ledger_fund_id_fkey foreign key (fund_id) references fund_record (id),
    constraint service_ledger_provider_id_fkey foreign key (provider_id) references app_user (id),
    constraint service_ledger_payee_id_fkey foreign key (payee_id) references app_user (id),
    constraint service_ledger_confirmed_by_fkey foreign key (confirmed_by) references app_user (id),
    constraint service_ledger_evidence_file_id_fkey foreign key (evidence_file_id) references file_object (id),
    unique key uk_ledger_fund (fund_id),
    key idx_ledger_time (created_at desc)
) engine=InnoDB default charset=utf8mb4 collate=utf8mb4_0900_as_cs;

create table if not exists demand_contact (
    id              bigint auto_increment primary key,
    demand_id       bigint not null,
    owner_id        bigint not null,
    item_id         bigint,
    conversation_id bigint not null,
    status          varchar(12) not null default 'OPEN',
    order_id        bigint,
    created_at      datetime(6) not null default current_timestamp(6),
    constraint uk_contact_demand_owner unique (demand_id, owner_id),
    constraint ck_contact_status check (status in ('OPEN','ORDERED','CLOSED')),
    constraint demand_contact_demand_id_fkey foreign key (demand_id) references rental_demand (id),
    constraint demand_contact_owner_id_fkey foreign key (owner_id) references app_user (id),
    constraint demand_contact_item_id_fkey foreign key (item_id) references item (id),
    constraint demand_contact_conversation_id_fkey foreign key (conversation_id) references conversation (id),
    constraint demand_contact_order_id_fkey foreign key (order_id) references trade_order (id),
    key idx_contact_demand (demand_id, status)
) engine=InnoDB default charset=utf8mb4 collate=utf8mb4_0900_as_cs;

create table if not exists review (
    id          bigint auto_increment primary key,
    order_id    bigint not null,
    reviewer_id bigint not null,
    target_id   bigint not null,
    score       smallint not null,
    content     text not null default (''),
    status      varchar(8) not null default 'VISIBLE',
    created_at  datetime(6) not null default current_timestamp(6),
    constraint uk_review unique (order_id, reviewer_id),
    constraint ck_review_score check (score between 1 and 5),
    constraint ck_review_status check (status in ('VISIBLE','HIDDEN')),
    constraint review_order_id_fkey foreign key (order_id) references trade_order (id),
    constraint review_reviewer_id_fkey foreign key (reviewer_id) references app_user (id),
    constraint review_target_id_fkey foreign key (target_id) references app_user (id),
    key idx_review_target (target_id, status)
) engine=InnoDB default charset=utf8mb4 collate=utf8mb4_0900_as_cs;

create table if not exists ai_task (
    id                bigint auto_increment primary key,
    flow_type         varchar(20) not null,
    initiator_id      bigint not null,
    ref_type          varchar(16),
    ref_id            bigint,
    input_summary     json not null default (json_object()),
    prompt_config_key varchar(64) not null,
    model_id          varchar(64) not null,
    output            json,
    status            varchar(12) not null default 'PENDING',
    error_message     text,
    duration_ms       int,
    created_at        datetime(6) not null default current_timestamp(6),
    finished_at       datetime(6),
    constraint ck_ai_status check (status in ('PENDING','PROCESSING','SUCCEEDED','FAILED')),
    constraint ck_ai_ref check (ref_type is null or ref_type in ('ITEM','DEMAND','ORDER','MESSAGE','CATEGORY')),
    constraint ai_task_initiator_id_fkey foreign key (initiator_id) references app_user (id),
    key idx_ai_task_user (initiator_id, flow_type, created_at desc),
    key idx_ai_task_status (status)
) engine=InnoDB default charset=utf8mb4 collate=utf8mb4_0900_as_cs;

create table if not exists support_ticket (
    id                bigint auto_increment primary key,
    user_id           bigint not null,
    client_request_id varchar(64) not null,
    category          varchar(16) not null,
    title             varchar(80) not null,
    page_path         varchar(200),
    status            varchar(16) not null default 'OPEN',
    version           integer not null default 0,
    message_count     integer not null default 0,
    created_at        datetime(6) not null default current_timestamp(6),
    updated_at        datetime(6) not null default current_timestamp(6),
    constraint uk_ticket_request unique(user_id, client_request_id),
    constraint ck_ticket_category check(category in ('BUG','SUGGESTION','OTHER')),
    constraint ck_ticket_status check(status in ('OPEN','IN_PROGRESS','RESOLVED','CLOSED')),
    constraint support_ticket_user_id_fkey foreign key (user_id) references app_user (id),
    key idx_ticket_user (user_id, updated_at desc, id desc),
    key idx_ticket_status (status, updated_at desc, id desc)
) engine=InnoDB default charset=utf8mb4 collate=utf8mb4_0900_as_cs;

create table if not exists support_message (
    id          bigint auto_increment primary key,
    ticket_id   bigint not null,
    author_id   bigint not null,
    admin_reply boolean not null default false,
    content     text not null,
    file_ids    json not null default (json_array()),
    status      varchar(16),
    created_at  datetime(6) not null default current_timestamp(6),
    constraint ck_support_message_status check(status is null or status in ('OPEN','IN_PROGRESS','RESOLVED','CLOSED')),
    constraint support_message_ticket_id_fkey foreign key (ticket_id) references support_ticket (id),
    constraint support_message_author_id_fkey foreign key (author_id) references app_user (id),
    key idx_support_message_ticket (ticket_id, id)
) engine=InnoDB default charset=utf8mb4 collate=utf8mb4_0900_as_cs;

create table if not exists user_feedback (
    id         bigint auto_increment primary key,
    category   varchar(16) not null,
    content    varchar(1000) not null,
    created_at datetime(6) not null default current_timestamp(6),
    constraint ck_feedback_category check (category in ('BUG','SUGGESTION','OTHER')),
    constraint ck_feedback_content check (char_length(content) between 1 and 1000),
    key idx_feedback_created (created_at desc, id desc)
) engine=InnoDB default charset=utf8mb4 collate=utf8mb4_0900_as_cs;
