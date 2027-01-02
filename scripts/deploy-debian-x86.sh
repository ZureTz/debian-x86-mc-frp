#!/usr/bin/env bash
set -euo pipefail

# Deploy Minecraft Java 26.4.1 Fabric server, EasyAuth, daily backups, and frpc on debian-x86.
# Does NOT modify mihomo, rpi-dualwan, ip rule, tailscale, ufw, or Docker.
# Usage: ./scripts/deploy-debian-x86.sh [ssh-host]

REPO_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
SSH_HOST="${1:-debian-x86}"

if [ ! -f "${REPO_ROOT}/.env" ]; then
  echo "Missing ${REPO_ROOT}/.env. Copy .env.example to .env and fill in real values first." >&2
  exit 1
fi

set -a
# shellcheck source=/dev/null
source "${REPO_ROOT}/.env"
set +a

FRP_VERSION="${FRP_VERSION:-0.72.1}"
MC_VERSION="${MC_VERSION:-26.4.1}"
FRP_SERVER_PORT="${FRP_SERVER_PORT:-7000}"
MC_PUBLIC_PORT="${MC_PUBLIC_PORT:-25565}"
DOWNLOAD_HTTP_PROXY="${DOWNLOAD_HTTP_PROXY:-}"

if [ "${FRP_AUTH_TOKEN}" = "REPLACE_WITH_STRONG_FRP_TOKEN" ] || [ "${RCON_PASSWORD}" = "REPLACE_WITH_STRONG_RCON_PASSWORD" ] || [ "${FRP_SERVER_ADDR}" = "YOUR_BEIJING_PUBLIC_IP" ]; then
  echo "Refusing to deploy with placeholder values in .env" >&2
  exit 1
fi

echo "==> Step 1: Installing OpenJDK 25 and preparing /home/mc on ${SSH_HOST}..."
ssh "${SSH_HOST}" 'sh -c "set -e; sudo DEBIAN_FRONTEND=noninteractive apt-get update -qq; sudo DEBIAN_FRONTEND=noninteractive apt-get install -y -qq openjdk-25-jre-headless; id -u mc >/dev/null 2>&1 || sudo useradd -r -m -d /home/mc -s /usr/sbin/nologin mc; sudo usermod -aG mc trozure; sudo mkdir -p /home/mc/server/mods /home/mc/server/config/EasyAuth /home/mc/server/config/skinrestorer/skins /home/mc/server/config/Veinminer /home/mc/server/config/xaero/lib /home/mc/server/config/xaero/world-map /home/mc/server/config/xaero/minimap /home/mc/server/config/server_waypoint /home/mc/server/config/servercore /home/mc/server/config/tab /home/mc/server/automodpack/host-modpack /home/mc/backups /home/mc/snapshots /home/mc/frp; sudo chown -R mc:mc /home/mc; sudo chmod 750 /home/mc; sudo chmod 775 /home/mc/server /home/mc/server/mods /home/mc/backups /home/mc/snapshots /home/mc/frp"'

echo "==> Step 2: Downloading Fabric ${MC_VERSION} and verified server-side mods..."
ssh "${SSH_HOST}" "sudo -u mc env MC_VERSION='${MC_VERSION}' DOWNLOAD_HTTP_PROXY='${DOWNLOAD_HTTP_PROXY}' python3 -u -" \
  < "${REPO_ROOT}/scripts/download-fabric-and-mods.py"

# NOTE: Only server-only ("easyauth-trusted-subnets", "universal-graves-void-lava-respawn")
# and dual-side ("block-tool-tags-fix", "mapsyncer-sync-fix", "chat-typing-indicator") custom mods belong in /home/mc/server/mods/.
# Client-only mods under custom-mods/ must NOT be uploaded.
if [ -x "${REPO_ROOT}/custom-mods/easyauth-trusted-subnets/build.sh" ]; then
  echo "==> Step 2b: Building and uploading server-only custom mod easyauth-trusted-subnets..."
  "${REPO_ROOT}/custom-mods/easyauth-trusted-subnets/build.sh"
  ssh "${SSH_HOST}" "sudo rm -f /home/mc/server/mods/easyauth-trusted-subnets-*.jar && sudo tee /home/mc/server/mods/easyauth-trusted-subnets-1.2.1.jar >/dev/null" \
    < "${REPO_ROOT}/custom-mods/easyauth-trusted-subnets/build/easyauth-trusted-subnets-1.2.1.jar"
fi

if [ -x "${REPO_ROOT}/custom-mods/universal-graves-void-lava-respawn/build.sh" ]; then
  echo "==> Step 2b2: Building and uploading server-only custom mod universal-graves-void-lava-respawn..."
  "${REPO_ROOT}/custom-mods/universal-graves-void-lava-respawn/build.sh"
  ssh "${SSH_HOST}" "sudo rm -f /home/mc/server/mods/universal-graves-void-lava-respawn-*.jar && sudo tee /home/mc/server/mods/universal-graves-void-lava-respawn-1.0.0.jar >/dev/null" \
    < "${REPO_ROOT}/custom-mods/universal-graves-void-lava-respawn/build/universal-graves-void-lava-respawn-1.0.0.jar"
fi

if [ -x "${REPO_ROOT}/custom-mods/block-tool-tags-fix/build.sh" ]; then
  echo "==> Step 2c: Building and uploading dual-side custom mod block-tool-tags-fix..."
  "${REPO_ROOT}/custom-mods/block-tool-tags-fix/build.sh"
  ssh "${SSH_HOST}" "sudo tee /home/mc/server/mods/block-tool-tags-fix-1.0.0.jar >/dev/null" \
    < "${REPO_ROOT}/custom-mods/block-tool-tags-fix/build/block-tool-tags-fix-1.0.0.jar"
fi

if [ -x "${REPO_ROOT}/custom-mods/mapsyncer-sync-fix/build.sh" ]; then
  echo "==> Step 2c2: Building and uploading dual-side custom mod mapsyncer-sync-fix..."
  "${REPO_ROOT}/custom-mods/mapsyncer-sync-fix/build.sh"
  ssh "${SSH_HOST}" "sudo rm -f /home/mc/server/mods/mapsyncer-sync-fix-*.jar && sudo tee /home/mc/server/mods/mapsyncer-sync-fix-1.0.0.jar >/dev/null" \
    < "${REPO_ROOT}/custom-mods/mapsyncer-sync-fix/build/mapsyncer-sync-fix-1.0.0.jar"
fi

if [ -x "${REPO_ROOT}/custom-mods/chat-typing-indicator/build.sh" ]; then
  echo "==> Step 2c3: Building and uploading dual-side custom mod chat-typing-indicator..."
  "${REPO_ROOT}/custom-mods/chat-typing-indicator/build.sh"
  ssh "${SSH_HOST}" "sudo rm -f /home/mc/server/mods/chat-typing-indicator-*.jar && sudo tee /home/mc/server/mods/chat-typing-indicator-1.0.0.jar >/dev/null" \
    < "${REPO_ROOT}/custom-mods/chat-typing-indicator/build/chat-typing-indicator-1.0.0.jar"
fi

echo "==> Step 3: Uploading MC configs, EasyAuth hardening, scripts, and systemd units..."
ssh "${SSH_HOST}" "sudo tee /home/mc/server/eula.txt >/dev/null" <<< "eula=true"

sed \
  -e "s|REPLACE_WITH_STRONG_RCON_PASSWORD|${RCON_PASSWORD}|g" \
  -e "s|^motd=.*|motd=${MC_MOTD:-Debian-x86 Survival (Fabric 26.4.1)}|" \
  "${REPO_ROOT}/debian-x86/mc/server.properties.example" \
  | ssh "${SSH_HOST}" "sudo tee /home/mc/server/server.properties >/dev/null"

printf 'RCON_HOST=127.0.0.1\nRCON_PORT=25575\nRCON_PASSWORD=%s\n' "${RCON_PASSWORD}" \
  | ssh "${SSH_HOST}" "sudo tee /home/mc/server/.rcon_env >/dev/null"

ssh "${SSH_HOST}" "sudo tee /home/mc/server/start.sh >/dev/null" < "${REPO_ROOT}/debian-x86/mc/start.sh"
ssh "${SSH_HOST}" "sudo tee /home/mc/server/stop.sh >/dev/null" < "${REPO_ROOT}/debian-x86/mc/stop.sh"
ssh "${SSH_HOST}" "sudo tee /home/mc/server/mc-cmd.sh >/dev/null" < "${REPO_ROOT}/debian-x86/mc/mc-cmd.sh"
ssh "${SSH_HOST}" "sudo tee /home/mc/server/mc-whitelist.py >/dev/null" < "${REPO_ROOT}/debian-x86/mc/mc-whitelist.py"
ssh "${SSH_HOST}" "sudo tee /home/mc/server/setup-lp-tp.sh >/dev/null" < "${REPO_ROOT}/debian-x86/mc/setup-lp-tp.sh"
ssh "${SSH_HOST}" "sudo tee /home/mc/backup.sh >/dev/null" < "${REPO_ROOT}/debian-x86/mc/backup.sh"
ssh "${SSH_HOST}" "sudo tee /home/mc/mc-preflight.py >/dev/null" < "${REPO_ROOT}/debian-x86/mc/mc-preflight.py"
ssh "${SSH_HOST}" "sudo tee /home/mc/mc-snapshot.py >/dev/null" < "${REPO_ROOT}/debian-x86/mc/mc-snapshot.py"
ssh "${SSH_HOST}" "sudo tee /home/mc/nightly-pregen.py >/dev/null" < "${REPO_ROOT}/debian-x86/mc/nightly-pregen.py"
ssh "${SSH_HOST}" "sudo tee /home/mc/server/config/EasyAuth/main.conf >/dev/null" < "${REPO_ROOT}/debian-x86/mc/easyauth/main.conf"
ssh "${SSH_HOST}" "sudo tee /home/mc/server/config/EasyAuth/extended.conf >/dev/null" < "${REPO_ROOT}/debian-x86/mc/easyauth/extended.conf"
ssh "${SSH_HOST}" "sudo tee /home/mc/server/config/easyauth-trusted-subnets.properties >/dev/null" < "${REPO_ROOT}/debian-x86/mc/easyauth-trusted-subnets.properties"
ssh "${SSH_HOST}" "sudo tee /home/mc/server/config/skinrestorer/config.json >/dev/null" < "${REPO_ROOT}/debian-x86/mc/skinrestorer/config.json"
ssh "${SSH_HOST}" "sudo tee /home/mc/server/config/Veinminer/settings.json >/dev/null" < "${REPO_ROOT}/debian-x86/mc/veinminer/settings.json"
ssh "${SSH_HOST}" "sudo tee /home/mc/server/config/xaero/lib/common.cfg >/dev/null" < "${REPO_ROOT}/debian-x86/mc/xaero/lib-common.cfg"
ssh "${SSH_HOST}" "sudo tee /home/mc/server/config/xaero/world-map/common.cfg >/dev/null" < "${REPO_ROOT}/debian-x86/mc/xaero/world-map-common.cfg"
ssh "${SSH_HOST}" "sudo tee /home/mc/server/config/xaero/minimap/common.cfg >/dev/null" < "${REPO_ROOT}/debian-x86/mc/xaero/minimap-common.cfg"
ssh "${SSH_HOST}" "sudo tee /home/mc/server/config/server_waypoint/config.json >/dev/null" < "${REPO_ROOT}/debian-x86/mc/server-waypoint/config.json"
ssh "${SSH_HOST}" "sudo tee /home/mc/server/config/mapsyncer-server.properties >/dev/null" < "${REPO_ROOT}/debian-x86/mc/mapsyncer-server.properties"
ssh "${SSH_HOST}" "sudo tee /home/mc/server/config/servercore/config.yml >/dev/null" < "${REPO_ROOT}/debian-x86/mc/servercore/config.yml"
ssh "${SSH_HOST}" "sudo tee /home/mc/server/config/servercore/optimizations.yml >/dev/null" < "${REPO_ROOT}/debian-x86/mc/servercore/optimizations.yml"
ssh "${SSH_HOST}" "sudo tee /home/mc/server/config/servux.json >/dev/null" < "${REPO_ROOT}/debian-x86/mc/servux.json"
ssh "${SSH_HOST}" "sudo tee /home/mc/server/config/styled-nicknames.json >/dev/null" < "${REPO_ROOT}/debian-x86/mc/styled-nicknames.json"
ssh "${SSH_HOST}" "sudo mkdir -p /home/mc/server/config/tab && sudo tee /home/mc/server/config/tab/config.yml >/dev/null" < "${REPO_ROOT}/debian-x86/mc/tab/config.yml"
ssh "${SSH_HOST}" "sudo tee /home/mc/server/config/tab/groups.yml >/dev/null" < "${REPO_ROOT}/debian-x86/mc/tab/groups.yml"
ssh "${SSH_HOST}" "sudo mkdir -p /home/mc/server/automodpack && sudo tee /home/mc/server/automodpack/server.toml >/dev/null" < "${REPO_ROOT}/debian-x86/mc/automodpack/server.toml"
ssh "${SSH_HOST}" "sudo mkdir -p /home/mc/server/world && sudo tee /home/mc/server/world/carpet.conf >/dev/null" < "${REPO_ROOT}/debian-x86/mc/carpet.conf"

if [ -d "${REPO_ROOT}/debian-x86/mc/datapacks" ]; then
  ssh "${SSH_HOST}" "sudo mkdir -p /home/mc/server/world/datapacks"
  COPYFILE_DISABLE=1 tar -C "${REPO_ROOT}/debian-x86/mc/datapacks" -czf - . \
    | ssh "${SSH_HOST}" "sudo tar --no-same-owner -xzf - -C /home/mc/server/world/datapacks"
fi

echo "==> Step 4: Installing frpc v${FRP_VERSION} and frpc.toml..."
ssh "${SSH_HOST}" "sudo bash -s" <<EOF
set -euo pipefail
TMPDIR=\$(mktemp -d)
trap 'rm -rf "\$TMPDIR"' EXIT
curl -fsSL "https://github.com/fatedier/frp/releases/download/v${FRP_VERSION}/frp_${FRP_VERSION}_linux_amd64.tar.gz" -o "\${TMPDIR}/frp.tar.gz"
tar -xzf "\${TMPDIR}/frp.tar.gz" -C "\${TMPDIR}"
install -o mc -g mc -m 0755 "\${TMPDIR}/frp_${FRP_VERSION}_linux_amd64/frpc" /home/mc/frp/frpc
EOF

sed \
  -e "s|YOUR_BEIJING_PUBLIC_IP|${FRP_SERVER_ADDR}|g" \
  -e "s/^serverPort = .*/serverPort = ${FRP_SERVER_PORT}/" \
  -e "s|REPLACE_WITH_STRONG_FRP_TOKEN|${FRP_AUTH_TOKEN}|g" \
  -e "s/^remotePort = .*/remotePort = ${MC_PUBLIC_PORT}/" \
  "${REPO_ROOT}/debian-x86/frp/frpc.toml.example" \
  | ssh "${SSH_HOST}" "sudo tee /home/mc/frp/frpc.toml >/dev/null"

for unit in mc-server.service frpc-mc.service mc-backup.service mc-backup.timer mc-snapshot.service mc-snapshot.timer mc-pregen.service mc-pregen.timer; do
  ssh "${SSH_HOST}" "sudo tee /etc/systemd/system/${unit} >/dev/null" < "${REPO_ROOT}/debian-x86/systemd/${unit}"
done

echo "==> Step 5: Fixing permissions and starting services..."
ssh "${SSH_HOST}" 'sudo bash -s' <<'EOF'
set -euo pipefail
chown -R mc:mc /home/mc
chmod 640 /home/mc/server/server.properties /home/mc/server/.rcon_env /home/mc/frp/frpc.toml
chmod 750 /home/mc/server/start.sh /home/mc/server/stop.sh /home/mc/backup.sh /home/mc/mc-preflight.py /home/mc/mc-snapshot.py /home/mc/nightly-pregen.py /home/mc/server/setup-lp-tp.sh
chmod 755 /home/mc/server/mc-cmd.sh /home/mc/server/mc-whitelist.py
cat > /usr/local/bin/mc-whitelist <<'WRAP'
#!/usr/bin/env bash
set -euo pipefail
if [ "$(id -un)" = "mc" ]; then
  exec /home/mc/server/mc-whitelist.py "$@"
else
  exec sudo -u mc /home/mc/server/mc-whitelist.py "$@"
fi
WRAP
chmod 755 /usr/local/bin/mc-whitelist
cat > /usr/local/bin/mc-snapshot <<'WRAP'
#!/usr/bin/env bash
set -euo pipefail
if [ "${1:-}" = "restore" ]; then
  exec /home/mc/mc-snapshot.py "$@"
elif [ "$(id -un)" = "mc" ]; then
  exec /home/mc/mc-snapshot.py "$@"
else
  exec sudo -u mc /home/mc/mc-snapshot.py "$@"
fi
WRAP
chmod 755 /usr/local/bin/mc-snapshot
systemctl daemon-reload
systemctl enable --now mc-server.service frpc-mc.service mc-backup.timer mc-snapshot.timer mc-pregen.timer
systemctl is-active mc-server.service frpc-mc.service mc-backup.timer mc-snapshot.timer mc-pregen.timer
EOF

echo "==> Step 6: Applying Distant Horizons tuning once DistantHorizons.toml is generated..."
ssh "${SSH_HOST}" 'for i in $(seq 1 45); do [ -f /home/mc/server/config/DistantHorizons.toml ] && break; sleep 1; done'
ssh "${SSH_HOST}" "sudo -u mc python3 - /home/mc/server/config/DistantHorizons.toml" < "${REPO_ROOT}/scripts/configure-dh.py"
ssh "${SSH_HOST}" "sudo systemctl restart mc-server.service"

echo "==> debian-x86 deployment complete."
