# EduCycle 项目概览

EduCycle 是一个校园闲置物品租售系统，也是面向 Java 后端岗位的面试项目。学生发布闲置物品或求租需求，在会话中协商并完成线下面交。管理端负责校园认证、内容审核、纠纷处理和运营统计。

## 当前架构

```mermaid
flowchart LR
    Student["学生端 React SPA"] --> App["Spring Boot 模块化单体"]
    Admin["管理端 React SPA"] --> App
    App --> MySQL[("MySQL 8.4")]
    App --> Files["附件目录"]
    App -. 可选共享限流 .-> Redis[("Redis 8.4")]
    App --> AI["DeepSeek API"]
```

- 两个前端使用 React、TypeScript 和 Vite。同一 Spring Boot 应用提供 REST API，按账号、商品、会话、交易、治理等业务划分模块。
- MySQL 持久化账号、商品、消息、订单和 AI 任务。双方在会话中确认同一版约定后，交易模块使用数据库事务和唯一约束建立商品占用。交接结果和线下结算声明随订单记录。
- Redis 可作为聊天消息的共享令牌桶。单实例开发默认使用内存桶，多实例对照可切换为 Redis。消息正文仍写入 MySQL。
- 发布辅助、估价、求租匹配、交接检查和内容审核以异步 AI 任务运行，模型结果由用户或审核员确认。

## 本地运行

准备 JDK 21、Node.js、pnpm 和 Docker Compose。首次启动前在 `frontend/` 下执行 `pnpm install --frozen-lockfile`。

```bash
./deploy/start.sh
./deploy/start.sh status
```

| 服务 | 本地地址 |
|---|---|
| 学生端 | `http://localhost:5183/` |
| 管理端 | `http://localhost:5184/admin/` |
| 后端健康检查 | `http://localhost:8080/actuator/health` |
| MySQL | `127.0.0.1:3306` |
| Redis | `127.0.0.1:6379` |

`stop` 停止两个前端和后端，`stop-all` 也停止 MySQL 和 Redis。日志在 `deploy/logs/`。同一 Wi-Fi 下，可用 `ip -4 -o addr show` 找到本机 Wi-Fi IP，替换前端地址中的 `localhost`。

## 文档入口

- [后端模块和消息限流复现](backend/00-overview.md)
- [前端模块](frontend/00-overview.md)
- [API 契约和接口清单](api.md)
- [用户反馈与工单](support-tickets.md)
- [JMeter 压测与结果对比](../deploy/perf/README.md)
- [云端部署](../deploy/server/README.md)
