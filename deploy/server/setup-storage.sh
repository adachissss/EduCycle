#!/usr/bin/env bash
# 创建运行账号、私有配置和持久化目录，启动 MySQL 和 Redis。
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
# MySQL 镜像首次启动时将挂载目录交给容器内的 mysql 用户。
if [[ ! -d /srv/educycle/data/mysql ]]; then
  install -d -m 0700 /srv/educycle/data/mysql
fi
install -m 0644 "$SCRIPT_DIR/compose.yml" /etc/educycle/compose.yml

python3 - <<'PY'
import grp
import os
from pathlib import Path
import secrets
path = Path('/etc/educycle/runtime.env')
redis_values = {'REDIS_PORT': '6380', 'REDIS_PASSWORD': secrets.token_hex(32)}
if not path.exists():
    values = {
        'MYSQL_ROOT_PASSWORD': secrets.token_hex(32),
        'DB_USER': 'educycle',
        'DB_PASSWORD': secrets.token_hex(32),
        'DB_URL': 'jdbc:mysql://127.0.0.1:3306/educycle?connectionTimeZone=UTC&forceConnectionTimeZoneToSession=true',
        'JWT_SECRET': secrets.token_hex(48),
        'FILE_DIR': '/data/educycle/files',
        'EDUCYCLE_ADMIN_INITIAL_PASSWORD': secrets.token_urlsafe(24),
        'AI_BASE_URL': 'https://api.deepseek.com',
        'AI_MODEL': 'deepseek-flash',
        'AI_API_KEY': '',
        **redis_values,
    }
    fd = os.open(path, os.O_WRONLY | os.O_CREAT | os.O_EXCL, 0o640)
    with os.fdopen(fd, 'w') as stream:
        stream.write(''.join(f'{key}={value}\n' for key, value in values.items()))
else:
    current = path.read_text()
    keys = {line.partition('=')[0].strip() for line in current.splitlines()}
    additions = ''.join(f'{key}={value}\n' for key, value in redis_values.items() if key not in keys)
    if additions:
        with path.open('a') as stream:
            stream.write(('\n' if current and not current.endswith('\n') else '') + additions)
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
