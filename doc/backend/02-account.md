# 校循环 AI 后端 · 02 账号与校园认证模块

模块包 `com.educycle.account`。职责：学生账号注册/登录/令牌、一次性密码重置、校园身份认证提交与后台审核、账号状态与后台账号管理。

边界：为所有模块提供“当前身份与权限”能力（当前用户、认证状态、处罚查询）；不处理订单金额；交易级权限执行由 trade（05）等模块调用本模块查询后自行校验。

## 1. 数据表（db/schema.sql）

```sql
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

create table refresh_token (
    id         bigint generated always as identity primary key,
    user_id    bigint not null references app_user(id) on delete cascade,
    token_hash varchar(64) not null,
    expires_at timestamptz not null,
    rotated_at timestamptz,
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
```

说明：

- `app_user.avatar_file_id` 不加外键（头像可随时更换，service 层校验归属）。
- `school` 字段在注册/提交认证时从配置 `educycle.school-name` 写入；单校系统下值相同，保留字段以便扩展。
- `campus_verification` 每用户一条记录；驳回后重新提交更新原记录并回到 PENDING，不会自动成为已认证。
- 初始管理员账号：启动初始化器（幂等）读取环境变量 `EDUCYCLE_ADMIN_INITIAL_PASSWORD`，不存在则创建用户 `admin`（role ADMIN）；环境变量未设置时跳过并记录告警。
- 枚举语义：auth_status `UNVERIFIED`（未提交）/ `PENDING`（待审）/ `VERIFIED`（已认证）/ `REJECTED`（驳回）；account_status `ACTIVE` / `SUSPENDED`（L4 处罚使用）/ `DISABLED`（人工彻底停用），各状态允许的业务能力统一由 [06 §3.1](06-governance.md) 能力判断定义；role 见 [00 §5.2](00-overview.md)。
- `is_demo`：演示账号标记，由演示数据脚本（H 阶段）创建时置 true；运营统计默认排除演示账号（09），台账导出带演示标记（07），演示数据不计入真实经营统计。

## 2. 接口

### 2.1 认证（免登录）

#### POST /api/v1/auth/captcha — 获取图形验证码
- 请求 `{scene: "REGISTER" | "LOGIN", username?}`（LOGIN 场景须带 username，否则 `VALIDATION_ERROR`）
- 响应 `{captchaId, imageDataUrl, expiresAt}`：`imageDataUrl` 为 4 位数字 PNG（base64 data URL，120×44，干扰线/噪点/随机旋转）；默认 120s 有效
- 规则：答案与 `captchaId` 用 SecureRandom 生成，仅存服务端短期内存（随生成清理过期），不出现在 JSON/页面/日志；校验通过后一次性消费，重复使用 `CAPTCHA_EXPIRED`

#### POST /api/v1/auth/register — 注册
- 请求 `{username, password, nickname, captchaId, captchaAnswer}`（验证码开启时必填）
- 响应 201 `{id, username, nickname, authStatus: "UNVERIFIED"}`
- 规则：username 3–32 位 `[a-zA-Z0-9_]`；password 8–64 位；nickname 1–32 位；重名 `USERNAME_TAKEN`；限流按“账号+客户端”隔离（默认 0=不限）；不接收 role 字段。

#### POST /api/v1/auth/login — 登录
- 请求 `{username, password, captchaId?, captchaAnswer?}`
- 响应：

```json
{
  "user": { "id": "1", "username": "s2023001", "nickname": "小明", "avatarFileId": null, "authStatus": "UNVERIFIED", "role": "STUDENT" },
  "accessToken": "eyJ...",
  "refreshToken": "4f2a9c...",
  "accessExpiresAt": "2026-10-20T03:00:00Z"
}
```

- 规则：Argon2 校验；成功更新 `last_login_at` 并清除该账号登录失败状态；失败统一 `UNAUTHENTICATED`（不区分用户名或密码错误）；账号 DISABLED 时提示“账号已停用”；限流按“账号+客户端”隔离（默认 0=不限）。
- 验证码触发（`educycle.captcha`，独立开关）：同账号连续 3 次（`login-failure-threshold`）密码失败后要求验证码——按账号记录失败计数（15 分钟 `login-failure-window` 无失败或成功登录清除，同网络其他账号不受影响）；第 3 次失败响应带 `details.captchaRequired=true`；此后缺验证码 → `CAPTCHA_REQUIRED`，错误/过期 → `CAPTCHA_INVALID` / `CAPTCHA_EXPIRED`；验证码通过后仍因密码错误失败时验证码已消费，需换图重填。

#### POST /api/v1/auth/refresh — 刷新令牌
- 请求 `{refreshToken}` → 响应 `{accessToken, refreshToken, accessExpiresAt}`
- 规则：首次使用记录 `rotated_at` 并签发新 refresh。多标签页宽限从首次轮换起固定为 60 秒，重复刷新不延长；`revoked_at` 非空表示强制撤销，不享受宽限。重用强制撤销、过期或超出轮换宽限的令牌，会撤销该用户全部 refresh 并返回 `REFRESH_TOKEN_INVALID`。

#### POST /api/v1/auth/logout — 登出
- 请求 `{refreshToken}`（需登录态）→ 204；吊销该用户全部 refresh 令牌（登出重放旧令牌时，已轮换出的新令牌一并失效，防会话复活）。

#### POST /api/v1/auth/recovery/apply — 重置密码
- 请求 `{credential, newPassword}` → 204
- 规则：credential 为后台签发的一次性凭据（24 小时有效、单次使用）；成功后改密码、吊销该用户全部 refresh 令牌、凭据置为已使用；失败统一 `REFRESH_TOKEN_INVALID`。

### 2.2 个人资料（登录）

#### GET /api/v1/me
- 响应：

```json
{
  "id": "1", "username": "s2023001", "nickname": "小明", "avatarFileId": null,
  "authStatus": "VERIFIED", "accountStatus": "ACTIVE", "role": "STUDENT",
  "verification": { "status": "APPROVED", "reason": null, "submittedAt": "2026-10-20T01:00:00Z" },
  "activeSanctions": []
}
```

- `activeSanctions` 查询 governance（06）生效处罚；06 未实现前返回空数组，接口契约固定。

#### PATCH /api/v1/me
- 请求 `{nickname?, avatarFileId?}`（至少一个）
- 规则：avatarFileId 必须是本人上传的 avatar 文件；成功后原头像文件若无其他绑定进入待清理。

#### GET /api/v1/users/{id} — 用户公开资料
- 响应 `{id, nickname, avatarFileId, verified, createdAt}`；`verified` 为校园认证是否通过，不返回角色/处罚/真实姓名。
- 用途：公开用户主页与评价页头部展示。
- 404 `NOT_FOUND`（用户不存在）。

### 2.3 校园认证（登录）

#### POST /api/v1/verifications — 提交认证
- 请求 `{fullName, studentNo, proofFileId}`
- 响应 201 `{id, status: "PENDING", submittedAt}`
- 规则：每用户一条记录（REJECTED/UNVERIFIED 可提交，更新原记录回 PENDING）；VERIFIED 再提交返回 CONFLICT；proofFileId 必须是本人上传的 verification_proof 文件（[01](01-infrastructure.md)）；材料为学生证 / 校园卡 / 学信网学籍证明截图；school 取配置；限流默认 0=不限（认证状态校验仍执行）。

#### GET /api/v1/verifications/me
- 响应 `{status, fullName, studentNoMasked, reason, submittedAt, reviewedAt, proofFileId}`；未提交返回 `{status: "UNVERIFIED"}`。
- studentNoMasked：保留前 4 位与后 2 位，中间以 `*` 代替（如 `2023***01`）。

### 2.4 管理端

后台账号管理（ADMIN）：

| 接口 | 请求 | 说明 |
|---|---|---|
| `POST /admin/users` | `{username, password, nickname, role: REVIEWER\|ADMIN}` | 创建后台账号；记审计 |
| `GET /admin/users?keyword&authStatus&role&page` | — | 列表 `{items:[{id, username, nickname, authStatus, accountStatus, role, createdAt, lastLoginAt}]}` |
| `GET /admin/users/{id}` | — | 详情：用户 + 认证记录 + 生效处罚 + 统计 `{items, orders}` |
| `PUT /admin/users/{id}/role` | `{role}` | 改角色；仅后台账号（REVIEWER/ADMIN）可改，不能修改自己，最后一个 ADMIN 不可降级；记审计 |
| `POST /admin/users/{id}/status` | `{status: ACTIVE\|SUSPENDED\|DISABLED, reason}` | DISABLED 立即生效（下次请求即拒绝）并吊销其全部 refresh 令牌；不能修改自己，最后一个 ADMIN 不可停用；reason 必填；记审计 |
| `POST /admin/users/{id}/recovery` | — | 签发一次性重置凭据，响应 `{credential, expiresAt}`（仅本次可见，库中存哈希）；记审计 |

认证审核（REVIEWER 或 ADMIN）：

| 接口 | 请求 | 说明 |
|---|---|---|
| `GET /admin/verifications?status&page` | — | 认证列表，`status` 缺省 `PENDING`，可查 `APPROVED`/`REJECTED`；`{items:[{id, userId, username, nickname, fullName, studentNo, proofFileId, submittedAt}]}` |
| `POST /admin/verifications/{id}/approve` | — | 同事务：认证记录 → APPROVED、app_user.authStatus → VERIFIED、通知用户、记审计；(school, studentNo) 唯一约束冲突 → CONFLICT“该学号已被其他账号认证” |
| `POST /admin/verifications/{id}/reject` | `{reason}` | reason 必填；同事务置 REJECTED + 通知 + 审计 |

## 3. 核心逻辑

- `JwtService`：签发 access（HS256，claims `sub/username/role`，exp）；签发 refresh（SecureRandom 256 位，SHA-256 哈希入库）；校验 access。
- `JwtAuthFilter`（OncePerRequestFilter）：解析 Bearer → 校验签名与有效期 → 按主键加载 AppUser → DISABLED 拒绝 → 写入 SecurityContext（userId、username、role、authStatus）。
- 免登录路径白名单：`/auth/register`、`/auth/login`、`/auth/refresh`、`/auth/recovery/apply`、`/actuator/health`、OPTIONS 预检。
- `/api/v1/admin/**` 要求角色 REVIEWER/ADMIN；标注 ADMIN 的接口再校验一次。
- 认证审核是唯一入口：`app_user.authStatus` 与 `campus_verification.status` 始终同事务更新，不做双写。
- 令牌吊销：`update refresh_token set revoked_at = now() where user_id = ? and revoked_at is null`。

## 4. 验收点

- 注册不接收 role；后台账号不能自助注册。
- 未认证（authStatus ≠ VERIFIED）可以登录、查看公开内容，但发布/发送约定/求租/咨询被 trade 层拒绝（`VERIFICATION_REQUIRED`）。
- 同一学校+学号并发提交审核：仅一人可通过，另一人收到 CONFLICT。
- 重置密码、账号停用后，旧 refresh 令牌全部失效；DISABLED 账号的下次请求被拒绝。
- 他人认证材料（含直接猜文件 ID）读取返回 404/403；后台查看记审计。
- 两个学生账号 + 一个后台账号可完成：注册 → 登录 → 提交认证 → 后台审核 → 已认证。
