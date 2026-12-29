#!/usr/bin/env bash
set -euo pipefail

# Deploy NUT (nutdrv_qx for 0665:5161 Voltronic-QS UPS) and data-driven MC graceful shutdown guard on debian-x86.
# Listens strictly on 127.0.0.1:3493 / ::1:3493; does NOT touch network, routing, firewall, or Docker.
# Usage: ./scripts/deploy-ups-nut.sh [ssh-host]

REPO_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
SSH_HOST="${1:-debian-x86}"

echo "==> Uploading NUT configs and mc-ups-guard to ${SSH_HOST}..."
scp -q \
  "${REPO_ROOT}/debian-x86/nut/nut.conf" \
  "${REPO_ROOT}/debian-x86/nut/ups.conf" \
  "${REPO_ROOT}/debian-x86/nut/upsd.conf" \
  "${REPO_ROOT}/debian-x86/nut/upsd.users.example" \
  "${REPO_ROOT}/debian-x86/nut/upsmon.conf.example" \
  "${REPO_ROOT}/debian-x86/nut/mc-ups-guard.conf" \
  "${REPO_ROOT}/debian-x86/nut/mc-ups-shutdown.sh" \
  "${REPO_ROOT}/debian-x86/nut/mc-ups-guard.py" \
  "${REPO_ROOT}/debian-x86/systemd/mc-ups-guard.service" \
  "${SSH_HOST}:/tmp/"

ssh "${SSH_HOST}" 'sudo bash -s' <<'EOF'
set -euo pipefail
export DEBIAN_FRONTEND=noninteractive

if ! command -v upsc >/dev/null 2>&1 || [ ! -x /usr/lib/nut/nutdrv_qx ]; then
  apt-get update -qq
  apt-get install -y -qq nut-server nut-client
fi

NUT_SECRET_FILE="/etc/nut/.local_upsmon_secret"
if [ ! -s "${NUT_SECRET_FILE}" ]; then
  openssl rand -hex 16 > "${NUT_SECRET_FILE}"
  chown root:nut "${NUT_SECRET_FILE}"
  chmod 640 "${NUT_SECRET_FILE}"
fi
NUT_PASS="$(cat "${NUT_SECRET_FILE}")"

install -o root -g nut -m 640 /tmp/nut.conf /etc/nut/nut.conf
install -o root -g nut -m 640 /tmp/ups.conf /etc/nut/ups.conf
install -o root -g nut -m 640 /tmp/upsd.conf /etc/nut/upsd.conf
install -o root -g root -m 644 /tmp/mc-ups-guard.conf /etc/nut/mc-ups-guard.conf

sed "s|REPLACE_WITH_LOCAL_NUT_PASSWORD|${NUT_PASS}|g" /tmp/upsd.users.example > /etc/nut/upsd.users
sed "s|REPLACE_WITH_LOCAL_NUT_PASSWORD|${NUT_PASS}|g" /tmp/upsmon.conf.example > /etc/nut/upsmon.conf
chown root:nut /etc/nut/upsd.users /etc/nut/upsmon.conf
chmod 640 /etc/nut/upsd.users /etc/nut/upsmon.conf

install -o root -g root -m 755 /tmp/mc-ups-shutdown.sh /usr/local/sbin/mc-ups-shutdown.sh
install -o root -g root -m 755 /tmp/mc-ups-guard.py /usr/local/sbin/mc-ups-guard.py
ln -sf /usr/local/sbin/mc-ups-guard.py /usr/local/bin/mc-ups
install -o root -g root -m 644 /tmp/mc-ups-guard.service /etc/systemd/system/mc-ups-guard.service

rm -f /tmp/nut.conf /tmp/ups.conf /tmp/upsd.conf /tmp/upsd.users.example /tmp/upsmon.conf.example \
      /tmp/mc-ups-guard.conf /tmp/mc-ups-shutdown.sh /tmp/mc-ups-guard.py /tmp/mc-ups-guard.service

udevadm control --reload-rules
udevadm trigger --attr-match=idVendor=0665 --attr-match=idProduct=5161 || true

systemctl daemon-reload
systemctl restart nut-driver-enumerator.service
sleep 1
systemctl enable nut-driver@ups.service nut-server.service nut-monitor.service mc-ups-guard.service
systemctl restart nut-driver@ups.service
sleep 2
systemctl restart nut-server.service
sleep 1
systemctl restart nut-monitor.service mc-ups-guard.service
sleep 2

echo "=== ACTIVE SERVICES ==="
systemctl is-active nut-driver@ups.service nut-server.service nut-monitor.service mc-ups-guard.service
echo "=== LIVE MC-UPS STATUS ==="
/usr/local/bin/mc-ups status
EOF
