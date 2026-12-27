#!/usr/bin/env python3
"""Smart nightly Chunky pregeneration around player-explored areas.

Reads player NBT files (current position + bed/respawn anchor) and triggers Chunky
only when players have ventured close to or beyond previously pregenerated zones,
preventing runaway disk expansion. Aborts gracefully if a player joins, disk free
space drops below threshold, or the nightly runtime budget expires.
"""
import argparse
import glob
import gzip
import io
import json
import math
import os
import re
import shutil
import struct
import subprocess
import sys
import time
from datetime import datetime, timezone

SERVER_DIR = "/home/mc/server"
WORLD_DIR = os.path.join(SERVER_DIR, "world")
MC_CMD = os.path.join(SERVER_DIR, "mc-cmd.sh")
HISTORY_FILE = "/home/mc/pregen-history.json"
DISK_CHECK_PATH = "/home"

MIN_FREE_GIB = 30.0
MAX_RUNTIME_SEC = 90 * 60
MAX_TARGETS_PER_NIGHT = 2
POLL_INTERVAL_SEC = 30

DIM_RADIUS = {
    "minecraft:overworld": 2000,
    "minecraft:the_nether": 1000,
    "minecraft:the_end": 1500,
}


def log(msg):
    ts = datetime.now().strftime("%Y-%m-%d %H:%M:%S")
    print(f"[{ts}] {msg}", flush=True)


def run_mc_cmd(cmd):
    proc = subprocess.run(
        [MC_CMD, cmd],
        capture_output=True,
        text=True,
        timeout=20,
    )
    if proc.returncode != 0:
        raise RuntimeError(f"mc-cmd failed ({cmd}): {proc.stderr.strip()}")
    return proc.stdout.strip()


def online_player_count():
    out = run_mc_cmd("list")
    m = re.search(r"There are (\d+) of a max of \d+ players online", out)
    if not m:
        raise RuntimeError(f"Unexpected list output: {out!r}")
    return int(m.group(1))


def chunky_is_running():
    out = run_mc_cmd("chunky progress")
    return "No tasks running" not in out, out


def free_disk_gib(path=DISK_CHECK_PATH):
    usage = shutil.disk_usage(path)
    return usage.free / (1024 ** 3)


def read_str(buf):
    n = struct.unpack(">H", buf.read(2))[0]
    return buf.read(n).decode("utf-8", errors="replace")


def read_tag(buf, tid):
    if tid == 1:
        return struct.unpack(">b", buf.read(1))[0]
    if tid == 2:
        return struct.unpack(">h", buf.read(2))[0]
    if tid == 3:
        return struct.unpack(">i", buf.read(4))[0]
    if tid == 4:
        return struct.unpack(">q", buf.read(8))[0]
    if tid == 5:
        return struct.unpack(">f", buf.read(4))[0]
    if tid == 6:
        return struct.unpack(">d", buf.read(8))[0]
    if tid == 7:
        n = struct.unpack(">i", buf.read(4))[0]
        return buf.read(n)
    if tid == 8:
        return read_str(buf)
    if tid == 9:
        elem_id = struct.unpack(">b", buf.read(1))[0]
        n = struct.unpack(">i", buf.read(4))[0]
        return [read_tag(buf, elem_id) for _ in range(max(0, n))]
    if tid == 10:
        d = {}
        while True:
            cid = struct.unpack(">b", buf.read(1))[0]
            if cid == 0:
                break
            name = read_str(buf)
            d[name] = read_tag(buf, cid)
        return d
    if tid == 11:
        n = struct.unpack(">i", buf.read(4))[0]
        return list(struct.unpack(f">{n}i", buf.read(4 * n)))
    if tid == 12:
        n = struct.unpack(">i", buf.read(4))[0]
        return list(struct.unpack(f">{n}q", buf.read(8 * n)))
    raise ValueError(f"Unknown NBT tag {tid}")


def parse_nbt(path):
    with gzip.open(path, "rb") as f:
        buf = io.BytesIO(f.read())
    root_id = struct.unpack(">b", buf.read(1))[0]
    if root_id != 10:
        raise ValueError(f"Unexpected root NBT tag {root_id} in {path}")
    _ = read_str(buf)
    return read_tag(buf, 10)


def collect_player_anchors():
    anchors = []
    paths = sorted(
        set(
            glob.glob(os.path.join(WORLD_DIR, "players", "data", "*.dat"))
            + glob.glob(os.path.join(WORLD_DIR, "playerdata", "*.dat"))
        )
    )
    for path in paths:
        try:
            nbt = parse_nbt(path)
        except Exception as exc:
            log(f"WARN: failed to parse {path}: {exc}")
            continue

        dim = nbt.get("Dimension")
        pos = nbt.get("Pos")
        if isinstance(dim, str) and dim in DIM_RADIUS and isinstance(pos, list) and len(pos) >= 3:
            anchors.append((dim, int(round(pos[0])), int(round(pos[2])), "pos"))

        respawn = nbt.get("respawn")
        if isinstance(respawn, dict):
            rdim = respawn.get("dimension")
            rpos = respawn.get("pos")
            if isinstance(rdim, str) and rdim in DIM_RADIUS and isinstance(rpos, list) and len(rpos) >= 3:
                anchors.append((rdim, int(round(rpos[0])), int(round(rpos[2])), "respawn"))
    return anchors


def load_history():
    if not os.path.exists(HISTORY_FILE):
        return []
    with open(HISTORY_FILE, "r", encoding="utf-8") as f:
        data = json.load(f)
    return data if isinstance(data, list) else []


def save_history(history):
    tmp = HISTORY_FILE + ".tmp"
    with open(tmp, "w", encoding="utf-8") as f:
        json.dump(history, f, indent=2)
        f.write("\n")
    os.replace(tmp, HISTORY_FILE)


def is_covered(dim, x, z, radius, circles):
    """True if (x, z) already has at least 0.5*radius pregenerated cushion in every direction."""
    cushion = 0.5 * radius
    for c in circles:
        if c["world"] != dim:
            continue
        dist = math.hypot(x - c["x"], z - c["z"])
        if dist + cushion <= c["radius"]:
            return True
    return False


def snap_coord(v, grid=256):
    return int(round(v / grid) * grid)


def plan_targets(anchors, history):
    planned = []
    combined = list(history)
    for dim, x, z, src in anchors:
        radius = DIM_RADIUS[dim]
        if is_covered(dim, x, z, radius, combined):
            continue
        cx, cz = snap_coord(x), snap_coord(z)
        if is_covered(dim, cx, cz, radius, combined):
            continue
        entry = {
            "world": dim,
            "x": cx,
            "z": cz,
            "radius": radius,
            "source": src,
        }
        planned.append(entry)
        combined.append(entry)
        if len(planned) >= MAX_TARGETS_PER_NIGHT:
            break
    return planned


def main():
    parser = argparse.ArgumentParser(description="Nightly smart Chunky pregeneration around player areas")
    parser.add_argument("--dry-run", action="store_true", help="Inspect anchors and planned jobs without executing")
    args = parser.parse_args()

    svc = subprocess.run(["systemctl", "is-active", "--quiet", "mc-server.service"])
    if svc.returncode != 0:
        log("mc-server.service is not active; skipping nightly pregen.")
        return 0

    free_gib = free_disk_gib()
    log(f"Free disk on {DISK_CHECK_PATH}: {free_gib:.1f} GiB (min required: {MIN_FREE_GIB:.0f} GiB)")
    if free_gib < MIN_FREE_GIB:
        log("Insufficient disk headroom; skipping nightly pregen.")
        return 0

    players = online_player_count()
    log(f"Online players: {players}")
    if players > 0 and not args.dry_run:
        log("Players are currently online; skipping nightly pregen.")
        return 0

    running, prog_out = chunky_is_running()
    if running:
        log(f"Chunky task already running ({prog_out}); leaving it untouched.")
        if not args.dry_run:
            return 0

    anchors = collect_player_anchors()
    history = load_history()
    log(f"Discovered {len(anchors)} player anchors: {anchors}")
    log(f"Loaded {len(history)} historical pregen circles.")

    targets = plan_targets(anchors, history)
    if not targets:
        log("All player-explored areas are already well-covered by existing pregen circles. Nothing to do.")
        return 0

    log(f"Planned {len(targets)} nightly pregen target(s): {targets}")
    if args.dry_run:
        log("Dry-run mode complete; no Chunky tasks were started.")
        return 0

    start_ts = time.monotonic()
    for target in targets:
        elapsed = time.monotonic() - start_ts
        if elapsed >= MAX_RUNTIME_SEC:
            log("Nightly runtime budget reached before next target; stopping.")
            break
        if free_disk_gib() < MIN_FREE_GIB:
            log("Disk headroom dropped below threshold; stopping.")
            break
        if online_player_count() > 0:
            log("Player joined before starting next target; stopping.")
            break

        w, cx, cz, r = target["world"], target["x"], target["z"], target["radius"]
        log(f"Starting Chunky: world={w} center=({cx},{cz}) radius={r}")
        run_mc_cmd("chunky quiet 60")
        run_mc_cmd(f"chunky world {w}")
        run_mc_cmd("chunky shape circle")
        run_mc_cmd(f"chunky center {cx} {cz}")
        run_mc_cmd(f"chunky radius {r}")
        run_mc_cmd("chunky start")

        completed = False
        while True:
            time.sleep(POLL_INTERVAL_SEC)
            running, prog_out = chunky_is_running()
            if not running:
                completed = True
                log(f"Completed Chunky target: world={w} center=({cx},{cz}) radius={r}")
                break

            if online_player_count() > 0:
                log("Player came online during pregen; cancelling Chunky cleanly.")
                run_mc_cmd("chunky cancel")
                return 0

            if time.monotonic() - start_ts >= MAX_RUNTIME_SEC:
                log("Max nightly runtime (90m) reached; cancelling Chunky cleanly.")
                run_mc_cmd("chunky cancel")
                return 0

            if free_disk_gib() < MIN_FREE_GIB:
                log("Free disk dropped below 30 GiB; cancelling Chunky cleanly.")
                run_mc_cmd("chunky cancel")
                return 0

            log(f"Progress: {prog_out}")

        if completed:
            history.append({
                "world": w,
                "x": cx,
                "z": cz,
                "radius": r,
                "completed_at": datetime.now(timezone.utc).isoformat(),
            })
            save_history(history)

    log("Nightly pregen run finished cleanly.")
    return 0


if __name__ == "__main__":
    try:
        sys.exit(main())
    except Exception as exc:
        log(f"ERROR: {exc}")
        sys.exit(1)
