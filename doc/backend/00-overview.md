# EduCycle 后端

Spring Boot 4.1、Java 21 和 Gradle Wrapper。应用使用 Spring MVC 提供 REST API，Spring Security 校验身份，MyBatis-Plus 读写 MySQL（单表 CRUD 用 BaseMapper，复杂 SQL 放在 mapper XML 中），Spring Data Redis 通过 Lettuce 连接 Redis。

| 模块 | 职责 |
|---|---|
| [基础设施](01-infrastructure.md) | 文件、审计、平台配置、定时任务 |
| [账号](02-account.md) | 认证、JWT、校园身份、后台用户管理 |
| [商品](03-catalog.md) | 品类、发布、审核、检索 |
| [消息](04-messaging.md) | 会话、消息、通知 |
| [交易](05-trade.md) | 约定、订单、占用、交接、线下结算 |
| [治理](06-governance.md) | 举报、纠纷、处罚、申诉 |
| [台账](07-ledger.md) | 服务费用记录和导出 |
| [求租](08-demand.md) | 需求、匹配 |
| [统计](09-reporting.md) | 评价、运营指标 |
| [AI](10-ai.md) | AI 任务、模型调用和五类流程 |

## 1. 后端定位

单个应用进程承载各业务模块。本地 Compose 启动 MySQL 与 Redis，后端和两个前端在宿主机运行。整体拓扑和启动命令见[项目概览](../requirements-architecture.md)。

## 2. 技术栈

依赖版本见 [Gradle 配置](../../backend/build.gradle.kts)，数据库镜像见 [Compose 配置](../../deploy/docker-compose.yml)。

## 3. 工程结构

- `backend/src/main/java/com/educycle/` 按业务模块组织 Controller、Service、Repository、实体和 DTO。事务边界在 Service。
- `backend/src/main/resources/` 保存运行配置、MySQL 建表和种子数据、Redis Lua 脚本及 AI 提示词。
- `backend/src/test/` 包含单元测试与 Testcontainers 集成测试。

## 4. API 通用约定

接口前缀、序列化、分页和错误码见 [API 契约](../api.md)。请求日志和错误响应使用同一个 `traceId`。交易等业务动作通过响应中的 `allowedActions` 提供给前端，服务端在执行时重新校验权限与状态。

## 5. 认证、授权与限流

### 5.1 令牌

密码用 Argon2 编码保存。访问令牌是 2 小时有效的 JWT，过滤器校验签名和有效期后，根据用户 ID 读取当前账号状态。刷新令牌有效期 30 天，以 SHA-256 摘要存入 MySQL，支持轮换、60 秒多标签页宽限和强制撤销。账号细节见[账号模块](02-account.md)。

### 5.2 角色

| 角色 | 权限 |
|---|---|
| `STUDENT` | 学生端功能，发布和交易能力受校园认证与处罚约束 |
| `REVIEWER` | 后台审核和治理 |
| `ADMIN` | 后台管理和角色配置 |

后台敏感操作记录审计。附件由后端按资源权限提供，上传检查文件用途、大小和实际类型。

### 5.3 限流

`educycle.rate-limit.enabled` 控制接口频率限制，配置值 `0` 表示不限。验证码由 `educycle.captcha` 独立配置。超过令牌桶额度时返回 HTTP `429 RATE_LIMITED`。

聊天发送默认每个用户的桶容量为 300，补充速率为每分钟 300 个令牌。`educycle.rate-limit.message-store` 可设为 `memory`（默认）或 `redis`。Redis 模式下实例用同一用户 ID 找到同一个桶。Lua 脚本使用 Redis 时间补充令牌、检查余额并扣减，距上次扣减满一个补充周期后键过期。其他接口场景使用本地桶，AI 日次数通过任务记录统计。

## 6. 数据库

[db/schema.sql](../../backend/src/main/resources/db/schema.sql) 定义列、外键、约束和索引，[db/data.sql](../../backend/src/main/resources/db/data.sql) 初始化品类和面交点。Spring Boot 启动时执行脚本，Mapper 对应实际表结构；集成测试使用 MySQL 8.4。金额使用整数分，事件时间按 UTC 保存，租期按北京时间的日期计算。固定字段独立建列，变化的商品属性、交易快照和模型输出使用 JSON。

## 7. 运行配置

### 7.1 本地配置

| 配置项 | 用途 |
|---|---|
| `spring.datasource` | MySQL 地址、账号、口令。默认库为 `127.0.0.1:3306/educycle`，会话使用 UTC |
| `spring.data.redis` | Redis 连接，默认 `127.0.0.1:6379`。连接和命令超时均为 1 秒 |
| `educycle.rate-limit.message-store` | 聊天限流存储方式 |
| `educycle.jwt.secret` | JWT 签名密钥 |
| `educycle.file.dir` | 附件目录，默认 `./data/files` |
| `educycle.ai` | 模型调用配置，默认 DeepSeek `deepseek-flash` |

完整默认值见 [application.yml](../../backend/src/main/resources/application.yml)。启动时可以用 `EDUCYCLE_ADMIN_INITIAL_PASSWORD` 初始化空库中的 `admin` 账号。Redis 实例验证用 `docker exec educycle-redis redis-cli ping`，正常返回 `PONG`。应用健康检查 `GET /actuator/health` 同时查询 MySQL 和 Redis。云端配置见[部署说明](../../deploy/server/README.md)。

## 8. 复现跨实例消息限流

Docker 运行后，在仓库根目录执行。

```bash
cd backend
./gradlew test --tests '*SharedMessageRateLimitIntegrationTest'
```

测试用临时 MySQL、Redis 容器和两个随机端口的后端实例。每组均把发送速率设为 1 条/分钟，用同一账号依次向实例 A、B、A 新发三条消息。

| 限流存储 | 第一次 A | 第二次 B | 第三次 A | MySQL 写入 |
|---|---|---|---|---|
| 内存 | 201 | 201 | 429 | 2 条 |
| Redis | 201 | 429 | 429 | 1 条 |

每组实测状态码和行数可在 `backend/build/reports/tests/test/index.html` 的 `SharedMessageRateLimitIntegrationTest` 标准输出中查看。
