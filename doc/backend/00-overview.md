# 校循环 AI 后端 · 00 通用设计

本文是后端实现的公共基线：技术栈、工程结构、API 与数据库约定、认证与安全、配置与部署、实现顺序。各业务模块的表、接口和规则在同目录模块文档中，一个模块一份文档，按文档顺序实现。

依据：[主方案](../requirements-architecture.md)、[项目规范](../../AGENTS.md)。业务规则（状态流转、款项、治理）以主方案为准；本文与模块文档是后端实现基线。

文档索引（每份结构：数据表 DDL → 接口 → 核心逻辑 → 验收点；按文档单位实现并提交）：

| 文档 | 模块 | 阶段 |
|---|---|---|
| [00-overview](00-overview.md) | 公共：技术栈、约定、认证、部署 | — |
| [01-infrastructure](01-infrastructure.md) | 文件、审计、平台配置、公共组件、定时任务 | A |
| [02-account](02-account.md) | 账号、登录、校园认证 | A |
| [03-catalog](03-catalog.md) | 品类、商品 | B |
| [04-messaging](04-messaging.md) | 会话、消息、通知 | B |
| [05-trade](05-trade.md) | 订单、占用、变更、交接、款项 | C/D |
| [06-governance](06-governance.md) | 举报、纠纷、处罚、申诉 | E |
| [07-ledger](07-ledger.md) | 服务台账、导出 | E |
| [08-demand](08-demand.md) | 求租、匹配 | F |
| [09-reporting](09-reporting.md) | 评价、运营统计 | F |
| [10-ai](10-ai.md) | AI 五类流程 | G |

## 1. 后端定位

- 纯 REST API 服务，与学生端 H5、管理端 Web 两个前端完全分离；不渲染页面，不引入模板引擎。
- 一个 Gradle 工程、一个应用进程、一个数据库；业务按职责分为 10 个模块（见 §3）。
- 单实例部署（2 核 4 GB 级主机可起步）；状态全部在 PostgreSQL，内存限流等仅为辅助，丢失不影响正确性。

## 2. 技术栈（锁定）

| 层 | 选择 | 版本 | 说明 |
|---|---|---|---|
| 运行时 | JDK（Temurin 或同等） | 21 LTS | |
| 框架 | Spring Boot | 4.1.1（锁定 4.1.x 官方补丁） | starter-web / data-jpa / security / validation / actuator |
| 构建 | Gradle + Gradle Wrapper | 9.3.x | gradlew 锁定构建环境 |
| Web | Spring MVC + Bean Validation | Boot 管理 | 常规 REST + 显式输入校验 |
| 安全 | Spring Security + jjwt | Security 随 Boot；jjwt 0.13.x | JWT access + refresh |
| 数据访问 | Spring Data JPA | Boot 管理 | 复杂统计用显式 SQL（@Query / native） |
| 数据库 | PostgreSQL | 18（镜像 `postgres:18`） | JDBC 驱动 42.7.x |
| 建库脚本 | Spring SQL init | 内置 | db/schema.sql + db/data.sql 随 Git 管理，无版本化迁移 |
| 模型客户端 | RestClient | Boot 内置 | 对接 DeepSeek OpenAI 兼容 Chat Completions，默认模型 `deepseek-flash` |
| 定时任务 | Spring @Scheduled | 内置 | 任务清单见 [01](01-infrastructure.md) |
| 序列化 | Jackson | 内置 | ID 字符串化、时间 ISO |
| 日志 | SLF4J + Logback | 内置 | traceId 入 MDC |
| 工具 | Lombok | 最新 | 减少样板代码 |
| 测试 | JUnit 5 + Testcontainers（PostgreSQL） | Boot 管理 | 少量核心规则用例 |
| 部署 | Docker 多阶段 + Compose + Nginx | | 见 §7 |

不引入：Redis、消息队列、Elasticsearch、向量数据库、API 网关、微服务组件。基础搜索用数据库条件查询（ILIKE）；数据量确有需要再评估 pg_trgm 索引。

版本纪律：首个代码提交时锁定 Spring Boot 补丁版本、PostgreSQL 镜像与全部依赖版本（Gradle 构建文件、compose 文件），不跟随每日更新。

## 3. 工程结构

```text
EduCycle/
├── AGENTS.md
├── doc/
│   ├── project.md
│   ├── requirements-architecture.md
│   └── backend/                       # 本目录：00 通用 + 模块文档
├── backend/
│   ├── settings.gradle.kts, build.gradle.kts
│   ├── gradlew, gradlew.bat, gradle/
│   ├── Dockerfile
│   └── src/
│       ├── main/java/com/educycle/
│       │   ├── EduCycleApplication.java
│       │   ├── infrastructure/        # 文件、审计、平台配置、公共组件、定时任务
│       │   ├── account/               # 账号、登录、认证、后台账号
│       │   ├── catalog/               # 品类、商品
│       │   ├── messaging/             # 会话、消息、通知
│       │   ├── trade/                 # 订单、占用、变更、交接、款项
│       │   ├── governance/            # 举报、纠纷、处罚、申诉
│       │   ├── ledger/                # 服务台账、导出
│       │   ├── demand/                # 求租、匹配
│       │   ├── reporting/             # 评价、运营统计
│       │   └── ai/                    # 五类流程、模型适配、任务
│       ├── main/resources/
│       │   ├── application.yml
│       │   ├── db/                    # schema.sql 建库脚本 + data.sql 种子数据
│       │   └── ai/prompts/            # 每流程一个提示词模板
│       └── test/java/com/educycle/
├── frontend/                          # 前端另行设计，不在本系列文档范围
└── deploy/                            # compose、nginx 配置示例
```

业务模块内部统一为 `controller / service / repository / domain / dto` 五层分包，不建多层同义对象。

编码约定：

- 接口使用请求/响应 DTO，JPA 实体不直接序列化。
- 事务在 service 层：写方法 `@Transactional`，只读方法 `@Transactional(readOnly=true)`；controller、repository 不开事务。
- 锁顺序统一：先订单行、后商品行，避免互相等待（详见 [05 §4.1](05-trade.md)）。
- 金额以分（bigint 整数）存储与传输，前端换算为元展示。
- 时间：库内 `timestamptz` 存 UTC；JSON 为 ISO-8601 UTC；计费日期为 `date`，按 `Asia/Shanghai` 计算。
- ID 为 `bigint`，JSON 中统一序列化为字符串（字段标注 `@JsonSerialize(using = ToStringSerializer.class)`），避免 JS 精度丢失。
- 业务异常抛 `BizException(ErrorCode, message)`；全局异常处理在 infrastructure 统一完成。

## 4. API 通用约定

- 基础路径 `/api/v1`；管理端 `/api/v1/admin`；JSON UTF-8。
- 认证头 `Authorization: Bearer <access token>`；未认证或过期返回 401。
- 成功直接返回资源体，不使用统一包装；列表返回 `{items, page, size, total}`。
- 错误响应：

```json
{ "code": "ITEM_OCCUPIED", "message": "该物品已被预约或租出，请选择其他时间或商品", "traceId": "9f2c1a" }
```

- 分页：`page` 从 0 起，`size` 默认 20、最大 100；越界值在绑定层钳制（`size≤0`→默认、`size>100`→100、`page<0`→0），另以 `@Valid` 校验兜底；聊天使用双向消息 ID 游标（`beforeId` 查更早、`afterId` 查更新，见 [04 §2.1](04-messaging.md)）。
- 幂等：`POST /orders` 携带 `idempotencyKey`，发消息携带 `clientMsgId`；同一 key 对应不同内容返回 `DUPLICATE_CLIENT_KEY`。
- 时间格式：`2026-10-20T01:02:03Z`（带时区时间）、`2026-10-20`（日期）。
- 订单/商品详情包含 `allowedActions`（当前可执行动作名数组）；前端据此显示操作，提交时后端仍重新鉴权与校验。
- 管理端与学生端响应使用独立字段结构；认证材料、内部处置意见等敏感字段不出现在学生端。

### 错误码

| code | HTTP | 含义 |
|---|---|---|
| VALIDATION_ERROR | 400 | 参数校验失败 |
| UNAUTHENTICATED | 401 | 未登录或令牌无效 |
| REFRESH_TOKEN_INVALID | 401 | refresh 令牌无效、过期或重复使用 |
| FORBIDDEN | 403 | 已登录但对对象/动作无权限 |
| VERIFICATION_REQUIRED | 403 | 需要校园认证通过（未认证不能交易） |
| SANCTION_BLOCKED | 403 | 受处罚限制（如禁新单） |
| NOT_FOUND | 404 | 对象不存在或当前用户不可见 |
| CONFLICT | 409 | 通用状态冲突 |
| DUPLICATE_CLIENT_KEY | 409 | 同一幂等键对应不同内容 |
| USERNAME_TAKEN | 409 | 用户名已被占用 |
| ITEM_OCCUPIED | 409 | 商品存在有效订单 |
| ITEM_NOT_AVAILABLE | 409 | 商品已下架/已售出/品类方式未启用 |
| RENTAL_NEGOTIATION_REQUIRED | 409 | 租赁须经会话租赁约定，直接试算/下单被拒 |
| AGREEMENT_EXISTS | 409 | 该会话已有待确认租赁约定 |
| ORDER_STATE_CONFLICT | 409 | 当前订单阶段不允许该动作 |
| ORDER_RESPONSE_EXPIRED | 409 | 物主响应已超时，订单自动取消 |
| PENDING_ORDER_LIMIT | 409 | 待响应订单达到上限 |
| QUOTE_CHANGED | 409 | 商品条件在试算后变化，需重新确认 |
| HANDOVER_STAGE_MISMATCH | 409 | 交接单类型与当前订单阶段不匹配 |
| HANDOVER_REVISION_CHANGED | 409 | 内容已修订，需按新版重新确认 |
| FUND_STATE_CONFLICT | 409 | 款项声明/确认状态冲突 |
| FUND_SETTLEMENT_IMBALANCED | 409 | 押金退还+抵扣 ≠ 实收押金 |
| APPEAL_WINDOW_CLOSED | 409 | 不在 72 小时申诉窗口内 |
| DEMAND_NOT_ACTIVE | 409 | 求租需求不处于有效状态 |
| CAPTCHA_REQUIRED | 409 | 需验证码 |
| CAPTCHA_INVALID | 409 | 验证码错误或场景/用户不符 |
| CAPTCHA_EXPIRED | 409 | 验证码过期或已被消费 |
| RATE_LIMITED | 429 | 请求过于频繁（响应带 `Retry-After`） |
| AI_TASK_LIMIT | 429 | AI 当日次数用尽 |
| INTERNAL_ERROR | 500 | 服务端异常（traceId 定位） |

模块特有错误码（如 AI 任务失败）在模块文档中定义，格式相同。`details` 为可选结构化字段（如登录第 3 次失败的 `{captchaRequired: true}`），缺省不输出。

## 5. 认证、授权与安全

### 5.1 登录与令牌

- 注册/登录使用账号+密码；密码 Argon2 编码存储，不明文、不在任何响应中出现。
- access token：JWT（HS256，密钥 ≥ 32 字节、环境变量注入），TTL 2 小时，claims 为 `{sub: userId, username, role}`；无状态校验。
- refresh token：256 位随机不透明字符串，TTL 30 天，`refresh_token` 表存 SHA-256 哈希。每次刷新轮换（旧令牌吊销）；最近 60s 内被轮换的令牌允许再次轮换（多标签页宽限，见 [02 §2.1](02-account.md)），宽限期外已吊销令牌被再次使用 → 吊销该用户全部 refresh 令牌；登出一律全撤。
- 修改/重置密码、账号停用（DISABLED）时立即吊销该用户全部 refresh 令牌。
- 每次请求：过滤器校验签名与有效期 → 按主键加载用户（DISABLED 拒绝）→ SecurityContext 保存 userId / role / authStatus。按主键查询一次，单校规模无性能问题。

### 5.2 角色与权限

| 角色 | 来源 | 范围 |
|---|---|---|
| STUDENT | 自助注册 | 学生端业务；交易能力取决于 authStatus 与处罚 |
| REVIEWER | 管理员创建 | 后台审核与处理职责（认证/商品/求租/案件/申诉） |
| ADMIN | 管理员创建（首个内置） | 全部后台，含后台账号管理 |

- 注册接口不接收角色字段；后台账号只能由 ADMIN 创建。
- 学生业务权限不靠角色表达：service 校验 `authStatus = VERIFIED`、`accountStatus` 与生效处罚（如禁新单、禁发布）。
- 后台账号的创建、改角色、敏感材料查看与导出均记 `audit_log`。

### 5.3 限流（内存令牌桶，单实例，`educycle.rate-limit`）

各场景规则总开关 `enabled`（默认 true，false 时跳过全部频率限制与 AI 日次数限制）；`0` = 不限次数。默认值为宽松配置：登录/注册/认证/订单/案件/求租/AI 均为 0（不限），仅消息发送每用户 300 条/分钟独立令牌桶。浏览、搜索、详情、消息轮询、未读统计与已读上报不设应用频率限制。

| 场景 | 默认 | 键 |
|---|---|---|
| 登录 | 0（不限） | 账号 + 客户端 |
| 注册 | 0（不限） | 账号 + 客户端 |
| 认证提交 | 0（不限） | 用户 |
| 消息发送 | 300 条/分钟 | 用户 |
| 订单创建（出售 + 租赁约定提交） | 0（不限） | 用户 |
| 案件/求租提交 | 0（不限） | 用户 |
| AI 任务 | 0（不限，跳过次数比较） | 用户 + 流程类型（日界统计） |

启用正值登录阈值时按“账号 + 可信客户端”隔离失败计数，成功登录不消耗他人额度，不使用共享出口/代理 IP 小容量桶。同幂等键重试不重复扣次数。触发限流返回 429 + `Retry-After`。图形验证码为独立开关（`educycle.captcha`），关闭限流不关闭验证码（见 [02 §2.1](02-account.md)）。

另：每人最多 3 笔待响应订单，属业务规则，创建订单时校验（见 [05](05-trade.md)）。

### 5.4 CORS 与其他

- 开发环境放行学生端/管理端本地端口的 `localhost` 与 `127.0.0.1` 两种访问形式（5173/5174）；生产同域经 Nginx，无跨域。
- Bearer 认证，无 CSRF 问题。
- 敏感数据：日志不打明文密码、模型密钥、整段聊天；认证材料、交接凭证、聊天图片经鉴权文件接口读取；敏感材料查看/导出记审计。
- 上传文件按魔数校验真实类型，不信任扩展名；安全文件名生成，不接受客户端传入路径。

## 6. 数据库约定

- 单库 `educycle`；PostgreSQL 18。
- 主键 `bigint generated always as identity`；外键显式声明；枚举用 `varchar` + `check` 约束，不用 enum 类型（便于演进）。
- 时间 `timestamptz`（UTC）；计费日期 `date`；金额 `bigint` 分并带非负约束。
- JSONB 使用范围限定为：品类属性定义、商品属性、订单快照、交接检查项、变更提议、AI 输入输出。可筛选的核心字段（状态、金额、参与人、时间）全部独立建列并加约束。
- 索引按查询条件建立（各模块文档给出对应索引），不为每个字段建索引。
- 业务数据不物理删除；“删除”是状态变更（下架/关闭），保证订单始终能查询成交时的信息。

### 建库脚本

无版本化迁移：全部表结构集中在 `backend/src/main/resources/db/schema.sql`，种子数据在 `db/data.sql`，应用启动时对空库一次性执行（JPA 仅校验）。

| 对应文档 | 表 |
|---|---|
| 01、02 | file_object、file_attachment、audit_log、meeting_place、notice、app_user、refresh_token、account_recovery、campus_verification |
| 03、04 | category（含首批三品类种子）、item、conversation、chat_message、conversation_read、notification |
| 05 | trade_order、item_occupancy、order_event、order_change、handover_record、handover_confirmation、fund_record、fund_confirmation |
| 06 | case_record、sanction、appeal |
| 07 | service_ledger |
| 08 | rental_demand |
| 09 | review、ai_task（统计读取，10 模块写入） |

结构变化直接修改 `schema.sql`/`data.sql` 并重建数据库（测试环境为每次新容器，天然满足）。

## 7. 配置与部署

### 7.1 application.yml 关键项

| 键 | 默认 | 说明 |
|---|---|---|
| server.port | 8080 | |
| spring.datasource.* | 环境变量 DB_URL / DB_USER / DB_PASSWORD | |
| educycle.school-name | 校循环演示学校 | 写入用户与认证记录 |
| educycle.jwt.secret / access-ttl / refresh-ttl | 环境变量 / 2h / 30d | |
| educycle.trade.response-timeout | 30m | 物主响应窗口 |
| educycle.trade.max-pending-orders | 3 | 每人待响应上限 |
| educycle.trade.appeal-window | 72h | 申诉窗口 |
| educycle.trade.review-sla | 48h | 后台复核目标（仅展示与提醒，不自动裁定） |
| educycle.file.dir | /data/educycle/files | 持久化目录 |
| educycle.file.item-image-max / item-image-count | 5MB / 9 | 商品图片 |
| educycle.file.video-max | 50MB | 交接短视频 |
| educycle.ai.base-url | `https://api.deepseek.com`（可由 `AI_BASE_URL` 覆盖） | DeepSeek API 基址；后端固定请求 `/chat/completions` |
| educycle.ai.api-key | 环境变量 `AI_API_KEY` | DeepSeek Bearer 密钥，不提交到 Git |
| educycle.ai.model | `deepseek-flash`（可由 `AI_MODEL` 覆盖） | DeepSeek API 模型名 |
| educycle.ai.timeout / max-concurrent / queue | 30s / 4 / 16 | 模型调用保护 |
| educycle.platform.service-uid | （运营账号建立后设置） | 平台服务费默认收款人 |
| management.endpoints.web.exposure.include | health,info | 仅健康检查 |

环境变量注入：`DB_URL`、`DB_USER`、`DB_PASSWORD`、`JWT_SECRET`、`AI_BASE_URL`、`AI_API_KEY`、`AI_MODEL`、`EDUCYCLE_ADMIN_INITIAL_PASSWORD`；仓库只提交示例配置，不提交实际密钥。

### 7.2 拓扑

- 开发：docker compose 只起 `postgres:18`；后端本地 `./gradlew bootRun`。
- 生产：Nginx（托管两个前端静态构建 + `/api/` 反代 + HTTPS 终止）→ 后端（单容器）→ PostgreSQL（数据卷）+ 文件卷。
- Nginx 路径：`/` 学生端、`/admin/` 管理端、`/api/` 后端；两个 SPA 各自回退入口页，API 的 404 不回退成网页。
- Dockerfile：多阶段，Gradle 构建 → JRE 21 精简镜像，非 root 运行。
- 健康检查 `GET /actuator/health` 供容器探针；数据库与附件目录同一批次备份，交付时做一次恢复走查。

## 8. 实现顺序（文档 ↔ 阶段）

| 阶段 | 文档 | 后端要点 | 验收（见主方案 §19/§20） |
|---|---|---|---|
| A 基础与身份 | 00 公共 + 01 + 02 | 工程骨架、登录/注册/JWT、认证提交与审核、私有文件、后台账号 | 两个学生账号能登录并认证；后台按角色查看材料 |
| B 商品与沟通 | 03 + 04 | 三品类、商品发布/审核/搜索/详情、会话/消息/图片/补读 | 可发布，另一账号能搜索并咨询；未认证不能交易 |
| C 出售闭环 | 05（出售部分） | 试算/创建/占用/接受/拒绝/撤回/超时、出售交接、款项、取消、异常关闭 | 一笔订单走到完成；并发下单只成功一个 |
| D 租赁闭环 | 05（租赁部分） | 租期/押金/服务费、租出交接、归还预约、归还验收、结清条件 | 一件物品完成租赁全周期；归还后可再出租；租出中不能出售 |
| E 治理与台账 | 06 + 07 | 举报/纠纷、L1–L4、申诉 72h、款项异议、服务台账、CSV 导出 | 异常订单可追踪；受限用户仍能归还与申诉；台账金额分开 |
| F 求租与评价 | 08 + 09 | 求租 CRUD/审核/过期、规则匹配、评价、统计接口 | 候选推荐真实可查；评价限制正确 |
| G AI 工作流 | 10 | 模型适配、五类流程、提示词配置、任务队列、降级 | 五类流程可演示；模型关闭核心业务完整 |
| H 联调交付 | 全部 | 示例数据脚本、运行说明、配置核对、全流程走查 | 按说明可部署与演示；演示数据明确标注 |

Git 纪律：按文档（模块）为单位分阶段提交，禁止一次性全量提交。

## 9. 待确认业务参数（后端默认值）

| 事项 | 后端默认 | 确认者 |
|---|---|---|
| 学校与认证材料 | 单校配置；姓名+学号+证明图片，人工审核 | 项目负责人、审核员 |
| 首批品类与检查项 | 三品类种子（教材/正装/数码配件），见 [03](03-catalog.md) | 产品运营 |
| 物品占用 | 单件单占用 | 产品负责人 |
| 响应与上限 | 30 分钟；每人 3 笔待响应 | 产品运营 |
| 面交点 | 2 个示例点（运营前替换真实点） | 产品运营 |
| 押金/延期/服务费 | 押金物主设置；延期走双方变更；服务费商品明示 | 产品、财务 |
| 服务费收款人 | `platform.service-uid` | 运营、财务 |
| 模型服务 | 一个多模态 API + 密钥 | 项目负责人、AI 负责人 |
| 处罚与申诉 | L1–L4；72h 申诉 / 48h 复核目标 | 运营审核 |
| 数据保留 | 认证材料 180 天、交接凭证 1 年、聊天 1 年（均可配置） | 项目负责人 |
| 部署资源 | 2 核 4 GB 主机 + HTTPS 域名 | 项目负责人 |

## 10. 验证范围

- 后端：编译检查；核心规则单测（计价、结清条件判定、状态流转、押金结算等式）；Testcontainers 在真实 PostgreSQL 走查并发占用与超时竞态。
- 全流程走查：两个学生 + 一个后台账号走通出售、租赁、异常处理。
- 不做 hash 校验流程，不建设复杂生产测试体系。
