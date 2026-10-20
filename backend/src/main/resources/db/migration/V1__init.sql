-- V1__init.sql · 对应 01 基础设施 + 02 账号认证（见 00-overview §6 迁移计划）

-- ========== 02 账号认证 ==========

create table app_user (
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
create index idx_app_user_auth on app_user (auth_status);

-- ========== 01 基础设施 ==========

create table file_object (
    id              bigint generated always as identity primary key,
    uploader_id     bigint references app_user(id),
    purpose         varchar(32) not null,
    storage_key     varchar(255) not null,
    mime_type       varchar(128) not null,
    size_bytes      bigint not null,
    visibility      varchar(12) not null default 'PRIVATE',
    retention_until timestamptz,
    created_at      timestamptz not null default now(),
    constraint uk_file_storage_key unique (storage_key),
    constraint ck_file_visibility check (visibility in ('PRIVATE','AUTHENTICATED','PUBLIC')),
    constraint ck_file_purpose check (purpose in ('ITEM_IMAGE','HANDOVER_PHOTO','HANDOVER_VIDEO',
        'VERIFICATION_PROOF','EVIDENCE','CHAT_IMAGE','AVATAR')),
    constraint ck_file_size check (size_bytes > 0)
);
create index idx_file_uploader on file_object (uploader_id);
create index idx_file_retention on file_object (retention_until);

create table file_attachment (
    id            bigint generated always as identity primary key,
    file_id       bigint not null references file_object(id) on delete cascade,
    business_type varchar(32) not null,
    business_id   bigint not null,
    sort          int not null default 0,
    created_at    timestamptz not null default now(),
    constraint uk_file_attachment unique (business_type, business_id, file_id)
);
create index idx_attachment_business on file_attachment (business_type, business_id, sort);

create table meeting_place (
    id         bigint generated always as identity primary key,
    name       varchar(64) not null,
    area       varchar(128) not null default '',
    note       varchar(255) not null default '',
    active     boolean not null default true,
    created_at timestamptz not null default now(),
    updated_at timestamptz not null default now(),
    constraint uk_meeting_place_name unique (name)
);
insert into meeting_place (name, area, note) values
  ('图书馆前广场', '主校区', '示例面交点，正式运营前替换为真实面交点'),
  ('学生事务楼大厅', '主校区', '示例面交点，正式运营前替换为真实面交点');

create table notice (
    id           bigint generated always as identity primary key,
    title        varchar(128) not null,
    content      text not null,
    is_current   boolean not null default false,
    published_by bigint references app_user(id),
    published_at timestamptz not null default now()
);
create unique index uk_notice_current on notice (is_current) where is_current = true;
insert into notice (title, content, is_current) values
  ('校园租售平台交易与租赁须知',
   '1. 仅向本校认证用户开放，发布商品保证权属真实。
2. 禁止违禁品、假冒伪劣、诱导站外交易。
3. 面交当面清点，租出与归还均拍照留痕、签电子交接单。
4. 平台不代收货款、不设余额、不托管押金，不作价款担保与司法裁定。
5. 租赁损坏按交接记录协商，平台不裁定赔偿金额。
6. 违规对应分级处置，用户可申诉并提交凭证。
7. 涉诈、涉人身安全、涉违法，平台停号并移交学校或公安。', true);

create table audit_log (
    id          bigint generated always as identity primary key,
    actor_id    bigint not null references app_user(id),
    action      varchar(64) not null,
    target_type varchar(32),
    target_id   bigint,
    reason      text,
    details     jsonb,
    created_at  timestamptz not null default now()
);
create index idx_audit_actor_time on audit_log (actor_id, created_at desc);
create index idx_audit_action_time on audit_log (action, created_at desc);

-- ========== 02 账号认证（续） ==========

create table refresh_token (
    id         bigint generated always as identity primary key,
    user_id    bigint not null references app_user(id) on delete cascade,
    token_hash varchar(64) not null,
    expires_at timestamptz not null,
    revoked_at timestamptz,
    created_at timestamptz not null default now(),
    constraint uk_refresh_token_hash unique (token_hash)
);
create index idx_refresh_token_user on refresh_token (user_id);

create table account_recovery (
    id              bigint generated always as identity primary key,
    user_id         bigint not null references app_user(id) on delete cascade,
    credential_hash varchar(64) not null,
    expires_at      timestamptz not null,
    used_at         timestamptz,
    created_by      bigint references app_user(id),
    created_at      timestamptz not null default now(),
    constraint uk_account_recovery unique (credential_hash)
);

create table campus_verification (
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
create unique index uk_campus_verification_approved
    on campus_verification (school, student_no) where status = 'APPROVED';
