#!/usr/bin/env bash
set -euo pipefail

if pgrep -u mc -f "fabric-server-launch.jar" >/dev/null 2>&1; then
  /home/mc/server/mc-cmd.sh "say [Server] Stopping server safely, flushing world to disk..." || true
  /home/mc/server/mc-cmd.sh "save-all flush" || true
  sleep 2
  /home/mc/server/mc-cmd.sh "stop" || true
  for _ in $(seq 1 75); do
    if ! pgrep -u mc -f "fabric-server-launch.jar" >/dev/null 2>&1; then
      break
    fi
    sleep 1
  done
fi

sync
