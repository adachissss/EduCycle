# 11. 服务启动与接口总览

面向前端开发与部署：服务如何启动、全局约定（认证/序列化/错误/分页）与全部接口清单。
字段级细则与业务规则见各模块设计文档（02~10），本文不重复。

## 1. 服务启动

### 1.1 运行环境

| 依赖 | 版本 | 说明 |
|---|---|---|
| JDK | 21 | 构建与运行 |
| PostgreSQL | 18 | 唯一数据库（jsonb 承载属性/输出） |
| Gradle | 9.3.x | 仓库自带 wrapper，无需另装 |

### 1.2 环境变量

| 变量 | 必填 | 默认值 | 说明 |
|---|---|---|---|
| `DB_URL` | 否 | `jdbc:postgresql://localhost:5432/educycle` | 数据库连接串 |
| `DB_USER` / `DB_PASSWORD` | 否 | `educycle` / `educycle` | 数据库账号 |
| `JWT_SECRET` | 生产必填 | 开发默认值 | 长度 ≥ 32 字节 |
| `FILE_DIR` | 否 | `./data/files` | 文件存储目录（容器内 `/data/educycle/files`） |
| `AI_API_KEY` | 否 | 空 | DeepSeek key；未设置时 AI 任务返回 `AI_NOT_CONFIGURED`，其余功能不受影响 |
| `AI_BASE_URL` | 否 | `https://api.deepseek.com` | OpenAI 兼容端点 |
| `AI_MODEL` | 否 | `deepseek-flash` | 模型 ID |
| `EDUCYCLE_ADMIN_INITIAL_PASSWORD` | 否 | 空 | 设置且 `admin` 用户不存在时，启动创建初始管理员（账号 `admin`，ADMIN 角色、已认证）；未设置跳过并告警 |

### 1.3 本地开发启动

```bash
export JAVA_HOME=/usr/lib/jvm/temurin-21   # 无 PATH java 时
cd backend
DB_URL=jdbc:postgresql://localhost:5432/educycle \
DB_USER=educycle DB_PASSWORD=educycle \
JWT_SECRET='dev-local-secret-0123456789-0123456789abcdef' \
AI_API_KEY='sk-...' \
./gradlew bootRun
```

- 服务端口 `8080`；健康检查 `GET /actuator/health`（公开）。
- **数据库初始化**：启动时执行 `db/schema.sql`（建表）+ `db/data.sql`（种子品类/面交点）。脚本面向空库、不做增量迁移——结构变化时改脚本并重建数据库。
- AI 提示词为 classpath 资源 `ai/prompts/*.md`，随包发布，启动时缺失即启动失败。

### 1.4 Docker 构建与运行

```bash
docker build -t educycle-backend -f backend/Dockerfile backend/
docker run -d -p 8080:8080 \
  -e DB_URL=... -e DB_USER=... -e DB_PASSWORD=... \
  -e JWT_SECRET=... \
  -e AI_API_KEY=... \
  -e EDUCYCLE_ADMIN_INITIAL_PASSWORD='初始密码' \
  -v educycle-files:/data/educycle/files \
  educycle-backend
```

多阶段构建（gradle:9.3.1-jdk21 → temurin:21-jre，非 root），镜像自带 HEALTHCHECK。

### 1.5 测试

```bash
cd backend && ./gradlew test   # Testcontainers 自动拉起 Postgres 18，stub 模型服务
```

## 2. 全局约定

### 2.1 认证

- 登录成功后，私有接口一律携带 `Authorization: Bearer <accessToken>`（access TTL 2h）。
- access 过期：`POST /api/v1/auth/refresh` 换新令牌对（refresh TTL 30d；首次轮换后有固定 60 秒多标签页宽限，重复刷新不延长；强制撤销立即生效）。
- 公开接口（无需令牌）：`/api/v1/auth/register`、`/api/v1/auth/login`、`/api/v1/auth/captcha`、`/api/v1/auth/refresh`、`/api/v1/auth/recovery/apply`、`/actuator/health`。
- 其余 `/api/v1/**` 均需登录；`/api/v1/admin/**` 需 `ADMIN` 或 `REVIEWER` 角色（学生请求返回 403）。
- 未登录/令牌无效 → `401 UNAUTHENTICATED`；未通过校园认证发布/发送约定 → `403 VERIFICATION_REQUIRED`；处罚限制操作 → `403 SANCTION_BLOCKED`。

### 2.2 序列化

- **所有 Long ID 在 JSON 中为字符串**（防 JS 精度丢失），如 `"itemId": "12"`；请求体同样接受字符串或数字。
- 时间 ISO-8601（`2026-10-21T07:49:22Z`）；纯日期 `yyyy-MM-dd`。
- 金额一律**分（cents）**整数。

### 2.3 错误响应

```json
{ "code": "QUOTE_CHANGED", "message": "约定已更新，请按最新内容确认", "traceId": "9f2c1a" }
```

`details` 为可选结构化字段（缺省不输出），如登录第 3 次失败返回 `{ "details": { "captchaRequired": true } }`。`429 RATE_LIMITED` 附带 `Retry-After` 响应头。HTTP 状态码与 `code` 一一对应；前端按 `code` 分支。全部错误码：

| HTTP | code | 含义 |
|---|---|---|
| 400 | VALIDATION_ERROR | 入参校验失败（message 为具体原因） |
| 400 | AI_PROVIDER_REQUEST_ERROR | 模型请求被供应商拒绝 |
| 401 | UNAUTHENTICATED / REFRESH_TOKEN_INVALID | 未登录或令牌无效 / 刷新令牌无效 |
| 401 | AI_PROVIDER_AUTH_ERROR | 模型服务鉴权失败 |
| 402 | AI_PROVIDER_BILLING_ERROR | 模型服务欠费 |
| 403 | FORBIDDEN | 无权限 |
| 403 | VERIFICATION_REQUIRED | 需先完成校园认证 |
| 403 | SANCTION_BLOCKED | 当前处罚限制该操作 |
| 404 | NOT_FOUND | 资源不存在（他人私有资源同样 404，不暴露存在性） |
| 409 | CONFLICT / DUPLICATE_CLIENT_KEY | 状态冲突 / 幂等键已用于不同内容 |
| 409 | USERNAME_TAKEN | 用户名已占用 |
| 409 | ITEM_OCCUPIED / ITEM_NOT_AVAILABLE | 商品被占用 / 不可交易 |
| 409 | ORDER_STATE_CONFLICT / ORDER_RESPONSE_EXPIRED | 订单状态不符 / 约定响应已超时（已自动取消） |
| 409 | QUOTE_CHANGED | 确认/修改的约定修订号已过期（约定已被更新，需按最新内容重新确认） |
| 409 | AGREEMENT_EXISTS | 该会话已有待确认交易约定 |
| 409 | CAPTCHA_REQUIRED / CAPTCHA_INVALID / CAPTCHA_EXPIRED | 需验证码 / 验证码错误（含场景不符） / 验证码过期或已消费 |
| 409 | HANDOVER_STAGE_MISMATCH / HANDOVER_REVISION_CHANGED | 交接阶段不符 / 交接单已被修订 |
| 409 | APPEAL_WINDOW_CLOSED | 申诉窗口已过 |
| 409 | DEMAND_NOT_ACTIVE | 需求非生效中 |
| 422 | AI_INVALID_OUTPUT | 模型输出无效（任务 FAILED，可重试） |
| 429 | RATE_LIMITED | 触发限流（默认配置 0=不限；启用正值时按场景隔离，见 00 §5.3） |
| 429 | AI_TASK_LIMIT | 当日 AI 次数用完（`ai-per-day` 默认 0=不限） |
| 429 | AI_PROVIDER_RATE_LIMITED | 模型供应商限流（重试后仍失败） |
| 500 | INTERNAL_ERROR | 服务端异常（凭 traceId 排查） |
| 503 | AI_NOT_CONFIGURED / AI_PROVIDER_UNAVAILABLE / AI_BUSY | 未配置 AI key / 服务不可用 / 队列已满 |
| 504 | AI_TIMEOUT | 模型响应超时 |

### 2.4 分页

请求：`page`（0 起）、`size`（默认 20，最大 100）。响应统一：

```json
{ "items": [ ... ], "page": 0, "size": 20, "total": 57 }
```

### 2.5 幂等

发送约定 `idempotencyKey`、发消息 `clientMsgId`：相同键重复提交返回原资源（200）而非新建；同键不同内容 → `DUPLICATE_CLIENT_KEY`。

## 3. 接口清单

反馈工单的用户提交、截图、对话、管理员处理接口与状态约定见 [用户反馈与工单](support-tickets.md)。

权限列：`—` 公开 / `登录` 学生 / `后台` ADMIN 或 REVIEWER。带 `?page&size` 的 GET 均为分页接口（§2.4），下表从略。

### 3.1 账号与认证（02）

| 方法 | 路径 | 权限 | 说明 |
|---|---|---|---|
| POST | /api/v1/auth/captcha | — | 获取数字图片验证码 `{scene: REGISTER\|LOGIN, username?}`（登录场景须带 username）→ `{captchaId, imageDataUrl, expiresAt}`（默认 120s，答案仅存服务端） |
| POST | /api/v1/auth/register | — | `{username, password, nickname, captchaId, captchaAnswer}` → 201 `{id, username, nickname, authStatus}`；验证码开启时必填 |
| POST | /api/v1/auth/login | — | `{username, password, captchaId?, captchaAnswer?}` → `{user, accessToken, refreshToken, accessExpiresAt}`；账号连续 3 次密码失败后要求验证码（15 分钟无失败/成功登录清除；第 3 次失败响应 `details.captchaRequired=true`，此后缺验证码 `CAPTCHA_REQUIRED`） |
| POST | /api/v1/auth/refresh | — | `{refreshToken}` → 新令牌对；首次轮换后固定宽限 60 秒，强制撤销无宽限；重用失效令牌会撤销该用户全部 refresh |
| POST | /api/v1/auth/logout | 登录 | 立即撤销该用户全部 refresh 令牌 |
| POST | /api/v1/auth/recovery/apply | — | `{credential, newPassword}`：凭后台签发的恢复凭证自助改密 |
| GET | /api/v1/me | 登录 | `{id, username, nickname, avatarFileId, authStatus, accountStatus, role, verification, activeSanctions}` |
| PATCH | /api/v1/me | 登录 | `{nickname≤32?, avatarFileId?}`（头像需先上传，purpose=`avatar`） |
| POST | /api/v1/verifications | 登录 | 提交校园认证 `{fullName≤32, studentNo≤32, proofFileId}`（purpose=`verification_proof`）；驳回后可换证明重提 |
| GET | /api/v1/verifications/me | 登录 | 本人认证状态（含驳回原因） |
| POST | /api/v1/admin/users | 后台 | 创建学生账号 |
| GET | /api/v1/admin/users | 后台 | 用户列表（搜索/角色/认证状态筛选） |
| GET | /api/v1/admin/users/{id} | 后台 | 用户详情（含认证与处罚） |
| PUT | /api/v1/admin/users/{id}/role | 后台 | `{role}` |
| POST | /api/v1/admin/users/{id}/status | 后台 | 停用/启用 `{status, reason?}` |
| POST | /api/v1/admin/users/{id}/recovery | 后台 | 签发一次性密码恢复凭证 → `{credential, expiresAt}` |
| GET | /api/v1/admin/verifications | 后台 | 认证审核列表（状态筛选） |
| POST | /api/v1/admin/verifications/{id}/approve | 后台 | 通过 |
| POST | /api/v1/admin/verifications/{id}/reject | 后台 | 驳回 `{reason}` |

### 3.2 文件（01）

| 方法 | 路径 | 权限 | 说明 |
|---|---|---|---|
| POST | /api/v1/files | 登录 | multipart `file` + `purpose` → `{fileId}`。purpose：`item_image` / `verification_proof` / `avatar` / `handover_photo` / `handover_video` / `chat_image` / `evidence`（案件证据与服务成本凭证共用；图/视频/PDF ≤50MB）；其余图片类 ≤5MB，MIME 魔数校验 |
| GET | /api/v1/files/{id}/content | 登录 | 鉴权取文件流（Content-Type + `Cache-Control: private, max-age=3600`）。归属/可见性校验：如聊天图片仅会话参与者可读，后台隐藏后参与者不可读 |

前端统一图片预处理（`@educycle/shared` 的 `compressImage`，适用于商品照片 `item_image` 与头像 `avatar` 两个 purpose）：最长边 1920px 等比缩小、小图不放大；JPEG 质量从 85 起按需递减，透明 PNG 保留 PNG 格式；小于 300KB 且尺寸达标的文件跳过；压缩结果比原文件更大时上传原文件。非 JPEG/PNG（如 WebP）不处理。处理在用户设备端完成，服务端校验与存储不变。

### 3.3 品类与商品（03）

| 方法 | 路径 | 权限 | 说明 |
|---|---|---|---|
| GET | /api/v1/categories | — | 品类列表：含属性 schema（动态表单数据源）、参考价区间、交接模板 |
| GET | /api/v1/items | 登录 | 学生端商品列表：`keyword?` / `categoryId?` / `mode: sale\|rent?` / `priceMin?` / `priceMax?`（单位分）；每商品至多 3 张图；含物主名片 |
| GET | /api/v1/items/mine | 登录 | 我的商品：`status?`（缺省 all） |
| POST | /api/v1/items | 登录 | 发布/存草稿 `{categoryId, title≤80, description≤2000?, conditionGrade, flaws≤500?, accessories[≤20]?, imageFileIds[≤9]?, attrs?, forSale, salePriceCents?, forRent, dailyRentCents?, depositCents?, minRentDays?, maxRentDays?, serviceFeeCents?, serviceFeeNote≤128?, submit}` → `{itemId, reviewStatus}`（submit=true 进审核） |
| GET | /api/v1/items/{id} | 登录 | 详情（他人仅见 APPROVED，否则 404） |
| PATCH | /api/v1/items/{id} | 登录 | 物主编辑（占用中不可编辑；内容变更回 PENDING 重审） |
| POST | /api/v1/items/{id}/publish | 登录 | 草稿提交审核（仅 DRAFT） |
| POST | /api/v1/items/{id}/shelf | 登录 | 上/下架 `{on: true\|false}`（下架仅 AVAILABLE；上架需 APPROVED 且 OFF_SHELF） |
| GET | /api/v1/admin/items | 后台 | 商品列表（状态/品类/关键词筛选） |
| GET | /api/v1/admin/items/{id} | 后台 | 商品详情（含物主与图片） |
| POST | /api/v1/admin/items/{id}/approve | 后台 | 审核通过 |
| POST | /api/v1/admin/items/{id}/reject | 后台 | 驳回 `{reason}`（通知物主，可修改重提） |
| POST | /api/v1/admin/items/{id}/takedown | 后台 | 强制下架/恢复 |
| GET | /api/v1/admin/categories | 后台 | 品类列表（含停用） |
| POST | /api/v1/admin/categories | 后台 | 新增品类 `{code, name, saleEnabled?, rentalEnabled?, attributeSchema?, handoverTemplate?, referencePrice?, sort?}`；code 唯一 |
| PUT | /api/v1/admin/categories/{id} | 后台 | 维护品类（schema/参考价/模板/启用停用） |

### 3.4 求租与匹配（08）

| 方法 | 路径 | 权限 | 说明 |
|---|---|---|---|
| GET | /api/v1/demands | 登录 | 生效中需求列表 |
| POST | /api/v1/demands | 登录 | 发布/存草稿 `{title≤80, purpose≤500?, categoryId, startDate, returnDate, maxDailyRentCents, requiredAttrs?, depositBudgetCents?, meetingPlaceId?, meetingPlaceText?≤40, submit}`（面交点偏好：平台 id 与自定义文本二选一，id 优先） |
| GET | /api/v1/demands/mine | 登录 | 我的需求（含驳回原因），`status?` |
| GET | /api/v1/demands/{id} | 登录 | 详情 |
| GET | /api/v1/demands/{id}/matches | 登录 | 规则匹配候选：`{candidates:[{itemId, title, images, dailyRentCents, depositCents, matchReasons, unmet}], count}`（硬条件过滤 + 未满足项提示） |
| POST | /api/v1/demands/{id}/contact | 登录 | 任何认证用户联系求租者 `{itemId?, message?}` → 201 新建 / 200 已有联系记录 `{conversationId, contactId}`；统一建立求租沟通会话（DEMAND），itemId 仅记录联系意向，不改变会话类型 |
| GET | /api/v1/demands/{id}/contacts | 登录/后台 | 需求回应列表（发布者或后台）：`[{id, owner, item{id,title,image,dailyRentCents}|null, conversationId, status, orderId, createdAt}]`（先沟通未带商品时 item 为 null） |
| PATCH | /api/v1/demands/{id} | 登录 | 修改（DRAFT 保持草稿；ACTIVE 回 PENDING 重审） |
| POST | /api/v1/demands/{id}/submit | 登录 | 草稿提交审核 |
| POST | /api/v1/demands/{id}/close | 登录 | 关闭 `{resolved?}`（true 表示已满足） |
| GET | /api/v1/admin/demands | 后台 | 需求列表（状态筛选） |
| GET | /api/v1/admin/demands/{id} | 后台 | 审核详情（全量字段 + 审核信息，不限状态） |
| POST | /api/v1/admin/demands/{id}/approve | 后台 | 通过 |
| POST | /api/v1/admin/demands/{id}/reject | 后台 | 驳回 `{reason}` |
| POST | /api/v1/admin/demands/{id}/close | 后台 | 后台关闭 `{reason}` |

### 3.5 交易：约定/订单/交接（05）

| 方法 | 路径 | 权限 | 说明 |
|---|---|---|---|
| GET | /api/v1/orders | 登录 | 我的订单：`tab?`（买方/物主分组）、`stage?` |
| GET | /api/v1/orders/{id} | 登录 | 详情（参与者；含商品/双方/约定/交接/阶段、生效归还时间 `schedule.returnMeetingTime/returnMeetingPlaceId`、变更历史 `changes`；款项线下处理无逐笔款项接口） |
| POST | /api/v1/orders/{id}/accept | 登录 | 确认约定 `{revision}`：买卖双方均可；修订号过期 → `QUOTE_CHANGED`；双方确认同一修订后锁定并占用商品（超时 `ORDER_RESPONSE_EXPIRED`） |
| POST | /api/v1/orders/{id}/reject | 登录 | 拒绝约定 `{reason}`（仅非发起方，仅 PENDING_RESPONSE） |
| POST | /api/v1/orders/{id}/withdraw | 登录 | 撤回约定（仅发起方，仅 PENDING_RESPONSE，双方确认前） |
| POST | /api/v1/orders/changes | 登录 | 发起变更 `{orderId, changeType: "CANCEL"\|"RETURN_SCHEDULE", proposal}`：CANCEL `{reason?}`；RETURN_SCHEDULE（仅 RENTING 租赁）`{returnDate, returnMeetingTime, returnMeetingPlaceId? | returnMeetingPlaceText?≤40, rentAdjustmentCents, note?}`（地点二选一，id 优先）（提前 ≤0 / 延期 ≥0；同一订单仅一条 PENDING） |
| POST | /api/v1/orders/changes/{id}/accept | 登录 | 对方接受：CANCEL 取消订单；RETURN_SCHEDULE 更新订单生效归还时间/地点 |
| POST | /api/v1/orders/changes/{id}/reject | 登录 | 对方拒绝 `{reason?}` |
| POST | /api/v1/orders/changes/{id}/withdraw | 登录 | 发起方撤回 |
| GET | /api/v1/orders/{id}/handovers | 登录 | 交接单列表 |
| GET | /api/v1/handovers/template?orderId=&kind= | 登录 | 交接模板 `{baseChecklist[], defects[], accessories[], aiExtraItems[], shootHints[]}`（AI 建议见 §3.11） |
| POST | /api/v1/orders/{id}/handovers | 登录 | 提交/修订交接单 `{kind: SALE\|RENT_OUT\|RETURN, checklist[], flaws?, accessories[], fileIds[], note?, itemState?: AVAILABLE\|OFF_SHELF（物主提交 RETURN 必填）, settlementSummary:{offlineSettled, depositRefundCents?, depositDeductionCents?, deductionReason?}}`（提交人自动确认；押金>0 的 RETURN 退还+扣减须等于约定押金；已确认后修订生成新版本，旧版 SUPERSEDED；RETURN 有待确认归还变更 → `ORDER_STATE_CONFLICT`） |
| GET | /api/v1/handovers/{id} | 登录 | 交接单详情（含双方确认、结算声明与附件） |
| POST | /api/v1/handovers/{id}/confirm | 登录 | 对方确认（双方齐全 → 阶段推进/完成判定） |
| GET | /api/v1/admin/orders | 后台 | 订单监控（阶段/状态/关键词筛选） |
| GET | /api/v1/admin/orders/{id} | 后台 | 订单详情（全量，含约定快照与 `responseDeadlineAt`） |
| POST | /api/v1/admin/orders/{id}/abnormal-close | 后台 | 异常关单 `{reason}`（释放占用） |

订单阶段：出售 `PENDING_RESPONSE → AWAITING_HANDOVER → COMPLETED`；租赁 `PENDING_RESPONSE → AWAITING_HANDOVER → RENTING → AWAITING_RETURN → COMPLETED`；另有 `CANCELLED`（拒绝/撤回/超时/取消协商）与 `ABNORMAL_CLOSED`（后台异常关单），见 05。待确认期间商品保持 AVAILABLE（不占用），双方确认同一修订后占用。

### 3.5.1 交易约定（05 §3.1，商品会话内买卖任一方发起）

| 方法 | 路径 | 权限 | 说明 |
|---|---|---|---|
| POST | /api/v1/conversations/{id}/agreements | 登录 | ITEM 会话参与者（物主或买方）发送约定；DEMAND 会话仅联系人物主可发起且必须带 `itemId`（自己的在租商品、仅 RENTAL）：`{orderType: SALE\|RENTAL, itemId?, finalPriceCents?, baseRentCents?, depositCents?, rentDays?, startDate?, meetingPlaceId?, meetingPlaceText?≤40, meetingTime, returnMeetingPlaceId?, returnMeetingPlaceText?≤40, returnMeetingTime?, agreementNote?, sourceDemandId?, idempotencyKey}`（地点平台 id 与自定义文本二选一，id 优先；归还地点缺省同面交点） → 约定记录（含 `terms`、`itemId`/`itemTitle`、`initiatorId`/`initiatedBy`、`allowedActions`）；已有待确认约定 → `AGREEMENT_EXISTS`；未认证 → `VERIFICATION_REQUIRED`；处罚限制 → `SANCTION_BLOCKED` |
| PATCH | /api/v1/conversations/{id}/agreements/{agreementId} | 登录 | 参与者修改协商字段：`{revision, finalPriceCents?, baseRentCents?, depositCents?, rentDays?, startDate?, meetingPlaceId?, meetingPlaceText?≤40, meetingTime, returnMeetingPlaceId?, returnMeetingPlaceText?≤40, returnMeetingTime?, agreementNote?}`；修订号过期 → `QUOTE_CHANGED`；成功后 revision+1、清空双方确认并记录修改方确认 |
| GET | /api/v1/conversations/{id}/agreements | 登录 | 约定记录（标准分页）`records` + `currentPending`（当前待双方确认的约定，含 `allowedActions`：发起方 withdraw/edit，对方 confirm/reject/edit） |
| GET | /api/v1/admin/conversations/{id}/agreements | 后台 | 会话交易约定记录查询（全量状态） |

约定即订单（发送时创建 `PENDING_RESPONSE` 订单，`owner_id` 恒为物主、`buyer_id` 恒为会话另一方、`initiator_id` 记录发起方，`responseDeadlineAt` = min(当前+响应超时配置, 面交时间)）。求租沟通会话（DEMAND）的订单 `source_conversation_id` 指向该会话，商品由发送请求的 `itemId` 落单；同一需求同一联系人的沟通、约定、订单只用一个会话。约定后的订单动作复用 §3.5：双方 `accept {revision}`（发起方发送/修改时已自动确认，通常由对方确认后锁定并占用商品）/ 非发起方 `reject {reason}` / 发起方 `withdraw`。

### 3.6 会话与通知（04）

| 方法 | 路径 | 权限 | 说明 |
|---|---|---|---|
| GET | /api/v1/conversations | 登录 | 我的会话列表（按最近消息排序，含未读数） |
| GET | /api/v1/conversations/unread-count | 登录 | 全局未读 `{count, conversationCount}`（角标轮询，非各会话之和的重复统计；口径：对方发送 + VISIBLE + 超过已读游标） |
| POST | /api/v1/conversations | 登录 | 获取或创建会话（幂等）`{kind: ITEM\|ORDER\|DEMAND, itemId?, orderId?, sourceDemandId?}`：ITEM 按“商品+两人”去重；DEMAND 仅求租发布者从匹配创建（需 itemId + sourceDemandId，itemId 为优先商品，按“需求+两人”去重）；ORDER 为历史兼容 |
| GET | /api/v1/conversations/{id} | 登录 | 会话详情（`kind: ITEM\|ORDER\|DEMAND`、`item` 为商品/求租优先商品、来源求租 `sourceDemand{id,title,status,publisherId}`、最近一条、未读数）；非参与者 → 404 |
| GET | /api/v1/conversations/{id}/messages | 登录 | 消息：`beforeId?` 翻历史 / `afterId?` 拉新 / `limit≤50`（缺省最新）；`{messages[], hasMoreOlder}`，HIDDEN 消息省略 text/fileId 并带 `hidden:true` |
| POST | /api/v1/conversations/{id}/messages | 登录 | 发消息 `{text≤2000?, fileId?, clientMsgId}`（text 与 fileId 二选一）→ 201；同 clientMsgId 重发 → 200 原消息 |
| POST | /api/v1/conversations/{id}/read | 登录 | 已读 `{messageId}` → 204 |
| GET | /api/v1/notifications | 登录 | 通知列表（类型/已读筛选） |
| POST | /api/v1/notifications/{id}/read | 登录 | 标记已读 → 204 |
| POST | /api/v1/notifications/read-all | 登录 | 全部已读 → 204 |
| GET | /api/v1/notifications/unread-count | 登录 | 未读数（角标轮询） |
| GET | /api/v1/admin/conversations | 后台 | 会话列表（类型/参与者筛选） |
| GET | /api/v1/admin/conversations/{id} | 后台 | 会话详情（双方/关联对象/最近一条） |
| GET | /api/v1/admin/conversations/{id}/messages | 后台 | 全量消息（含 HIDDEN 原文，`beforeId` 游标翻页） |
| POST | /api/v1/admin/messages/{id}/hide | 后台 | 隐藏消息（参与者不可再读原文/原图） |
| POST | /api/v1/admin/messages/{id}/show | 后台 | 恢复消息 |

### 3.7 治理：举报/处罚/申诉（06）

| 方法 | 路径 | 权限 | 说明 |
|---|---|---|---|
| POST | /api/v1/cases | 登录 | 举报/纠纷 `{kind: REPORT\|DISPUTE, targetType: ITEM\|ORDER\|MESSAGE\|USER, targetId, reasonType, description?, evidenceFileIds[]}` → 201 |
| GET | /api/v1/cases/mine | 登录 | 我的案件：`tab?`（发起/被举报） |
| GET | /api/v1/cases/{id} | 登录 | 案件详情（参与方） |
| GET | /api/v1/sanctions/me | 登录 | 我的处罚 `{active[], recent[]}`（发布/发送约定前查禁言禁发） |
| POST | /api/v1/sanctions/{id}/appeals | 登录 | 申诉 `{reason}`（72h 窗口，超窗 `APPEAL_WINDOW_CLOSED`）→ 201 |
| GET | /api/v1/admin/cases | 后台 | 案件列表（状态/类型筛选） |
| GET | /api/v1/admin/cases/{id} | 后台 | 案件详情（含证据与时间线） |
| POST | /api/v1/admin/cases/{id}/process | 后台 | 处理 `{status: PROCESSING\|RESOLVED\|DISMISSED, result?}`（结案必填 result 说明） |
| POST | /api/v1/admin/cases/{id}/sanction | 后台 | 依能力矩阵给出处罚 `{sanctionType, days?, note?}` |
| GET | /api/v1/admin/sanctions | 后台 | 处罚列表（生效/历史） |
| POST | /api/v1/admin/sanctions/{id}/lift | 后台 | 提前解除 `{reason}` |
| GET | /api/v1/admin/appeals | 后台 | 申诉列表 |
| POST | /api/v1/admin/appeals/{id}/review | 后台 | 复核 `{result: UPHOLDED\|REDUCED\|REVERSED, note?, reduced?}` |

### 3.8 服务台账（07，全部后台）

| 方法 | 路径 | 说明 |
|---|---|---|
| GET | /api/v1/admin/ledger/funds | 线下款项台账：`from, to`（必填）+ `fundType?` / `orderNo?` / `settlement?` / `confirmed?` |
| GET | /api/v1/admin/ledger/service | 服务收支台账：`from, to` + `direction?` |
| POST | /api/v1/admin/ledger/service | 录入成本 `{itemName 1~64, amountCents>0, orderId?, providerId, payeeId, evidenceFileId?, note?}`（只允许 EXPENSE，凭证或说明至少其一）→ 201 |
| GET | /api/v1/admin/ledger/export?type=FUNDS\|SERVICE\|ORDERS&from=&to= | CSV 导出（金额分列、脱敏、演示账号标记） |

### 3.9 评价与统计（09）

| 方法 | 路径 | 权限 | 说明 |
|---|---|---|---|
| POST | /api/v1/orders/{id}/reviews | 登录 | 订单评价 `{score 1~5, content≤200?}`（COMPLETED 订单，每人每单一次）→ 201 |
| GET | /api/v1/orders/{id}/reviews | 登录 | 订单评价列表（参与者与后台） |
| GET | /api/v1/users/{id} | 登录 | 用户公开资料 `{id,nickname,avatarFileId,verified,createdAt}`（公开主页/评价页头部） |
| GET | /api/v1/users/{id}/items?page&size | 登录 | 公开主页：该用户 APPROVED + AVAILABLE 的在售/在租商品 |
| GET | /api/v1/users/{id}/demands?page&size | 登录 | 公开主页：该用户 ACTIVE 且未过期的求租 |
| GET | /api/v1/users/{id}/reviews | 登录 | 用户公开评价页（聚合其被评价，剔除隐藏） |
| GET | /api/v1/admin/reviews | 后台 | 评价列表（含隐藏筛选） |
| POST | /api/v1/admin/reviews/{id}/hide | 后台 | 隐藏评价 |
| POST | /api/v1/admin/reviews/{id}/show | 后台 | 恢复评价 |
| GET | /api/v1/admin/overview | 后台 | 首页待办快照（待审商品/认证/纠纷/超时订单等计数） |
| GET | /api/v1/admin/reports/funnel?from=&to= | 后台 | 转化漏斗（发布→审核→成交，同一发布批次） |
| GET | /api/v1/admin/reports/summary?from=&to=&includeDemo= | 后台 | 汇总统计（默认剔除演示账号） |
| GET | /api/v1/admin/reports/item-lifecycle?itemId= | 后台 | 单件资产周转（收益归属物主） |

### 3.10 平台：面交点/公告/审计（01）

| 方法 | 路径 | 权限 | 说明 |
|---|---|---|---|
| GET | /api/v1/meeting-places | 登录 | 有效面交点列表（发送/修改约定选择） |
| GET | /api/v1/notices/current | 登录 | 当前生效公告（首页横幅） |
| GET | /api/v1/admin/meeting-places | 后台 | 面交点列表（含停用，响应含 `createdAt`） |
| POST | /api/v1/admin/meeting-places | 后台 | 新增 `{name 1~64, area?≤128, note?≤255}` |
| PUT | /api/v1/admin/meeting-places/{id} | 后台 | 编辑 |
| PUT | /api/v1/admin/meeting-places/{id}/active | 后台 | 启用/停用 `{active}` |
| GET | /api/v1/admin/notices | 后台 | 公告列表 |
| POST | /api/v1/admin/notices | 后台 | 发布公告 `{title≤128, content}`（发布即当前生效版本） |
| GET | /api/v1/admin/audit-logs | 后台 | 后台操作审计日志（操作人/动作/对象/时间筛选） |

### 3.11 AI 任务（10）

统一入口 + 轮询。AI 只给建议，不改变业务状态；结果保存于任务记录。

| 方法 | 路径 | 权限 | 说明 |
|---|---|---|---|
| POST | /api/v1/ai/tasks | 登录 | 创建 `{flowType, input}` → 202 `{taskId, status: PENDING}` |
| GET | /api/v1/ai/tasks/{id} | 登录 | 任务详情（仅发起人）：`{taskId, flowType, status, output?, error?, durationMs?, createdAt, finishedAt}`；终态 SUCCEEDED / FAILED |
| GET | /api/v1/admin/ai/tasks | 后台 | 任务监控：`flowType?` / `status?` / `from?` / `to?` |

`flowType` 与 `input`（细则见 10 各节）：

| flowType | input | 成功时 output |
|---|---|---|
| PUBLISH_ASSIST | `{imageFileIds[≤3]?, categoryHint?, supplement≤500?}` | `{title, description, categoryCode, conditionGrade, conditionClues[], unknownFields[], questions[]}` |
| DUAL_PRICING | `{itemId? 或 categoryId?}`（二选一；itemId 须为物主，categoryId 模式可附 `attrs?` / `conditionGrade?` / `title?` 供模型参考） | `{saleRange[min,max], dailyRentRange[min,max], basis, sampleCount, caveats[]}` |
| DEMAND_MATCHING | `{demandId}`（须为自己 ACTIVE 需求） | `{candidates:[{itemId, score 0~100, reason, unmet[]}]}` 按 score 降序 |
| CONTENT_REVIEW | `{targetType: ITEM\|DEMAND\|MESSAGE, targetId}`（须为本人/本会话） | `{riskTypes[], hits:[{content, type}], suggestedAction: PASS\|REVIEW\|HIDE, confidence}` |
| HANDOVER_CHECKLIST | `{itemId, handoverKind: SALE\|RENT_OUT\|RETURN}`（须为物主） | `{extraItems[], shootHints[]}`（叠加到 §3.5 交接模板固定项之上） |

前端交互：创建后按 ~1s 间隔轮询详情直至终态（通常 2~6s）；`FAILED` 按 `error` 展示文案并允许重试（`AI_NOT_CONFIGURED` 表示后台未配置，无需重试）；同一流程当日次数受 `ai-per-day` 限制（默认 0=不限；启用正值时超限 `AI_TASK_LIMIT`）。

## 4. 模块设计文档索引

| 文档 | 内容 |
|---|---|
| [00-overview.md](00-overview.md) | 通用约定、错误码、分页、限流、认证 |
| [01-infrastructure.md](01-infrastructure.md) | 文件、面交点、公告、审计、健康检查 |
| [02-account.md](02-account.md) | 账号、JWT、校园认证、后台用户管理 |
| [03-catalog.md](03-catalog.md) | 品类 schema、商品全生命周期 |
| [04-messaging.md](04-messaging.md) | 会话消息、通知 |
| [05-trade.md](05-trade.md) | 订单/占用/交接/款项全链路 |
| [06-governance.md](06-governance.md) | 举报纠纷、能力矩阵、处罚、申诉 |
| [07-ledger.md](07-ledger.md) | 服务台账与导出 |
| [08-demand.md](08-demand.md) | 求租需求与匹配 |
| [09-reporting.md](09-reporting.md) | 评价与运营统计 |
| [10-ai.md](10-ai.md) | AI 任务体系与五类流程 |
