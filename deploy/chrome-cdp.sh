#!/usr/bin/env bash
# 以 CDP 调试端口启动 Chrome（供 Playwright connectOverCDP 接管）。
#
# 用法：
#   ./deploy/chrome-cdp.sh          启动（可重复执行，幂等）
#   ./deploy/chrome-cdp.sh status   查看 CDP 是否就绪
#   ./deploy/chrome-cdp.sh stop     关闭 CDP 实例
#
# 说明：
# - Chrome 136+ 要求调试端口必须配「非默认」--user-data-dir，
#   故使用主 profile 的副本（~/.config/chrome-debug-profile），
#   首次运行自动复制；主 profile（~/.config/google-chrome）不受影响。
# - 窗口可见，Playwright 操作过程可实时观看。
set -euo pipefail

CHROME=/opt/google/chrome/chrome
MAIN_PROFILE=/home/adachi/.config/google-chrome
PROFILE=/home/adachi/.config/chrome-debug-profile
PORT=9222

cdp_ok() { curl -s --max-time 2 "http://127.0.0.1:$PORT/json/version" >/dev/null 2>&1; }

cmd_status() {
  if cdp_ok; then
    echo "CDP 就绪：http://127.0.0.1:$PORT（profile：$PROFILE）"
  else
    echo "CDP 未就绪（端口 $PORT 无响应）"
  fi
}

cmd_stop() {
  pkill -f "user-data-dir=$PROFILE" 2>/dev/null && echo '已停止' || echo '无运行实例'
}

cmd_start() {
  cdp_ok && { echo 'CDP 已在运行'; exit 0; }
  pkill -f "user-data-dir=$PROFILE" 2>/dev/null || true
  sleep 1
  if [ ! -d "$PROFILE" ]; then
    echo "首次运行：复制主 profile（~754MB，约数秒）..."
    cp -a "$MAIN_PROFILE" "$PROFILE"
    rm -f "$PROFILE"/Singleton* 2>/dev/null || true
  fi
  export DISPLAY="${DISPLAY:-:0}"
  setsid "$CHROME" --remote-debugging-port="$PORT" --user-data-dir="$PROFILE" \
    --no-first-run --no-default-browser-check >/tmp/chrome-cdp.log 2>&1 &
  for _ in 1 2 3 4 5 6 7 8; do
    sleep 1
    cdp_ok && { echo "CDP 就绪：http://127.0.0.1:$PORT"; exit 0; }
  done
  echo 'CDP 未就绪，查看日志：/tmp/chrome-cdp.log' >&2
  exit 1
}

case "${1:-start}" in
  status) cmd_status ;;
  stop) cmd_stop ;;
  *) cmd_start ;;
esac
