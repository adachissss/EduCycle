# EduCycle 云服务器环境

服务器为 `EduCycle`（`43.128.144.39`），系统 Ubuntu 24.04，4 核 CPU、约 8 GB 内存。远程连接使用 `/home/adachi/project/EasyRemote/remote.py` 的 `EduCycle` 配置。

- 学生端：<https://xixixi.site/>
- 管理端：<https://xixixi.site/admin/>
- HTTP 和 `www.xixixi.site` 统一跳转到主域名 HTTPS。

## 运行环境

| 组件 | 配置 |
|---|---|
| Java | OpenJDK 21，包含构建工具 |
| Node.js | 22 LTS，NodeSource 软件源 |
| pnpm | 10.14.0，与前端 packageManager 一致 |
| Docker | 官方稳定软件源，包含 Buildx 与 Compose 插件 |
| PostgreSQL | 18，容器 `educycle-postgres`，自动重启 |
| Nginx | 系统服务，监听 80 |
| Gradle | 使用项目的 wrapper |

后端由 `educycle-backend.service` 管理，Nginx 托管两个前端并代理 `/api/`。后端监听 `127.0.0.1:8080`，数据库监听 `127.0.0.1:5432`。

| 产物 | 路径 |
|---|---|
| 后端可执行 JAR | `/srv/educycle/app/educycle-backend-0.1.0.jar` |
| 学生端静态文件 | `/srv/educycle/www/` |
| 管理端静态文件 | `/srv/educycle/www/admin/` |

后端通过 `./gradlew bootJar` 构建，两个前端通过 `corepack pnpm build` 构建。JAR 包含后端依赖、数据库初始化脚本及应用资源；前端上传各自的 `dist` 产物。应用文件仅允许部署账号和对应服务用户组读取。

## 目录和账号权限

| 路径或账号 | 用途与权限 |
|---|---|
| `adachi` | 部署账号，sudo 需要密码 |
| `educycle` | 无登录 shell 的运行账号，UID 10001，与后端容器一致 |
| `/srv/educycle/app` | 应用目录，`adachi:educycle`，2750 |
| `/srv/educycle/www` | 前端静态文件目录，`adachi:www-data`，2750 |
| `/srv/educycle/data/files` | 附件目录，`educycle:educycle`，2770 |
| `/srv/educycle/data/postgres` | 数据库挂载根目录，容器 UID/GID 999，0700 |
| `/etc/educycle/runtime.env` | 私有环境变量，`root:educycle`，0640 |
| `/etc/educycle/backend.env` | 宿主机后端参数，`root:educycle`，0640 |
| `/etc/educycle/compose.yml` | 数据库 Compose 配置 |
| `/usr/local/lib/educycle-server` | 服务器环境配置脚本 |
| `/etc/nginx/sites-available/educycle` | HTTPS 入口和域名跳转 |
| `/etc/nginx/snippets/educycle-app.conf` | 两个 SPA 的路由回退与 API 代理 |

数据库管理口令、应用数据库口令、JWT 密钥和初始应用管理员口令在服务器独立随机生成。实际值仅保存在私有环境文件中，不写入仓库。重复执行存储配置保留已有环境变量和数据。

`educycle` 数据库角色具有本项目数据库及 schema 的所有权，不具有超级用户、创建数据库或管理角色权限。后端依次读取 `runtime.env` 和 `backend.env`，后者将数据库地址设为 `jdbc:postgresql://127.0.0.1:5432/educycle`，附件目录设为 `/srv/educycle/data/files`。容器内运行时，`runtime.env` 的数据库地址为同一 Compose 网络中的 `postgres:5432`，附件挂载路径为 `/data/educycle/files`。

DeepSeek 接口密钥通过 `runtime.env` 的 `AI_API_KEY` 注入，模型为 `deepseek-flash`。

管理员账号为 `admin`，密码为 32 位随机字符，包含大小写字母、数字和特殊字符。密码保存在私有环境文件的 `EDUCYCLE_ADMIN_INITIAL_PASSWORD` 中，文档和仓库不保存实际值。账号密码需要通过应用的恢复凭据接口修改；环境变量用于账号初始化。

## 安全配置

- SSH 使用 22 端口，禁止 root 登录和空密码，允许账号密码及公钥认证；最多尝试 3 次认证，关闭 X11 转发。
- UFW 默认拒绝入站，仅放行 TCP 22、80、443，IPv4 和 IPv6 同时生效。
- Fail2ban 监控 SSH，10 分钟内 5 次失败封禁 1 小时。
- 数据库仅绑定 `127.0.0.1:5432`。部署其他容器时同样显式限制端口绑定地址，Docker 发布端口需要单独约束。
- Ubuntu 自动安全更新已启用，自动重启关闭；Node.js 和 Docker 通过各自的软件源更新。
- Docker 日志每份最多 10 MB、保留 3 份；系统日志最多 256 MB、保留 14 天。
- 内核地址信息、硬链接和符号链接保护已配置，关闭 ICMP 重定向接收与发送。
- 后端以无登录权限的 `educycle` 用户运行，系统目录只读，写入范围为附件目录和服务私有临时目录。
- 登录限制为每账号及客户端每分钟 10 次，注册限制为每客户端每小时 10 次；验证码由应用独立控制。
- HTTPS 使用 Let's Encrypt 双域名证书，支持 TLS 1.2/1.3。`certbot.timer` 自动续期，部署钩子验证并重载 Nginx。

云防火墙在腾讯云控制台单独管理，SSH、HTTP、HTTPS 对应 TCP 22、80、443。

## 配置与检查

脚本需要 root 权限，依次执行：

```bash
sudo bash deploy/server/install-runtime.sh
sudo bash deploy/server/configure-security.sh
sudo bash deploy/server/setup-storage.sh
```

启用防火墙前确保 SSH 端口规则正确，配置后使用新的 SSH 连接验证访问。

JAR 与两个前端构建产物放入上述目录后，执行 `sudo bash deploy/server/activate-app.sh` 启用应用。脚本会等待后端健康检查通过，再加载 Nginx 配置。更新 JAR 后使用 `sudo systemctl restart educycle-backend` 生效。

应用更新使用 `sudo bash deploy/server/update-artifacts.sh <产物目录>`。产物目录包含 `app/educycle-backend-0.1.0.jar`、`www/index.html`、`www/admin/index.html` 及对应静态资源。脚本先将数据库和当前应用产物备份到 `/srv/educycle/backups/` 的私有目录，再重启后端、检查健康状态并更新前端；检查失败时恢复备份产物。数据库备份通过 `pg_dump` 生成，不自动覆盖线上数据库。

反馈工单入口为学生端 `/tickets`、管理员后台 `/admin/tickets`。工单表和附件/通知约束由应用启动时执行的 `schema.sql` 初始化。操作与权限见项目的 `doc/support-tickets.md`。

域名的 `@` 和 `www` A 记录都指向 `43.128.144.39`。`configure-https.sh` 在解析正确时申请证书并加载 HTTPS 配置；`educycle-https.timer` 用于等待 DNS 的定时重试，证书申请成功后自动停止。续期由 `certbot.timer` 管理。

```bash
sudo docker compose --env-file /etc/educycle/runtime.env \
  -f /etc/educycle/compose.yml ps
sudo ufw status verbose
sudo fail2ban-client status sshd
sudo nginx -t
systemctl is-active docker nginx fail2ban unattended-upgrades
systemctl status educycle-backend --no-pager
sudo journalctl -u educycle-backend -n 50 --no-pager
curl --fail http://127.0.0.1:8080/actuator/health
systemctl list-timers certbot.timer --no-pager
```

学生端的 `/` 和管理端的 `/admin/` 各自回退到对应入口，`/api/` 的错误响应不回退成页面。受保护附件通过后端接口读取。

本地 UI 检查使用全局 Playwright 和系统 Chrome：

```bash
node frontend/scripts/ui-shot.mjs --app student --origin https://xixixi.site \
  --anonymous --path /login --shot /tmp/educycle-student.png --console
node frontend/scripts/ui-shot.mjs --app admin --origin https://xixixi.site \
  --session-file /path/to/private-session.json --path / \
  --shot /tmp/educycle-admin.png --console
```

会话文件仅保存 API 登录返回的 `accessToken`、`refreshToken`、`accessExpiresAt`，使用私有权限并在验证后删除。
