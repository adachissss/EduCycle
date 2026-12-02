# EduCycle 云端部署

部署脚本面向由 EduCycle 管理的 Ubuntu 主机。Nginx 托管学生端 `/` 和管理端 `/admin/`，将 `/api/` 转发给 systemd 管理的 Spring Boot 应用。

| 组件 | 位置 |
|---|---|
| 后端 `educycle-backend.service` | `127.0.0.1:8080` |
| MySQL 8.4 `educycle-mysql` | `127.0.0.1:3306`，数据在 `/srv/educycle/data/mysql` |
| Redis 8.4 `educycle-redis` | 默认 `127.0.0.1:6380`，口令与端口写入 `/etc/educycle/runtime.env` |
| 附件 | `/srv/educycle/data/files` |

## 配置与启动

在服务器上执行仓库中的脚本。

```bash
sudo bash deploy/server/install-runtime.sh
sudo bash deploy/server/configure-security.sh
sudo bash deploy/server/setup-storage.sh
```

`setup-storage.sh` 创建运行账号、目录和私有环境文件，启动 MySQL 与 Redis，并启用 EduCycle 的 Nginx 站点。数据库和 Redis 口令、JWT 密钥与初始管理员口令由脚本生成。模型密钥使用 `runtime.env` 中的 `AI_API_KEY`。Redis 内存上限为 128 MiB，采用 `allkeys-lru`，关闭 RDB 与 AOF。

上传构建产物后执行 `sudo bash deploy/server/activate-app.sh`。脚本检查后端健康状态后重载 Nginx。

| 构建命令 | 产物目标 |
|---|---|
| 在 `backend/` 执行 `./gradlew bootJar` | `/srv/educycle/app/educycle-backend-0.1.0.jar` |
| 在 `frontend/` 执行 `corepack pnpm build` | 学生端 `dist` 到 `/srv/educycle/www/`，管理端 `dist` 到 `/srv/educycle/www/admin/` |

[HTTPS 脚本](configure-https.sh) 根据现有域名配置检查 DNS、申请证书并重载 Nginx。证书续期由 `certbot.timer` 管理。

## 更新与检查

`sudo bash deploy/server/update-artifacts.sh <产物目录>` 接收包含 `app/` 和 `www/` 的目录。脚本将 MySQL 转储和应用产物保存在 `/srv/educycle/backups/`，更新失败时恢复应用产物。

```bash
sudo docker compose --env-file /etc/educycle/runtime.env -f /etc/educycle/compose.yml ps
sudo journalctl -u educycle-backend -n 50 --no-pager
curl -fsS http://127.0.0.1:8080/actuator/health
```

共享消息限流使用 `MESSAGE_RATE_LIMIT_STORE=redis`，各后端实例连接同一个 Redis，并使用同一条消息速率配置。复现步骤见[后端说明](../../doc/backend/00-overview.md#8-复现跨实例消息限流)。
