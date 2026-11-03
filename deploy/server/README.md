# EduCycle 云服务器环境

服务器为 `EduCycle`（`43.128.144.39`），系统 Ubuntu 24.04，4 核 CPU、约 8 GB 内存。远程连接使用 `/home/adachi/project/EasyRemote/remote.py` 的 `EduCycle` 配置。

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

应用代码尚未部署。Nginx 当前对请求返回标准 503 响应，HTTPS 在域名确定后配置。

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
| `/etc/educycle/compose.yml` | 数据库 Compose 配置 |
| `/usr/local/lib/educycle-server` | 服务器环境配置脚本 |

数据库管理口令、应用数据库口令、JWT 密钥和初始应用管理员口令在服务器独立随机生成。实际值仅保存在私有环境文件中，不写入仓库。重复执行存储配置保留已有环境变量和数据。

`educycle` 数据库角色具有本项目数据库及 schema 的所有权，不具有超级用户、创建数据库或管理角色权限。容器后端使用环境文件中的 `DB_URL`，同一 Compose 网络中的数据库地址为 `postgres:5432`；直接在宿主机运行后端时，将 `DB_URL` 设为 `jdbc:postgresql://127.0.0.1:5432/educycle`。`FILE_DIR` 对应后端容器内挂载路径，宿主机运行时使用 `/srv/educycle/data/files`。

`AI_API_KEY` 为空，AI 功能需要单独提供服务端密钥。

## 安全配置

- SSH 使用 22 端口，禁止 root 登录和空密码，允许账号密码及公钥认证；最多尝试 3 次认证，关闭 X11 转发。
- UFW 默认拒绝入站，仅放行 TCP 22、80、443，IPv4 和 IPv6 同时生效。443 为 HTTPS 预留，当前没有 TLS 监听。
- Fail2ban 监控 SSH，10 分钟内 5 次失败封禁 1 小时。
- 数据库仅绑定 `127.0.0.1:5432`。部署其他容器时同样显式限制端口绑定地址，Docker 发布端口需要单独约束。
- Ubuntu 自动安全更新已启用，自动重启关闭；Node.js 和 Docker 通过各自的软件源更新。
- Docker 日志每份最多 10 MB、保留 3 份；系统日志最多 256 MB、保留 14 天。
- 内核地址信息、硬链接和符号链接保护已配置，关闭 ICMP 重定向接收与发送。

云厂商安全组在控制台单独管理，建议同样只放行必要的 SSH 和 Web 端口。

## 配置与检查

脚本需要 root 权限，依次执行：

```bash
sudo bash deploy/server/install-runtime.sh
sudo bash deploy/server/configure-security.sh
sudo bash deploy/server/setup-storage.sh
```

启用防火墙前确保 SSH 端口规则正确，配置后使用新的 SSH 连接验证访问。

```bash
sudo docker compose --env-file /etc/educycle/runtime.env \
  -f /etc/educycle/compose.yml ps
sudo ufw status verbose
sudo fail2ban-client status sshd
sudo nginx -t
systemctl is-active docker nginx fail2ban unattended-upgrades
```

应用部署时配置两个前端的 `/`、`/admin/` 路由及 `/api/` 反向代理，后端和数据库端口保留在本机或容器内网。受保护附件通过后端接口读取。
