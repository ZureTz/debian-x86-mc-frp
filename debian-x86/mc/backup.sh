#!/usr/bin/env bash
set -euo pipefail

BACKUP_DIR="/home/mc/backups"
SERVER_DIR="/home/mc/server"
TS=$(date +%Y%m%d-%H%M%S)
ARCHIVE="${BACKUP_DIR}/mc-backup-${TS}.tar.gz"

if [ ! -d "${SERVER_DIR}/world" ]; then
  echo "World directory does not exist yet, skipping backup."
  exit 0
fi

ACTIVE=0
if systemctl is-active --quiet mc-server.service; then
  ACTIVE=1
  /home/mc/server/mc-cmd.sh "say [Backup] Starting world backup..." || true
  /home/mc/server/mc-cmd.sh "save-off" || true
  /home/mc/server/mc-cmd.sh "save-all flush" || true
  sleep 3
fi

cleanup() {
  if [ "${ACTIVE}" -eq 1 ]; then
    /home/mc/server/mc-cmd.sh "save-on" || true
  fi
}
trap cleanup EXIT

ITEMS=(world)
for f in whitelist.json ops.json banned-players.json banned-ips.json server.properties config EasyAuth mods/luckperms syncmatics automodpack/credentials automodpack/server.toml; do
  if [ -e "${SERVER_DIR}/${f}" ]; then
    ITEMS+=("${f}")
  fi
done

set +e
tar --warning=no-file-changed -czf "${ARCHIVE}" \
  --exclude='DistantHorizons.sqlite' \
  --exclude='DistantHorizons.sqlite-wal' \
  --exclude='DistantHorizons.sqlite-shm' \
  --exclude='*.sqlite-wal' \
  --exclude='*.sqlite-shm' \
  -C "${SERVER_DIR}" "${ITEMS[@]}"
TAR_RC=$?
set -e
if [ "${TAR_RC}" -gt 1 ]; then
  echo "ERROR: tar failed with exit code ${TAR_RC}" >&2
  rm -f "${ARCHIVE}"
  exit "${TAR_RC}"
fi
find "${BACKUP_DIR}" -maxdepth 1 \( -name 'world-*.tar.gz' -o -name 'mc-backup-*.tar.gz' \) -type f -mtime +7 -delete

if [ "${ACTIVE}" -eq 1 ]; then
  /home/mc/server/mc-cmd.sh "say [Backup] Backup complete." || true
fi
echo "Backup saved to ${ARCHIVE} ($(du -h "${ARCHIVE}" | cut -f1))"
