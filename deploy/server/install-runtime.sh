#!/usr/bin/env bash
# Ubuntu 24.04 的 EduCycle 构建与运行环境；以 root 执行。
set -euo pipefail
export DEBIAN_FRONTEND=noninteractive
export NEEDRESTART_MODE=a

[[ "$EUID" -eq 0 ]] || { echo '请使用 sudo 执行' >&2; exit 1; }
source /etc/os-release
[[ "$ID" = ubuntu && "$VERSION_ID" = 24.04 ]] || { echo '需要 Ubuntu 24.04' >&2; exit 1; }

apt-get update
apt-get -y --with-new-pkgs upgrade
apt-get install -y ca-certificates curl gnupg git openssl python3 unzip \
  openjdk-21-jdk-headless nginx ufw fail2ban unattended-upgrades

install -d -m 0755 /etc/apt/keyrings
curl --fail --silent --show-error --retry 3 https://deb.nodesource.com/gpgkey/nodesource-repo.gpg.key \
  | gpg --batch --yes --dearmor -o /etc/apt/keyrings/nodesource.gpg
curl --fail --silent --show-error --retry 3 https://download.docker.com/linux/ubuntu/gpg \
  | gpg --batch --yes --dearmor -o /etc/apt/keyrings/docker.gpg
chmod 0644 /etc/apt/keyrings/{nodesource,docker}.gpg
arch="$(dpkg --print-architecture)"
printf 'deb [arch=%s signed-by=/etc/apt/keyrings/nodesource.gpg] https://deb.nodesource.com/node_22.x nodistro main\n' "$arch" \
  > /etc/apt/sources.list.d/nodesource.list
printf 'deb [arch=%s signed-by=/etc/apt/keyrings/docker.gpg] https://download.docker.com/linux/ubuntu noble stable\n' "$arch" \
  > /etc/apt/sources.list.d/docker.list
apt-get update
apt-get install -y nodejs docker-ce docker-ce-cli containerd.io docker-buildx-plugin docker-compose-plugin
npm install --global pnpm@10.14.0

install -d -m 0755 /etc/docker
python3 - <<'PY'
import json
from pathlib import Path
path = Path('/etc/docker/daemon.json')
config = json.loads(path.read_text()) if path.exists() else {}
config.update({'log-driver': 'local', 'log-opts': {'max-size': '10m', 'max-file': '3'}, 'live-restore': True})
path.write_text(json.dumps(config, indent=2) + '\n')
path.chmod(0o644)
PY
systemctl enable --now docker nginx unattended-upgrades
systemctl restart docker
java -version
node --version
pnpm --version
docker --version
docker compose version
nginx -t
echo 'EDUCYCLE_RUNTIME_READY'
