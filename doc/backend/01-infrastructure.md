# 校循环 AI 后端 · 01 基础设施模块

模块包 `com.educycle.infrastructure`。职责：文件服务、平台配置表（面交点、交易须知）、审计日志、全局公共组件（异常处理/错误码/分页/配置/时间）、定时任务登记。

边界：不放置商品、订单、消息的业务规则；业务模块通过其 service 协作。`file_object / file_attachment` 是全局唯一的“文件元数据 + 业务绑定”表，被认证（02）、商品（03）、消息（04）、交接（05）、案件（06）共同引用。

## 1. 数据表（db/schema.sql）

```sql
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
```

说明：

- `file_object` 不存二进制；`storage_key` 目录结构 `{yyyyMM}/{uploaderId}/{uuid}.ext`，由服务端生成。
- `file_object.purpose` 为上传时声明的用途（与 `FilePurpose` 对应，落库）：头像只能绑定 avatar 用途文件、认证材料只能绑定 verification_proof 用途文件（02 使用），防止敏感材料用途混用；敏感文件读取审计也按该字段判定。
- `visibility` 当前业务统一 `PRIVATE`：可读性由所绑定业务对象的权限规则决定（02 认证材料、03 商品图、04 聊天图、05 交接凭证、06 案件证据）；`AUTHENTICATED` / `PUBLIC` 为保留值。
- `file_attachment.business_type` 取值：`item_image`、`verification_proof`、`handover_photo`、`handover_video`、`evidence`、`chat_image`、`avatar`；一个文件可绑定多个业务（同一张照片用作商品图与交接凭证）。
- 文件绑定由业务模块在创建业务对象时内部完成（同一事务），不开放独立绑定接口。
- `retention_until` 到期且未被任何 `file_attachment` 引用（也非被订单证据引用）的文件由清理任务删除。
- `notice` 同时只有一个 `is_current`（部分唯一索引 `uk_notice_current` 保证）；订单创建时把当前版本全文写入订单快照（见 [05](05-trade.md)），后台发布新版本不影响已发送约定的内容。
- 种子数据：2 个示例面交点、1 版交易须知（内容为主方案附录核心条款摘要）；示例数据在运营前由后台替换。

## 2. 接口

### 2.1 学生端

#### POST /api/v1/files — 上传文件
- 请求：`multipart/form-data`，字段 `file`（二进制）、`purpose`（枚举）
- 响应：201 `{fileId, mimeType, sizeBytes}`
- 规格：

| purpose | 允许类型 | 单个上限 | 说明 |
|---|---|---|---|
| item_image | jpg/png/webp | 5MB | 每件商品最多 9 张（03 校验） |
| handover_photo | jpg/png/webp | 5MB | |
| handover_video | mp4/mov/webm | 50MB | 不转码，仅校验可播放格式 |
| verification_proof | jpg/png/webp | 5MB | |
| evidence | jpg/png/webp/mp4/mov/webm/pdf | 50MB | |
| chat_image | jpg/png/webp | 5MB | |
| avatar | jpg/png/webp | 2MB | |

- 规则：登录要求；`purpose` 落库，后续绑定按用途校验；魔数校验真实类型，扩展名不符即拒绝；上传后为未绑定状态，7 天内未被业务绑定则清理；不接受可执行文件与未处理的 SVG/HTML。

#### GET /api/v1/files/{id}/content — 读取文件
- 响应：文件流，`Content-Type` 为真实 MIME
- 权限：文件上传者，或所绑定业务对象的参与者，或有对应职责的后台账号（认证审核/案件处理/订单查询）。不可见一律返回 404，不暴露存在性。
- 审计：读取 `verification_proof`、`handover_photo`、`handover_video`、`evidence` 记 `audit_log`（action `FILE_SENSITIVE_VIEW`，details 含用途）。
- 前端预览方式：fetch 携带 token 获取 Blob 后生成对象 URL；后端不签发公开直链。

### 2.2 管理端（REVIEWER 或 ADMIN）

| 接口 | 说明 |
|---|---|
| `GET /admin/meeting-places` | 面交点列表（含停用；响应含 `createdAt`） |
| `POST /admin/meeting-places` | `{name, area, note}` 创建；重名 CONFLICT |
| `PUT /admin/meeting-places/{id}` | `{name?, area?, note?}` 修改 |
| `PUT /admin/meeting-places/{id}/active` | `{active}` 启用/停用；停用后不可被新订单选择，已有订单不受影响 |
| `GET /admin/notices` | 须知版本列表 |
| `POST /admin/notices` | `{title, content}` 发布新版本；同事务把旧版 `is_current` 置 false |
| `GET /admin/audit-logs?actorId&action&from&to&page` | 审计查询 → `{items:[{id, actor:{id,nickname}, action, targetType, targetId, reason, createdAt}]}` |

学生端公开查询（登录即可）：

| 接口 | 说明 |
|---|---|
| `GET /meeting-places` | 有效面交点列表，供发送/修改约定选择 |

## 3. 公共组件

- `GlobalExceptionHandler`（@RestControllerAdvice）：

| 异常 | 结果 |
|---|---|
| MethodArgumentNotValidException / ConstraintViolationException | VALIDATION_ERROR 400，message 取首个字段错误 |
| HttpMessageNotReadableException / MethodArgumentTypeMismatchException / MissingServletRequestParameterException | VALIDATION_ERROR 400（JSON 格式错误、参数类型不符、缺参） |
| HttpRequestMethodNotSupportedException / HttpMediaTypeNotSupportedException | VALIDATION_ERROR 400 |
| MaxUploadSizeExceededException | VALIDATION_ERROR 400 |
| BizException | 对应 ErrorCode 与 HTTP |
| AccessDeniedException | FORBIDDEN 403 |
| NoResourceFoundException | NOT_FOUND 404 |
| DataIntegrityViolationException（唯一约束） | CONFLICT 409 + 记录日志（不暴露 SQL 细节） |
| 其余 Throwable | INTERNAL_ERROR 500 + 记录堆栈（traceId） |

- `ErrorCode` 枚举：全局错误码见 [00 §4](00-overview.md)，模块特有码在各模块注册。
- `PageResponse<T>`：`{items, page, size, total}`；`PageRequest` 校验 page ≥ 0、1 ≤ size ≤ 100。
- `EduCycleProperties`（@ConfigurationProperties "educycle"）：schoolName、trade{responseTimeout, maxPendingOrders, appealWindow, reviewSla}、file{dir, itemImageMax, itemImageCount, videoMax}、ai{baseUrl=https://api.deepseek.com, apiKey, model=deepseek-flash, timeout, maxConcurrent, queue}、rateLimit{...}、platform.serviceUid。AI 配置通过 `AI_BASE_URL`、`AI_API_KEY`、`AI_MODEL` 注入；请求协议和失败处理见 [10-ai](10-ai.md) §2。
- `AuditService.record(actorId, action, targetType, targetId, reason, details)`。
- 计费一律 `Asia/Shanghai`，存储一律 UTC。
- traceId：客户端 `X-Trace-Id`（`[A-Za-z0-9-]{8,64}` 白名单内复用，否则生成短随机 ID）入 MDC，响应错误体与日志共用，并回写响应头 `X-Trace-Id`。
- 限流：内存令牌桶，桶条目上限 5000，超限先清 1 小时未活跃桶、仍超限按最近访问淘汰，防止伪造 IP 无界增长。

## 4. 定时任务

| 任务 | 所属模块 | 周期 | 动作 | 幂等保证 |
|---|---|---|---|---|
| order-response-timeout | 05 | 30s | `FOR UPDATE SKIP LOCKED` 取出到期的 PENDING_RESPONSE 订单（≤50 笔）→ 取消并释放占用 | stage 条件更新 |
| demand-expire | 08 | 1min | ACTIVE 且过 `expires_at` → EXPIRED，通知发布者 | status 条件更新 |
| sanction-expire | 06 | 1min | ACTIVE 且过 `expires_at` → EXPIRED | status 条件更新 |
| appeal-reminder | 06 | 1h | 申诉截止 24 小时内未提交 → 通知（通知唯一约束去重） | 通知唯一约束 |
| file-cleanup | 本模块 | 每日 03:00 | 删除 `retention_until` 到期且未被引用的文件（每文件独立事务：先删记录，再删磁盘文件） | 删除前存在性检查 |

所有任务：`@Scheduled` 单实例运行，不使用分布式锁；任务动作在事务内重新校验状态，不信任扫描时的结果；单轮失败只记日志，不阻塞下一轮。

## 5. 验收点

- 超限、错误类型、可执行文件上传被拒绝；文件只能经鉴权接口读取，存储路径本身不对外。
- 未绑定且过期的文件被清理；已被业务引用的证据文件不被清理。
- 敏感材料查看留下审计记录，可查查看者与用途。
- 面交点、交易须知可在后台维护；须知当前版本唯一确定，订单能取到约定时版本。
