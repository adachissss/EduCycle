#!/usr/bin/env bash
# 创建运行账号、私有配置和持久化目录，启动 PostgreSQL 18。
set -euo pipefail
[[ "$EUID" -eq 0 ]] || { echo '请使用 sudo 执行' >&2; exit 1; }
SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
DEPLOY_USER="${EDUCYCLE_DEPLOY_USER:-adachi}"
id "$DEPLOY_USER" >/dev/null

if ! id educycle >/dev/null 2>&1; then
  useradd --system --uid 10001 --user-group --home-dir /srv/educycle --shell /usr/sbin/nologin educycle
fi
[[ "$(id -u educycle)" = 10001 ]] || { echo 'educycle 的 UID 必须与后端容器的 10001 一致' >&2; exit 1; }
usermod -aG educycle "$DEPLOY_USER"
install -d -m 0755 -o root -g root /srv/educycle
install -d -m 2750 -o "$DEPLOY_USER" -g educycle /srv/educycle/app
install -d -m 2750 -o "$DEPLOY_USER" -g www-data /srv/educycle/www
install -d -m 0750 -o root -g educycle /srv/educycle/data /etc/educycle
install -d -m 2770 -o educycle -g educycle /srv/educycle/data/files
# postgres:18 的 postgres 用户为 UID/GID 999，需要能遍历挂载根目录。
install -d -m 0700 -o 999 -g 999 /srv/educycle/data/postgres
install -m 0644 "$SCRIPT_DIR/compose.yml" /etc/educycle/compose.yml
install -m 0644 "$SCRIPT_DIR/init-postgres.sh" /etc/educycle/init-postgres.sh

python3 - <<'PY'
import grp
import os
from pathlib import Path
import secrets
path = Path('/etc/educycle/runtime.env')
if not path.exists():
    values = {
        'POSTGRES_DB': 'educycle',
        'POSTGRES_PASSWORD': secrets.token_hex(32),
        'DB_USER': 'educycle',
        'DB_PASSWORD': secrets.token_hex(32),
        'DB_URL': 'jdbc:postgresql://postgres:5432/educycle',
        'JWT_SECRET': secrets.token_hex(48),
        'FILE_DIR': '/data/educycle/files',
        'EDUCYCLE_ADMIN_INITIAL_PASSWORD': secrets.token_urlsafe(24),
        'AI_BASE_URL': 'https://api.deepseek.com',
        'AI_MODEL': 'deepseek-flash',
        'AI_API_KEY': '',
    }
    fd = os.open(path, os.O_WRONLY | os.O_CREAT | os.O_EXCL, 0o640)
    with os.fdopen(fd, 'w') as stream:
        stream.write(''.join(f'{key}={value}\n' for key, value in values.items()))
os.chown(path, 0, grp.getgrnam('educycle').gr_gid)
path.chmod(0o640)
PY

# 无域名、应用未部署时使用标准 503 响应，不提供默认欢迎页。
if [[ ! -f /etc/nginx/sites-available/educycle ]]; then
  cat > /etc/nginx/sites-available/educycle <<'EOF'
server {
    listen 80 default_server;
    listen [::]:80 default_server;
    server_name _;
    location / { return 503; }
}
EOF
fi
ln -sfn /etc/nginx/sites-available/educycle /etc/nginx/sites-enabled/educycle
rm -f /etc/nginx/sites-enabled/default
nginx -t
systemctl reload nginx

docker compose --env-file /etc/educycle/runtime.env -f /etc/educycle/compose.yml up -d --wait --wait-timeout 180
echo 'EDUCYCLE_STORAGE_READY'
