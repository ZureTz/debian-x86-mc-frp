#!/usr/bin/env bash
set -euo pipefail

# Idempotent LuckPerms + Vanilla Permissions setup:
# - Grants non-OP players (group 'default') safe self-/tp and same/cross-dimension
#   map teleport (/tp @s x y z, /tp <player>, /execute in <dim> run tp @s x y z).
# - Denies selecting non-player entities (@e), force-teleporting other players,
#   and non-dimension /execute subcommands (as/at/store/summon/if/unless/etc.).
# - Creates high-weight 'admin' group so OP players keep unrestricted privileges.

MC_CMD="/home/mc/server/mc-cmd.sh"
if [ "$#" -gt 0 ]; then
  ADMIN_USERS=("$@")
else
  ADMIN_USERS=("Trozure" "zuretz")
fi

run_lp() {
  "${MC_CMD}" "lp $*"
  sleep 0.3
}

echo "==> Configuring default group (/tp + map teleport)..."
run_lp "group default permission set minecraft.command.tp true"
run_lp "group default permission set minecraft.command.teleport true"
run_lp "group default permission set minecraft.commands.entity_selectors true"
run_lp "group default permission set minecraft.selector true"

# Restrict selectors: allow self + player destination, deny @e entities and force-moving other players
run_lp "group default permission set minecraft.selector.entity.* false"
run_lp "group default permission set minecraft.selector.player.teleport.targets.* false"
run_lp "group default permission set minecraft.selector.player.tp.targets.* false"

# Allow Xaero's World Map cross-dimension waypoint teleport (/execute in <dim> run tp @s x y z)
# while denying all other /execute sub-nodes (and inner commands still enforce player permissions)
run_lp "group default permission set minecraft.command.execute true"
for sub in align anchored as at facing if on positioned rotated store summon unless; do
  run_lp "group default permission set minecraft.command.execute.${sub} false"
done

echo "==> Configuring default group (Servux survival read/easy-place nodes; paste/tasks/admin restricted)..."
# Fabric Permission API v1 -> LuckPerms maps Identifier("servux", path) to "servux.<path>"
run_lp "group default permission set servux.main.easy_place true"
run_lp "group default permission set servux.litematic_data.data_provider true"
run_lp "group default permission set servux.hud_data.data_provider true"
run_lp "group default permission set servux.hud_data.seed true"
run_lp "group default permission set servux.structure_bounding_boxes.data_provider true"
run_lp "group default permission set servux.entity_data.data_provider true"
run_lp "group default permission set servux.entity_data.nbt_query_override true"
run_lp "group default permission set servux.tweaks_data.data_provider true"

echo "==> Configuring default group (Styled Nicknames self-nick & realname lookup)..."
run_lp "group default permission set stylednicknames.use true"
run_lp "group default permission set stylednicknames.realname true"

echo "==> Configuring admin group (weight 100) for OP user(s): ${ADMIN_USERS[*]}..."
run_lp "creategroup admin" || true
run_lp "group admin setweight 100"
run_lp "group admin permission set minecraft.command.* true"
run_lp "group admin permission set minecraft.commands.entity_selectors true"
run_lp "group admin permission set minecraft.selector true"
run_lp "group admin permission set minecraft.selector.* true"
run_lp "group admin permission set minecraft.selector.entity.* true"
run_lp "group admin permission set minecraft.selector.player.teleport.targets.* true"
run_lp "group admin permission set minecraft.selector.player.tp.targets.* true"
for sub in align anchored as at facing if on positioned rotated store summon unless; do
  run_lp "group admin permission set minecraft.command.execute.${sub} true"
done
run_lp "group admin permission set luckperms.* true"
run_lp "group admin permission set servux.* true"
run_lp "group admin permission set stylednicknames.* true"
run_lp "group admin permission set tab.admin true"
for ADMIN_USER in "${ADMIN_USERS[@]}"; do
  [ -n "${ADMIN_USER}" ] || continue
  ADMIN_UUID=$(python3 -c 'import hashlib,sys,uuid; h=bytearray(hashlib.md5(("OfflinePlayer:"+sys.argv[1]).encode()).digest()); h[6]=(h[6]&0x0f)|0x30; h[8]=(h[8]&0x3f)|0x80; print(uuid.UUID(bytes=bytes(h)))' "${ADMIN_USER}")
  run_lp "user ${ADMIN_UUID} parent add admin"
done

echo "==> LuckPerms teleport permissions configured."
