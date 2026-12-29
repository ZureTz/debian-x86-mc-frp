#!/usr/bin/env bash
set -euo pipefail

logger -t mc-ups-shutdown "UPS shutdown triggered: ensuring mc-server.service stops cleanly before OS halt..."

if systemctl is-active --quiet mc-server.service; then
  sudo -u mc /home/mc/server/mc-cmd.sh "say [UPS] 电源保护最终关机触发，正在立即保存存档并停服..." >/dev/null 2>&1 || true
  systemctl stop mc-server.service || true
fi

sync
logger -t mc-ups-shutdown "mc-server stopped and filesystems synced; executing system halt."
exec /sbin/shutdown -h +0 "UPS power-loss protection shutdown"
