#!/usr/bin/env bash
set -euo pipefail
[[ "$EUID" -eq 0 ]] || { echo '请使用 sudo 执行' >&2; exit 1; }
SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
test -s /srv/educycle/app/educycle-backend-0.1.0.jar
test -s /srv/educycle/www/index.html
test -s /srv/educycle/www/admin/index.html
install -m 0640 -o root -g educycle "$SCRIPT_DIR/backend.env" /etc/educycle/backend.env
install -m 0644 -o root -g root "$SCRIPT_DIR/educycle-backend.service" /etc/systemd/system/educycle-backend.service
systemd-analyze verify /etc/systemd/system/educycle-backend.service
systemctl daemon-reload
systemctl enable educycle-backend
systemctl restart educycle-backend
ready=0
for attempt in $(seq 1 90); do
  if curl --fail --silent --max-time 2 http://127.0.0.1:8080/actuator/health | grep -q '"status":"UP"'; then
    ready=1
    break
  fi
  sleep 1
done
[[ "$ready" = 1 ]] || { journalctl -u educycle-backend -n 40 --no-pager; exit 1; }

install -d -m 0755 /var/lib/letsencrypt/.well-known/acme-challenge
install -m 0644 -o root -g root "$SCRIPT_DIR/nginx-app.conf" /etc/nginx/snippets/educycle-app.conf
site_config=nginx-site.conf
if [[ -s /etc/letsencrypt/live/xixixi.site/fullchain.pem ]]; then
  site_config=nginx-https.conf
fi
install -m 0644 -o root -g root "$SCRIPT_DIR/$site_config" /etc/nginx/sites-available/educycle
nginx -t
systemctl reload nginx
echo 'EDUCYCLE_APP_READY'
