#!/usr/bin/env bash
# DNS 生效后申请双域名证书并启用 HTTPS。
set -euo pipefail
[[ "$EUID" -eq 0 ]] || { echo '请使用 sudo 执行' >&2; exit 1; }
SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
python3 - <<'PY'
import socket
import sys
ready = True
for domain in ('xixixi.site', 'www.xixixi.site'):
    try:
        addresses = {entry[4][0] for entry in socket.getaddrinfo(domain, 80, socket.AF_INET)}
    except socket.gaierror:
        addresses = set()
    if addresses != {'43.128.144.39'}:
        print(f'Waiting for DNS: {domain}: {", ".join(sorted(addresses)) or "unresolved"}', flush=True)
        ready = False
if not ready:
    sys.exit(75)
PY

if [[ ! -s /etc/letsencrypt/live/xixixi.site/fullchain.pem ]]; then
  certbot certonly --webroot --webroot-path /var/lib/letsencrypt \
    --cert-name xixixi.site --domain xixixi.site --domain www.xixixi.site \
    --non-interactive --agree-tos --register-unsafely-without-email
fi
install -m 0644 "$SCRIPT_DIR/nginx-app.conf" /etc/nginx/snippets/educycle-app.conf
install -m 0644 "$SCRIPT_DIR/nginx-https.conf" /etc/nginx/sites-available/educycle
nginx -t
systemctl reload nginx
systemctl disable --now educycle-https.timer
echo 'EDUCYCLE_HTTPS_READY'
