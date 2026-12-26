#!/usr/bin/env bash
set -euo pipefail
/home/mc/server/mc-cmd.sh "save-all" || true
sleep 2
/home/mc/server/mc-cmd.sh "stop" || true
for _ in $(seq 1 45); do
  if ! pgrep -u mc -f "fabric-server-launch.jar" >/dev/null 2>&1; then
    exit 0
  fi
  sleep 1
done
