#!/usr/bin/env bash
# EduCycle 一键启动脚本（开发环境）
#
# 用法：
#   ./deploy/start.sh            # 启动 MySQL、Redis、后端和两个前端
#   ./deploy/start.sh status     # 查看各服务状态
#   ./deploy/start.sh stop       # 停止前端与后端
#   ./deploy/start.sh stop-all   # 同时停止 MySQL 和 Redis
#
# 说明：
# - 幂等：已在运行的服务自动跳过；后端 jar 落后于源码时自动重新打包。
# - 日志：deploy/logs/{backend,student,admin}.log；按端口与进程工作目录识别本项目服务。
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
DEPLOY="$ROOT/deploy"
LOGS="$DEPLOY/logs"
mkdir -p "$LOGS"

# —— 路径与常量 ——
BACKEND_JAR="$ROOT/backend/build/libs/educycle-backend-0.1.0.jar"
MYSQL_CONTAINER="educycle-mysql"
MYSQL_PORT="${MYSQL_PORT:-3306}"
REDIS_CONTAINER="educycle-redis"
REDIS_PORT="${REDIS_PORT:-6379}"
STUDENT_APP="$ROOT/frontend/apps/student"
ADMIN_APP="$ROOT/frontend/apps/admin"

# —— 工具函数 ——
log()  { printf '\033[1;32m[start]\033[0m %s\n' "$*"; }
warn() { printf '\033[1;33m[start]\033[0m %s\n' "$*"; }
die()  { printf '\033[1;31m[start]\033[0m %s\n' "$*" >&2; exit 1; }

# 确保 node 可用（nvm 非交互 shell 不注入 PATH）
ensure_node() {
  if command -v node >/dev/null 2>&1; then return 0; fi
  local cand
  for cand in "$HOME"/.nvm/versions/node/*/bin; do
    [ -x "$cand/node" ] && { export PATH="$cand:$PATH"; return 0; }
  done
  die "未找到 node，请先安装 Node.js 或 source nvm"
}

# 找 Java 21+（jar 按 Java 21 编译）
find_java() {
  local c out major
  for c in "${JAVA_HOME:-}/bin/java" "$(command -v java || true)" \
           /usr/lib/jvm/temurin-21/bin/java /usr/lib/jvm/temurin-25/bin/java \
           /usr/lib/jvm/temurin-17/bin/java; do
    [ -n "$c" ] && [ -x "$c" ] || continue
    out="$("$c" -version 2>&1 | head -1)"
    # 兼容 `version "21.0.12"`（OpenJDK）与 `version=21`（JDK 8）两种输出
    major="$(printf '%s' "$out" | sed -n 's/.*version[ =]\{1,2\}"\{0,1\}\([0-9][0-9]*\).*/\1/p')"
    if [ -n "$major" ] && [ "$major" -ge 21 ]; then
      echo "$c"
      return 0
    fi
  done
  return 1
}

port_open() { curl -s -o /dev/null --max-time 2 "http://127.0.0.1:$1"; }
port_listening() { [ -n "$(ss -ltnH "sport = :$1" 2>/dev/null)" ]; }
backend_healthy() {
  curl -fsS --max-time 2 http://127.0.0.1:8080/actuator/health 2>/dev/null | grep -q '"status":"UP"'
}

# 端口存在响应不代表属于本项目，启动、停止和状态查询均校验进程目录。
port_owned_by() { # $1=端口 $2=预期工作目录
  local pid
  pid="$(pid_on_port "$1")"
  [ -n "$pid" ] && [ "$(readlink "/proc/$pid/cwd" 2>/dev/null)" = "$2" ]
}

wait_for() { # $1=重试次数，其余为检查命令及参数
  local i attempts="$1"
  shift
  for i in $(seq 1 "$attempts"); do
    if "$@"; then return 0; fi
    sleep 1
  done
  return 1
}

# 按端口找监听进程 pid（ss 同用户下可见 pid=）
pid_on_port() {
  ss -ltnp 2>/dev/null | awk -v port=":$1" '$4 ~ port"$" && match($0, /pid=[0-9]+/) {
    print substr($0, RSTART + 4, RLENGTH - 4); exit
  }'
}

stop_port() { # $1=端口 $2=名称 $3=预期工作目录
  local name="$2" pid
  pid="$(pid_on_port "$1")"
  if [ -z "$pid" ]; then
    if port_listening "$1"; then
      warn "$name 端口 $1 被其他程序占用，跳过停止"
    else
      log "$name 未在运行（端口 $1 空闲）"
    fi
    return 0
  fi
  if ! port_owned_by "$1" "$3"; then
    warn "$name 端口 $1 被其他程序占用，跳过停止（pid $pid）"
    return 0
  fi
  kill "$pid" 2>/dev/null || true
  for _ in 1 2 3 4 5 6 7 8; do kill -0 "$pid" 2>/dev/null || break; sleep 1; done
  if kill -0 "$pid" 2>/dev/null; then
    warn "$name 未响应 SIGTERM，强制结束（pid $pid）"
    kill -9 "$pid" 2>/dev/null || true
  fi
  log "$name 已停止（pid $pid）"
}

# —— 服务启动 ——
start_dependencies() {
  docker info >/dev/null 2>&1 || die "docker 未运行，请先启动 Docker"
  (cd "$DEPLOY" && docker compose up -d --wait --wait-timeout 90 mysql redis) ||
    die "MySQL 或 Redis 未就绪，请在 deploy/ 下执行 docker compose ps 和 docker compose logs"
  log "MySQL 就绪（127.0.0.1:$MYSQL_PORT/educycle）"
  log "Redis 就绪（127.0.0.1:$REDIS_PORT）"
}

start_backend() {
  local java_bin
  java_bin="$(find_java)" || die "未找到 Java 21+（可用 JAVA_HOME 指定），当前 jar 按 Java 21 编译"
  if port_listening 8080 && ! port_owned_by 8080 "$ROOT/backend"; then
    die "后端端口 8080 被其他程序占用，请释放端口后重试"
  fi

  # jar 缺失或落后于源码 → 需要重新打包
  local need_pack=0
  if [ ! -f "$BACKEND_JAR" ] || [ "$ROOT/backend/build.gradle.kts" -nt "$BACKEND_JAR" ] ||
     [ -n "$(find "$ROOT/backend/src" -type f \( -name '*.java' -o -name '*.yml' -o -name '*.sql' \) -newer "$BACKEND_JAR" -print -quit 2>/dev/null)" ]; then
    need_pack=1
  fi

  if port_listening 8080; then
    if [ "$need_pack" = 1 ]; then
      warn "后端在运行但 jar 落后于源码，重启以生效新构建…"
      stop_port 8080 "后端" "$ROOT/backend"
    elif backend_healthy; then
      log "后端已在运行（8080）"
      return 0
    else
      die "后端运行中，健康检查未通过，请查看 $LOGS/backend.log"
    fi
  fi

  if [ "$need_pack" = 1 ]; then
    warn "jar 缺失/落后于源码，重新打包（./gradlew bootJar）…"
    (cd "$ROOT/backend" && JAVA_HOME="$(dirname "$(dirname "$java_bin")")" ./gradlew bootJar -q)
  fi

  log "启动后端（$java_bin）…"
  local db_url="${DB_URL:-jdbc:mysql://127.0.0.1:$MYSQL_PORT/educycle?connectionTimeZone=UTC&forceConnectionTimeZoneToSession=true}"
  (cd "$ROOT/backend" && exec setsid env DB_URL="$db_url" REDIS_PORT="$REDIS_PORT" "$java_bin" -jar "$BACKEND_JAR" >> "$LOGS/backend.log" 2>&1 < /dev/null) &
  wait_for 60 backend_healthy || die "后端未通过健康检查，查看日志: $LOGS/backend.log"
  log "后端就绪（http://localhost:8080，日志 $LOGS/backend.log）"
}

start_frontend() { # $1=app 目录 $2=端口 $3=名称 $4=路径
  local app="$1" port="$2" name="$3" path="$4"
  if port_listening "$port" && ! port_owned_by "$port" "$app"; then
    die "$name 端口 $port 被其他程序占用，请释放端口后重试"
  fi
  if curl -s -o /dev/null --max-time 2 "http://127.0.0.1:${port}${path}"; then
    log "$name 已在运行（$port）"
    return 0
  fi
  [ -x "$app/node_modules/.bin/vite" ] || die "缺少 $app/node_modules/.bin/vite，请先 pnpm install"
  log "启动 $name（$port，--host 绑定所有网卡，局域网可访问）…"
  # 后台常驻三要素（非交互环境启动时缺一进程会静默退出）：
  # CI=true —— vite 非 CI 模式把 stdin EOF 当退出信号；</dev/null —— 不继承会关闭的管道；
  # setsid —— 脱离调用方会话/进程组，调用方退出时的会话清理不会带走它。
  (cd "$app" && exec setsid env CI=true ./node_modules/.bin/vite --host --port "$port" --strictPort >> "$LOGS/$name.log" 2>&1 < /dev/null) &
  wait_for 30 port_open "$port" || die "$name 30s 内未就绪，查看日志: $LOGS/$name.log"
  log "$name 就绪（http://localhost:${port}${path}）"
}

# —— 命令 ——
cmd_start() {
  ensure_node
  log "=== EduCycle 启动开始（$(date '+%F %T')）==="
  start_dependencies
  start_backend
  start_frontend "$STUDENT_APP" 5183 "student" "/"
  start_frontend "$ADMIN_APP"  5184 "admin"  "/admin/"
  local lan_ip
  lan_ip="$(hostname -I 2>/dev/null | awk '{print $1}')"
  cat <<EOF
  ─────────────────────────────────────────────
   本机    学生端 http://localhost:5183/
           管理端 http://localhost:5184/admin/
           后端   http://localhost:8080 （健康检查 /actuator/health）

   局域网（同一 Wi-Fi 的手机/电脑，用本机 IP ${lan_ip:-?}）
           学生端 http://${lan_ip:-<本机IP>}:5183/
           管理端 http://${lan_ip:-<本机IP>}:5184/admin/
           （前端经 /api 同源反代到 8080，局域网无需额外配置；
             系统防火墙需放行 5183/5184/8080，当前防火墙未启用）

   新库可用 EDUCYCLE_ADMIN_INITIAL_PASSWORD 初始化管理员 admin，学生账号通过注册创建。

   停止：./deploy/start.sh stop   状态：./deploy/start.sh status
  ─────────────────────────────────────────────
EOF
}

show_dependency() {
  local service="$1" port="$2" container="$3" health status
  health="$(docker inspect --type container --format '{{if and .State.Running .State.Health}}{{.State.Health.Status}}{{end}}' "$container" 2>/dev/null || true)"
  if [ "$health" = "healthy" ]; then
    status="运行中（$container）"
  elif [ -n "$health" ]; then
    status="未就绪（$container，$health）"
  elif port_listening "$port"; then
    status="端口被其他程序占用"
  else
    status="未运行"
  fi
  printf '%-10s %-9s %s\n' "$service" "$port" "$status"
}

cmd_status() {
  printf '%-10s %-9s %s\n' "服务" "端口" "状态"
  show_dependency mysql "$MYSQL_PORT" "$MYSQL_CONTAINER"
  show_dependency redis "$REDIS_PORT" "$REDIS_CONTAINER"
  if port_listening 8080 && ! port_owned_by 8080 "$ROOT/backend"; then
    printf '%-10s %-9s %s\n' "backend" "8080" "端口被其他程序占用"
  elif backend_healthy; then
    printf '%-10s %-9s %s\n' "backend" "8080" "运行中"
  elif port_listening 8080; then
    printf '%-10s %-9s %s\n' "backend" "8080" "健康检查未通过"
  else
    printf '%-10s %-9s %s\n' "backend" "8080" "未运行"
  fi
  for pair in "student|5183|/|$STUDENT_APP" "admin|5184|/admin/|$ADMIN_APP"; do
    local name port path app
    IFS='|' read -r name port path app <<< "$pair"
    if port_listening "$port" && ! port_owned_by "$port" "$app"; then
      printf '%-10s %-9s %s\n' "$name" "$port" "端口被其他程序占用"
    elif curl -s -o /dev/null --max-time 2 "http://127.0.0.1:${port}${path}"; then
      printf '%-10s %-9s %s\n' "$name" "$port" "运行中"
    else
      printf '%-10s %-9s %s\n' "$name" "$port" "未运行"
    fi
  done
}

cmd_stop() { # $1=all 时含 MySQL 和 Redis
  stop_port 5184 "管理端" "$ADMIN_APP"
  stop_port 5183 "学生端" "$STUDENT_APP"
  stop_port 8080 "后端" "$ROOT/backend"
  if [ "${1:-}" = "all" ]; then
    (cd "$DEPLOY" && docker compose stop mysql redis)
  fi
}

case "${1:-start}" in
  start)    cmd_start ;;
  status)   cmd_status ;;
  stop)     cmd_stop ;;
  stop-all) cmd_stop all ;;
  *) die "未知命令：$1（可用：start / status / stop / stop-all）" ;;
esac
