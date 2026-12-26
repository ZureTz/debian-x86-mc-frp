#!/usr/bin/env bash
set -euo pipefail

# Deploy frps on the Beijing public VPS using settings from .env
# Usage: ./scripts/deploy-debian-beijing.sh [ssh-host] [optional-frp-download-host]

REPO_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
SSH_HOST="${1:-debian-beijing}"
DOWNLOAD_HOST="${2:-debian-x86}"

if [ ! -f "${REPO_ROOT}/.env" ]; then
  echo "Missing ${REPO_ROOT}/.env. Copy .env.example to .env and fill in real values first." >&2
  exit 1
fi

set -a
# shellcheck source=/dev/null
source "${REPO_ROOT}/.env"
set +a

FRP_VERSION="${FRP_VERSION:-0.72.1}"
FRP_SERVER_PORT="${FRP_SERVER_PORT:-7000}"
MC_PUBLIC_PORT="${MC_PUBLIC_PORT:-25565}"

if [ "${FRP_AUTH_TOKEN}" = "REPLACE_WITH_STRONG_FRP_TOKEN" ] || [ -z "${FRP_AUTH_TOKEN}" ]; then
  echo "Refusing to deploy with placeholder FRP_AUTH_TOKEN in .env" >&2
  exit 1
fi

echo "==> Streaming frps v${FRP_VERSION} binary to ${SSH_HOST} (via ${DOWNLOAD_HOST})..."
ssh "${DOWNLOAD_HOST}" \
  "curl -fsSL https://github.com/fatedier/frp/releases/download/v${FRP_VERSION}/frp_${FRP_VERSION}_linux_amd64.tar.gz | tar -xzO frp_${FRP_VERSION}_linux_amd64/frps" \
  | ssh "${SSH_HOST}" "cat > /usr/local/bin/frps && chmod 755 /usr/local/bin/frps && /usr/local/bin/frps --version"

echo "==> Writing /etc/frp/frps.toml and frps-mc.service on ${SSH_HOST}..."
ssh "${SSH_HOST}" "mkdir -p /etc/frp"
sed \
  -e "s/^bindPort = .*/bindPort = ${FRP_SERVER_PORT}/" \
  -e "s|REPLACE_WITH_STRONG_FRP_TOKEN|${FRP_AUTH_TOKEN}|g" \
  -e "s/single = 25565/single = ${MC_PUBLIC_PORT}/g" \
  "${REPO_ROOT}/debian-beijing/frp/frps.toml.example" \
  | ssh "${SSH_HOST}" "cat > /etc/frp/frps.toml && chmod 600 /etc/frp/frps.toml"

ssh "${SSH_HOST}" "cat > /etc/systemd/system/frps-mc.service" < "${REPO_ROOT}/debian-beijing/systemd/frps-mc.service"

ssh "${SSH_HOST}" "systemctl daemon-reload && systemctl enable --now frps-mc.service && sleep 2 && systemctl is-active frps-mc.service"
echo "==> Beijing frps deployment complete."
