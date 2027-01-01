#!/usr/bin/env python3
"""Smart 30-min hardlink incremental snapshot manager and restore CLI for MC server."""
import argparse
import fcntl
import gzip
import json
import os
import re
import shutil
import sqlite3
import subprocess
import sys
import time
from pathlib import Path

SERVER_DIR = Path(os.environ.get("MC_SERVER_DIR", "/home/mc/server"))
SNAP_DIR = Path(os.environ.get("MC_SNAPSHOT_DIR", "/home/mc/snapshots"))
MC_CMD = Path(os.environ.get("MC_CMD_PATH", "/home/mc/server/mc-cmd.sh"))
KEEP_COUNT = int(os.environ.get("MC_SNAPSHOT_KEEP", "48"))
MIN_FREE_GIB = float(os.environ.get("MC_SNAPSHOT_MIN_FREE_GIB", "15"))

ITEMS = [
    "world",
    "whitelist.json",
    "ops.json",
    "banned-players.json",
    "banned-ips.json",
    "server.properties",
    "config",
    "EasyAuth",
    "mods/luckperms",
    "syncmatics",
    "automodpack/credentials",
    "automodpack/server.toml",
]

EXCLUDED_NAMES = {
    "DistantHorizons.sqlite",
    "DistantHorizons.sqlite-wal",
    "DistantHorizons.sqlite-shm",
    "session.lock",
}

EXCLUDED_SUFFIXES = (".sqlite-wal", ".sqlite-shm", ".db-wal", ".db-shm")
SQLITE_SUFFIXES = (".sqlite",)
SQLITE_EXACT_NAMES = {"easyauth.db"}


def log(msg: str) -> None:
    print(f"[SNAPSHOT] {msg}", flush=True)


def is_server_running() -> bool:
    r = subprocess.run(
        ["pgrep", "-u", "mc", "-f", "fabric-server-launch.jar"],
        stdout=subprocess.DEVNULL,
        stderr=subprocess.DEVNULL,
    )
    return r.returncode == 0


def rcon(cmd: str) -> str:
    try:
        out = subprocess.check_output(
            [str(MC_CMD), cmd], stderr=subprocess.STDOUT, timeout=20
        )
        return out.decode("utf-8", errors="replace").strip()
    except Exception as exc:
        log(f"WARN: RCON '{cmd}' failed: {exc}")
        return ""


def get_online_count() -> int:
    if not is_server_running():
        return 0
    out = rcon("list")
    m = re.search(r"There are (\d+) of a max", out)
    return int(m.group(1)) if m else 0


def list_snapshots() -> list[Path]:
    if not SNAP_DIR.is_dir():
        return []
    snaps = [p for p in SNAP_DIR.iterdir() if p.is_dir() and p.name.startswith("snap-")]
    snaps.sort(key=lambda p: p.name, reverse=True)
    return snaps


def get_last_snap_unix_ts() -> float:
    snaps = list_snapshots()
    if not snaps:
        return 0.0
    meta = snaps[0] / ".meta.json"
    if meta.is_file():
        try:
            return float(json.loads(meta.read_text(encoding="utf-8")).get("unix_ts", 0.0))
        except Exception:
            pass
    return snaps[0].stat().st_mtime


def detect_activity_since(since_ts: float) -> tuple[bool, str]:
    online = get_online_count()
    if online > 0:
        return True, f"{online} player(s) currently online"

    # Check player data/stats/advancements, EasyAuth DB, whitelist, ops for changes since last snapshot
    watch_paths = [
        SERVER_DIR / "world" / "players",
        SERVER_DIR / "EasyAuth" / "easyauth.db",
        SERVER_DIR / "whitelist.json",
        SERVER_DIR / "ops.json",
        SERVER_DIR / "syncmatics",
    ]
    newest_mtime = 0.0
    newest_path = ""
    for wp in watch_paths:
        if wp.is_file():
            mt = wp.stat().st_mtime
            if mt > newest_mtime:
                newest_mtime = mt
                newest_path = str(wp.relative_to(SERVER_DIR))
        elif wp.is_dir():
            for root, _, files in os.walk(wp):
                for fn in files:
                    p = Path(root) / fn
                    try:
                        mt = p.stat().st_mtime
                    except FileNotFoundError:
                        continue
                    if mt > newest_mtime:
                        newest_mtime = mt
                        newest_path = str(p.relative_to(SERVER_DIR))

    if newest_mtime > since_ts:
        return True, f"activity detected ({newest_path} modified)"
    return False, "no player activity since last snapshot"


def is_excluded(name: str) -> bool:
    return name in EXCLUDED_NAMES or name.endswith(EXCLUDED_SUFFIXES)


def is_sqlite_file(path: Path) -> bool:
    return path.name in SQLITE_EXACT_NAMES or path.name.endswith(SQLITE_SUFFIXES)


def copy_sqlite_hot(src: Path, dst: Path) -> None:
    dst.parent.mkdir(parents=True, exist_ok=True)
    try:
        src_conn = sqlite3.connect(f"file:{src}?mode=ro", uri=True, timeout=10)
        dst_conn = sqlite3.connect(str(dst))
        try:
            src_conn.backup(dst_conn)
        finally:
            dst_conn.close()
            src_conn.close()
        st = src.stat()
        os.utime(dst, ns=(st.st_atime_ns, st.st_mtime_ns))
    except Exception:
        if dst.exists():
            dst.unlink()
        shutil.copy2(src, dst)


def validate_level_dat(path: Path) -> bool:
    if not path.is_file() or path.stat().st_size < 16:
        return False
    try:
        with gzip.open(path, "rb") as gz:
            data = gz.read()
        return len(data) >= 8 and data[0] == 0x0A
    except Exception:
        return False


def is_backup_running() -> bool:
    r = subprocess.run(
        ["systemctl", "is-active", "--quiet", "mc-backup.service"],
        stdout=subprocess.DEVNULL,
        stderr=subprocess.DEVNULL,
    )
    return r.returncode == 0


def cmd_run(force: bool) -> int:
    if not (SERVER_DIR / "world").is_dir():
        log("World directory does not exist yet; skipping.")
        return 0

    if is_backup_running():
        log("mc-backup.service is active; skipping snapshot to avoid save-off overlap.")
        return 0

    SNAP_DIR.mkdir(parents=True, exist_ok=True)
    lock_file = open(SNAP_DIR / ".snapshot.lock", "w")
    try:
        fcntl.flock(lock_file, fcntl.LOCK_EX | fcntl.LOCK_NB)
    except BlockingIOError:
        log("Another snapshot is already running; skipping.")
        return 0

    try:
        free_gib = shutil.disk_usage(SNAP_DIR).free / (1024 ** 3)
        if free_gib < MIN_FREE_GIB:
            log(f"WARN: Only {free_gib:.1f} GiB free (< {MIN_FREE_GIB:.0f} GiB threshold); skipping snapshot.")
            return 0

        snaps = list_snapshots()
        prev_snap = snaps[0] if snaps else None
        last_ts = get_last_snap_unix_ts()

        if force:
            reason = "forced"
        elif prev_snap is None:
            reason = "initial baseline"
        else:
            active, reason = detect_activity_since(last_ts)
            if not active:
                log(f"Skipped ({reason}).")
                return 0

        t0 = time.monotonic()
        ts_str = time.strftime("%Y%m%d-%H%M%S")
        tmp_dir = SNAP_DIR / f".tmp-{ts_str}"
        final_dir = SNAP_DIR / f"snap-{ts_str}"
        tmp_dir.mkdir(parents=True, exist_ok=False)

        running = is_server_running()
        save_disabled = False
        copied_files = 0
        linked_files = 0
        copied_bytes = 0

        try:
            if running:
                rcon("save-off")
                save_disabled = True
                rcon("save-all flush")
                time.sleep(2)

            for rel_item in ITEMS:
                src_root = SERVER_DIR / rel_item
                if not src_root.exists():
                    continue
                if src_root.is_file():
                    file_list = [src_root]
                else:
                    file_list = []
                    for dirpath, dirnames, filenames in os.walk(src_root):
                        dirnames[:] = [d for d in dirnames if not is_excluded(d)]
                        for fn in filenames:
                            if not is_excluded(fn):
                                file_list.append(Path(dirpath) / fn)

                for src_path in file_list:
                    rel_path = src_path.relative_to(SERVER_DIR)
                    dst_path = tmp_dir / rel_path
                    dst_path.parent.mkdir(parents=True, exist_ok=True)
                    try:
                        st = src_path.stat()
                    except FileNotFoundError:
                        continue

                    linked = False
                    if prev_snap is not None:
                        prev_path = prev_snap / rel_path
                        try:
                            if prev_path.is_file():
                                pst = prev_path.stat()
                                # For SQLite, also verify no live -wal file exists before hardlinking
                                wal_exists = is_sqlite_file(src_path) and Path(str(src_path) + "-wal").exists()
                                if (not wal_exists) and pst.st_size == st.st_size and pst.st_mtime_ns == st.st_mtime_ns:
                                    os.link(prev_path, dst_path)
                                    linked = True
                                    linked_files += 1
                        except OSError:
                            linked = False

                    if not linked:
                        if is_sqlite_file(src_path):
                            copy_sqlite_hot(src_path, dst_path)
                        else:
                            try:
                                shutil.copy2(src_path, dst_path)
                            except FileNotFoundError:
                                continue
                        copied_files += 1
                        copied_bytes += st.st_size
        finally:
            if save_disabled:
                rcon("save-on")

        # Sanity-check world/level.dat in snapshot before promoting
        snap_level = tmp_dir / "world" / "level.dat"
        if snap_level.exists() and not validate_level_dat(snap_level):
            shutil.rmtree(tmp_dir, ignore_errors=True)
            log("ERROR: Captured world/level.dat failed validation; discarded temporary snapshot.")
            return 1

        duration = round(time.monotonic() - t0, 2)
        meta = {
            "name": final_dir.name,
            "timestamp": ts_str,
            "unix_ts": time.time(),
            "reason": reason,
            "copied_files": copied_files,
            "linked_files": linked_files,
            "copied_bytes": copied_bytes,
            "duration_sec": duration,
        }
        (tmp_dir / ".meta.json").write_text(json.dumps(meta, indent=2) + "\n", encoding="utf-8")

        os.replace(tmp_dir, final_dir)
        tmp_link = SNAP_DIR / f".latest.tmp.{os.getpid()}"
        if tmp_link.exists() or tmp_link.is_symlink():
            tmp_link.unlink()
        os.symlink(final_dir.name, tmp_link)
        os.replace(tmp_link, SNAP_DIR / "latest")
        os.sync()

        # Prune old snapshots beyond KEEP_COUNT
        all_snaps = list_snapshots()
        pruned = 0
        for old in all_snaps[KEEP_COUNT:]:
            shutil.rmtree(old, ignore_errors=True)
            pruned += 1

        log(
            f"Created {final_dir.name} ({reason}) in {duration}s: "
            f"copied={copied_files} ({copied_bytes / (1024*1024):.2f} MiB), "
            f"hardlinked={linked_files}, kept={min(len(all_snaps), KEEP_COUNT)}, pruned={pruned}"
        )
        return 0
    except Exception:
        # Clean up any leftover .tmp-* on failure
        for p in SNAP_DIR.glob(".tmp-*"):
            shutil.rmtree(p, ignore_errors=True)
        raise
    finally:
        fcntl.flock(lock_file, fcntl.LOCK_UN)
        lock_file.close()


def cmd_list() -> int:
    snaps = list_snapshots()
    if not snaps:
        print("No snapshots found in", SNAP_DIR)
        return 0
    print(f"{'SNAPSHOT':<24} {'COPIED':>10} {'LINKED':>8} {'DELTA MiB':>10} {'TIME':>6}  REASON")
    print("-" * 82)
    for s in snaps:
        meta_file = s / ".meta.json"
        if meta_file.is_file():
            m = json.loads(meta_file.read_text(encoding="utf-8"))
            print(
                f"{s.name:<24} {m.get('copied_files', 0):>10} {m.get('linked_files', 0):>8} "
                f"{m.get('copied_bytes', 0) / (1024*1024):>10.2f} {m.get('duration_sec', 0):>5.1f}s  {m.get('reason', '')}"
            )
        else:
            print(f"{s.name:<24} (no metadata)")
    du = subprocess.check_output(["du", "-sh", str(SNAP_DIR)]).decode().split()[0]
    print("-" * 82)
    print(f"Total snapshots: {len(snaps)} (max kept: {KEEP_COUNT}) | Real disk usage (with hardlinks): {du}")
    return 0


def cmd_restore(target: str, stop_server: bool) -> int:
    snap_path = (SNAP_DIR / "latest").resolve() if target == "latest" else (SNAP_DIR / target)
    if not snap_path.is_dir() or not snap_path.name.startswith("snap-"):
        print(f"ERROR: Snapshot not found: {target}", file=sys.stderr)
        return 1

    if not validate_level_dat(snap_path / "world" / "level.dat"):
        print(f"ERROR: Snapshot {snap_path.name} has invalid world/level.dat; refusing restore.", file=sys.stderr)
        return 1

    if is_server_running():
        if not stop_server:
            print("ERROR: mc-server.service is running! Stop it first (`sudo systemctl stop mc-server`) or pass --stop-server.", file=sys.stderr)
            return 1
        if os.geteuid() != 0:
            print("ERROR: --stop-server requires root (run with sudo).", file=sys.stderr)
            return 1
        log("Stopping mc-server.service before restore...")
        subprocess.run(["systemctl", "stop", "mc-server.service"], check=True)

    # Save current world (excluding DH sqlite) as safety backup before overwriting
    ts_str = time.strftime("%Y%m%d-%H%M%S")
    pre_dir = SNAP_DIR / f"pre-restore-{ts_str}"
    pre_dir.mkdir(parents=True, exist_ok=True)
    log(f"Saving current state to {pre_dir} before restoring {snap_path.name}...")

    # Preserve DistantHorizons.sqlite* in place during world restore
    dh_preserved: list[tuple[Path, Path]] = []
    dh_stash = SNAP_DIR / f".dh-stash-{ts_str}"
    for p in (SERVER_DIR / "world").rglob("DistantHorizons.sqlite*"):
        rel = p.relative_to(SERVER_DIR)
        stash_dst = dh_stash / rel
        stash_dst.parent.mkdir(parents=True, exist_ok=True)
        shutil.move(str(p), str(stash_dst))
        dh_preserved.append((stash_dst, p))

    try:
        for rel_item in ITEMS:
            cur = SERVER_DIR / rel_item
            snap_item = snap_path / rel_item
            if cur.exists():
                backup_dst = pre_dir / rel_item
                backup_dst.parent.mkdir(parents=True, exist_ok=True)
                shutil.move(str(cur), str(backup_dst))
            if snap_item.exists():
                cur.parent.mkdir(parents=True, exist_ok=True)
                if snap_item.is_dir():
                    shutil.copytree(snap_item, cur)
                else:
                    shutil.copy2(snap_item, cur)
    finally:
        for stash_src, orig_dst in dh_preserved:
            orig_dst.parent.mkdir(parents=True, exist_ok=True)
            shutil.move(str(stash_src), str(orig_dst))
        if dh_stash.exists():
            shutil.rmtree(dh_stash, ignore_errors=True)

    if os.geteuid() == 0:
        subprocess.run(["chown", "-R", "mc:mc", str(SERVER_DIR), str(pre_dir)], check=True)

    os.sync()
    log(f"Restored {snap_path.name} successfully! Pre-restore backup saved at {pre_dir}.")
    log("Start server when ready: sudo systemctl start mc-server.service")
    return 0


def main() -> int:
    parser = argparse.ArgumentParser(description="Minecraft hardlink incremental snapshot manager")
    sub = parser.add_subparsers(dest="cmd", required=True)

    p_run = sub.add_parser("run", help="Take snapshot if players were active (or --force)")
    p_run.add_argument("--force", action="store_true", help="Take snapshot even if no player activity")

    sub.add_parser("now", help="Force an immediate snapshot now")
    sub.add_parser("list", help="List available snapshots")

    p_res = sub.add_parser("restore", help="Restore a snapshot into /home/mc/server")
    p_res.add_argument("target", help="Snapshot name (e.g. snap-20261229-033000) or 'latest'")
    p_res.add_argument("--stop-server", action="store_true", help="Stop mc-server.service automatically (requires root)")

    args = parser.parse_args()
    if args.cmd == "run":
        return cmd_run(force=args.force)
    if args.cmd == "now":
        return cmd_run(force=True)
    if args.cmd == "list":
        return cmd_list()
    if args.cmd == "restore":
        return cmd_restore(args.target, args.stop_server)
    return 1


if __name__ == "__main__":
    sys.exit(main())
