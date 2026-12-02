#!/usr/bin/env bash
# 将已构建、已验证的 app/ 与 www/ 目录更新到本机服务。
set -euo pipefail
[[ "$EUID" -eq 0 ]] || { echo '请使用 sudo 执行' >&2; exit 1; }
stage="$(realpath "${1:?需要指定包含 app/ 和 www/ 的产物目录}")"
jar=educycle-backend-0.1.0.jar
test -s "$stage/app/$jar"
test -s "$stage/www/index.html"
test -s "$stage/www/admin/index.html"

umask 077
backup="/srv/educycle/backups/$(date -u +%Y%m%dT%H%M%SZ)"
install -d -m 0700 -o root -g root "$backup"
docker exec educycle-mysql sh -c '
  MYSQL_PWD="$MYSQL_PASSWORD" exec mysqldump --user="$MYSQL_USER" --default-character-set=utf8mb4 \
    --single-transaction --no-tablespaces --set-gtid-purged=OFF "$MYSQL_DATABASE"
' > "$backup/database.sql"
test -s "$backup/database.sql"
tar -czf "$backup/artifacts.tar.gz" -C /srv/educycle app www
echo "Backup: $backup"

rollback() {
  trap - ERR
  echo '更新未通过检查，恢复备份产物' >&2
  systemctl stop educycle-backend || true
  tar -xzf "$backup/artifacts.tar.gz" -C /srv/educycle
  systemctl start educycle-backend
  exit 1
}
trap rollback ERR
systemctl stop educycle-backend
install -m 0640 -o adachi -g educycle "$stage/app/$jar" "/srv/educycle/app/$jar.next"
mv "/srv/educycle/app/$jar.next" "/srv/educycle/app/$jar"
systemctl start educycle-backend
ready=0
for attempt in $(seq 1 90); do
  if curl --fail --silent --max-time 2 http://127.0.0.1:8080/actuator/health | grep -q '"status":"UP"'; then
    ready=1
    break
  fi
  sleep 1
done
[[ "$ready" = 1 ]]

# 先放置静态资源，再原子替换 HTML，避免页面引用尚未就绪的资源。
python3 - "$stage/www" <<'PY'
from pathlib import Path
import grp
import os
import pwd
import shutil
import sys
source = Path(sys.argv[1])
target = Path('/srv/educycle/www')
uid, gid = pwd.getpwnam('adachi').pw_uid, grp.getgrnam('www-data').gr_gid
files = sorted((p for p in source.rglob('*') if p.is_file()), key=lambda p: p.name == 'index.html')
for file in files:
    destination = target / file.relative_to(source)
    destination.parent.mkdir(parents=True, exist_ok=True)
    temporary = destination.with_name(destination.name + '.next')
    shutil.copyfile(file, temporary)
    os.chown(temporary, uid, gid)
    temporary.chmod(0o640)
    os.replace(temporary, destination)
for directory in [target, *(p for p in target.rglob('*') if p.is_dir())]:
    os.chown(directory, uid, gid)
    directory.chmod(0o2750)
PY
runuser -u educycle -- test -r "/srv/educycle/app/$jar"
runuser -u www-data -- test -r /srv/educycle/www/index.html
runuser -u www-data -- test -r /srv/educycle/www/admin/index.html
nginx -t
curl --fail --silent --resolve xixixi.site:443:127.0.0.1 https://xixixi.site/ > /dev/null
curl --fail --silent --resolve xixixi.site:443:127.0.0.1 https://xixixi.site/admin/ > /dev/null
trap - ERR
echo 'EDUCYCLE_UPDATE_READY'
