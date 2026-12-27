#!/usr/bin/env python3
"""Fast offline-safe Minecraft whitelist & OP CLI for debian-x86.

Always computes exact OfflinePlayer:<name> UUID v3 (matching online-mode=false)
so colliding Mojang premium usernames (e.g. Alex, Steve) are never locked out.
"""
import argparse
import hashlib
import json
import os
import re
import subprocess
import sys
import uuid

SERVER_DIR = "/home/mc/server"
WHITELIST_FILE = os.path.join(SERVER_DIR, "whitelist.json")
OPS_FILE = os.path.join(SERVER_DIR, "ops.json")
MC_CMD = os.path.join(SERVER_DIR, "mc-cmd.sh")
USERNAME_RE = re.compile(r"^[A-Za-z0-9_]{3,16}$")


def offline_uuid(name: str) -> str:
    h = bytearray(hashlib.md5(("OfflinePlayer:" + name).encode("utf-8")).digest())
    h[6] = (h[6] & 0x0F) | 0x30
    h[8] = (h[8] & 0x3F) | 0x80
    return str(uuid.UUID(bytes=bytes(h)))


def validate_name(name: str) -> None:
    if not USERNAME_RE.match(name):
        raise SystemExit(
            f"Invalid Minecraft username {name!r}: must be 3-16 chars of A-Z, a-z, 0-9, _"
        )


def load_json_list(path: str) -> list:
    if not os.path.exists(path):
        return []
    with open(path, "r", encoding="utf-8") as f:
        data = json.load(f)
    return data if isinstance(data, list) else []


def save_json_list(path: str, data: list) -> None:
    tmp = path + ".tmp"
    with open(tmp, "w", encoding="utf-8") as f:
        json.dump(data, f, indent=2)
        f.write("\n")
    os.chmod(tmp, 0o644)
    os.replace(tmp, path)


def run_rcon(cmd: str) -> str:
    proc = subprocess.run([MC_CMD, cmd], capture_output=True, text=True, timeout=15)
    if proc.returncode != 0:
        raise RuntimeError(proc.stderr.strip() or f"mc-cmd exited {proc.returncode}")
    return proc.stdout.strip()


def reload_whitelist_if_running() -> None:
    if subprocess.run(["systemctl", "is-active", "--quiet", "mc-server.service"]).returncode == 0:
        out = run_rcon("whitelist reload")
        print(f"RCON: {out}")
    else:
        print("Note: mc-server.service is not running; changes will apply on next start.")


def get_online_players() -> set:
    if subprocess.run(["systemctl", "is-active", "--quiet", "mc-server.service"]).returncode != 0:
        return set()
    try:
        out = run_rcon("list")
    except Exception:
        return set()
    if ":" not in out:
        return set()
    tail = out.split(":", 1)[1].strip()
    if not tail:
        return set()
    return {p.strip() for p in tail.split(",") if p.strip()}


def set_op_entry(name: str, level: int = 4) -> bool:
    ops = load_json_list(OPS_FILE)
    uid = offline_uuid(name)
    for e in ops:
        if e.get("name") == name:
            if e.get("uuid") == uid and e.get("level") == level:
                return False
            e["uuid"] = uid
            e["level"] = level
            save_json_list(OPS_FILE, ops)
            return True
    ops.append({
        "uuid": uid,
        "name": name,
        "level": level,
        "bypassesPlayerLimit": False,
    })
    save_json_list(OPS_FILE, ops)
    return True


def cmd_list(_args) -> int:
    wl = load_json_list(WHITELIST_FILE)
    ops = {e["name"]: e.get("level", 4) for e in load_json_list(OPS_FILE) if "name" in e}
    online = get_online_players()
    if not wl:
        print("Whitelist is empty.")
        return 0
    print(f"{'NAME':<18} {'OFFLINE UUID':<38} {'OP':<6} {'STATUS'}")
    print("-" * 74)
    for e in sorted(wl, key=lambda x: x.get("name", "").lower()):
        name = e.get("name", "")
        uid = e.get("uuid", "")
        expected = offline_uuid(name) if name else ""
        uid_note = uid if uid == expected else f"{uid} (!MISMATCH)"
        op_str = f"L{ops[name]}" if name in ops else "-"
        st = "ONLINE" if name in online else "offline"
        print(f"{name:<18} {uid_note:<38} {op_str:<6} {st}")
    print(f"\nTotal: {len(wl)} whitelisted, {len(online)} online")
    return 0


def cmd_add(args) -> int:
    wl = load_json_list(WHITELIST_FILE)
    changed = False
    op_changed = False
    for name in args.names:
        validate_name(name)
        uid = offline_uuid(name)
        exact = [e for e in wl if e.get("name") == name]
        case_other = [e for e in wl if e.get("name", "").lower() == name.lower() and e.get("name") != name]
        if case_other:
            print(f"WARN: case-different entry already exists: {[e['name'] for e in case_other]} (offline mode is case-sensitive)")
        if exact:
            if exact[0].get("uuid") != uid:
                old = exact[0].get("uuid")
                exact[0]["uuid"] = uid
                changed = True
                print(f"FIXED {name}: {old} -> {uid}")
            else:
                print(f"EXISTS {name} ({uid})")
        else:
            wl.append({"uuid": uid, "name": name})
            changed = True
            print(f"ADDED {name} ({uid})")
        if args.op:
            if set_op_entry(name, args.op_level):
                op_changed = True
                print(f"OP {name} (level {args.op_level})")

    if changed:
        save_json_list(WHITELIST_FILE, wl)
        reload_whitelist_if_running()
    if op_changed and subprocess.run(["systemctl", "is-active", "--quiet", "mc-server.service"]).returncode == 0:
        for name in args.names:
            try:
                run_rcon(f"op {name}")
                set_op_entry(name, args.op_level)
            except Exception as exc:
                print(f"WARN: RCON op {name} failed: {exc}")
    return 0


def cmd_remove(args) -> int:
    wl = load_json_list(WHITELIST_FILE)
    targets = set(args.names)
    new_wl = []
    removed = []
    for e in wl:
        if e.get("name") in targets:
            removed.append(e["name"])
        else:
            new_wl.append(e)
    for name in args.names:
        if name not in removed:
            print(f"NOT FOUND: {name}")
    if removed:
        save_json_list(WHITELIST_FILE, new_wl)
        print(f"REMOVED: {', '.join(removed)}")
        reload_whitelist_if_running()
    return 0


def cmd_op(args) -> int:
    for name in args.names:
        validate_name(name)
        set_op_entry(name, args.level)
        if subprocess.run(["systemctl", "is-active", "--quiet", "mc-server.service"]).returncode == 0:
            try:
                run_rcon(f"op {name}")
                set_op_entry(name, args.level)
            except Exception as exc:
                print(f"WARN: RCON op {name} failed: {exc}")
        print(f"OP set: {name} (level {args.level}, uuid={offline_uuid(name)})")
    return 0


def cmd_deop(args) -> int:
    ops = load_json_list(OPS_FILE)
    targets = set(args.names)
    new_ops = [e for e in ops if e.get("name") not in targets]
    save_json_list(OPS_FILE, new_ops)
    if subprocess.run(["systemctl", "is-active", "--quiet", "mc-server.service"]).returncode == 0:
        for name in args.names:
            try:
                out = run_rcon(f"deop {name}")
                if out:
                    print(f"RCON: {out}")
            except Exception as exc:
                print(f"WARN: RCON deop {name} failed: {exc}")
    print(f"DEOP done: {', '.join(args.names)}")
    return 0


def cmd_sync(_args) -> int:
    wl = load_json_list(WHITELIST_FILE)
    wl_fixed = 0
    for e in wl:
        name = e.get("name", "")
        if not name:
            continue
        expected = offline_uuid(name)
        if e.get("uuid") != expected:
            print(f"WHITELIST FIX {name}: {e.get('uuid')} -> {expected}")
            e["uuid"] = expected
            wl_fixed += 1
    if wl_fixed:
        save_json_list(WHITELIST_FILE, wl)
        reload_whitelist_if_running()

    ops = load_json_list(OPS_FILE)
    ops_fixed = 0
    for e in ops:
        name = e.get("name", "")
        if not name:
            continue
        expected = offline_uuid(name)
        if e.get("uuid") != expected:
            print(f"OPS FIX {name}: {e.get('uuid')} -> {expected}")
            e["uuid"] = expected
            ops_fixed += 1
    if ops_fixed:
        save_json_list(OPS_FILE, ops)

    if wl_fixed == 0 and ops_fixed == 0:
        print("OK: All whitelist.json and ops.json entries match OfflinePlayer UUID v3.")
    return 0


def cmd_reset_pw(args) -> int:
    for name in args.names:
        validate_name(name)
        out = run_rcon(f"auth unregister {name}")
        print(f"{name}: {out or 'unregistered (player can /register again)'}")
    return 0


def main() -> int:
    parser = argparse.ArgumentParser(
        prog="mc-whitelist",
        description="Offline-safe Minecraft whitelist, OP, and EasyAuth helper CLI",
    )
    sub = parser.add_subparsers(dest="action", required=True)

    p_list = sub.add_parser("list", aliases=["ls"], help="List whitelisted players, UUIDs, OP and online status")
    p_list.set_defaults(func=cmd_list)

    p_add = sub.add_parser("add", help="Add one or more players with exact OfflinePlayer UUID v3")
    p_add.add_argument("names", nargs="+", help="Case-sensitive player username(s)")
    p_add.add_argument("--op", action="store_true", help="Also grant operator privileges")
    p_add.add_argument("--op-level", type=int, default=4, choices=[1, 2, 3, 4], help="OP level (default: 4)")
    p_add.set_defaults(func=cmd_add)

    p_rm = sub.add_parser("remove", aliases=["rm", "del"], help="Remove one or more players from whitelist")
    p_rm.add_argument("names", nargs="+", help="Player username(s) to remove")
    p_rm.set_defaults(func=cmd_remove)

    p_op = sub.add_parser("op", help="Grant OP with exact OfflinePlayer UUID v3")
    p_op.add_argument("names", nargs="+")
    p_op.add_argument("--level", type=int, default=4, choices=[1, 2, 3, 4])
    p_op.set_defaults(func=cmd_op)

    p_deop = sub.add_parser("deop", help="Revoke OP privileges")
    p_deop.add_argument("names", nargs="+")
    p_deop.set_defaults(func=cmd_deop)

    p_sync = sub.add_parser("sync", help="Audit and fix any non-offline UUIDs in whitelist.json and ops.json")
    p_sync.set_defaults(func=cmd_sync)

    p_pw = sub.add_parser("reset-pw", help="Reset a player's EasyAuth password (auth unregister)")
    p_pw.add_argument("names", nargs="+")
    p_pw.set_defaults(func=cmd_reset_pw)

    args = parser.parse_args()
    return args.func(args)


if __name__ == "__main__":
    sys.exit(main())
