#!/usr/bin/env bash
set -euo pipefail

# Deploy frps on the Amsterdam CN2 public VPS using settings from .env
# Usage: ./scripts/deploy-vps-amsterdam.sh [ssh-host]

REPO_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
SSH_HOST="${1:-vps-amsterdam}"

if [ ! -f "${REPO_ROOT}/.env" ]; then
  echo "Missing ${REPO_ROOT}/.env. Copy .env.example to .env and fill in real values first." >&2
  exit 1
fi

set -a
# shellcheck source=/dev/null
source "${REPO_ROOT}/.env"
set +a

FRP_VERSION="${FRP_VERSION:-0.72.1}"
FRP_AMSTERDAM_SERVER_PORT="${FRP_AMSTERDAM_SERVER_PORT:-7000}"
MC_AMSTERDAM_PUBLIC_PORT="${MC_AMSTERDAM_PUBLIC_PORT:-25565}"
FRP_AMSTERDAM_AUTH_TOKEN="${FRP_AMSTERDAM_AUTH_TOKEN:-}"

if [ "${FRP_AMSTERDAM_AUTH_TOKEN}" = "REPLACE_WITH_STRONG_AMSTERDAM_FRP_TOKEN" ] || [ -z "${FRP_AMSTERDAM_AUTH_TOKEN}" ]; then
  echo "Refusing to deploy with placeholder or empty FRP_AMSTERDAM_AUTH_TOKEN in .env" >&2
  exit 1
fi

echo "==> Downloading and installing frps v${FRP_VERSION} on ${SSH_HOST}..."
ssh "${SSH_HOST}" "bash -s" <<EOF
set -euo pipefail
TMPDIR=\$(mktemp -d)
trap 'rm -rf "\$TMPDIR"' EXIT
curl -fsSL "https://github.com/fatedier/frp/releases/download/v${FRP_VERSION}/frp_${FRP_VERSION}_linux_amd64.tar.gz" -o "\${TMPDIR}/frp.tar.gz"
tar -xzf "\${TMPDIR}/frp.tar.gz" -C "\${TMPDIR}"
install -m 0755 "\${TMPDIR}/frp_${FRP_VERSION}_linux_amd64/frps" /usr/local/bin/frps
/usr/local/bin/frps --version
EOF

echo "==> Writing /etc/frp/frps.toml and frps-mc.service on ${SSH_HOST}..."
ssh "${SSH_HOST}" "mkdir -p /etc/frp"
sed \
  -e "s/^bindPort = .*/bindPort = ${FRP_AMSTERDAM_SERVER_PORT}/" \
  -e "s|REPLACE_WITH_STRONG_AMSTERDAM_FRP_TOKEN|${FRP_AMSTERDAM_AUTH_TOKEN}|g" \
  -e "s/single = 25565/single = ${MC_AMSTERDAM_PUBLIC_PORT}/g" \
  "${REPO_ROOT}/vps-amsterdam/frp/frps.toml.example" \
  | ssh "${SSH_HOST}" "cat > /etc/frp/frps.toml && chmod 600 /etc/frp/frps.toml"

ssh "${SSH_HOST}" "cat > /etc/systemd/system/frps-mc.service" < "${REPO_ROOT}/vps-amsterdam/systemd/frps-mc.service"

ssh "${SSH_HOST}" "systemctl daemon-reload && systemctl enable --now frps-mc.service && sleep 2 && systemctl is-active frps-mc.service"
echo "==> Amsterdam frps deployment complete."
