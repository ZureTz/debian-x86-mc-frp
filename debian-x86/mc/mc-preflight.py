#!/usr/bin/env python3
"""Pre-start world & auth integrity check with safe auto-recovery after unexpected power loss."""
import gzip
import os
import shutil
import sqlite3
import sys
import time
from pathlib import Path

SERVER_DIR = Path(os.environ.get("MC_SERVER_DIR", "/home/mc/server"))
WORLD_DIR = SERVER_DIR / "world"
BACKUP_DIR = Path(os.environ.get("MC_BACKUP_DIR", "/home/mc/backups"))
SNAP_DIR = Path(os.environ.get("MC_SNAPSHOT_DIR", "/home/mc/snapshots"))


def log(msg: str) -> None:
    print(f"[PREFLIGHT] {msg}", flush=True)


def is_valid_level_dat(path: Path) -> tuple[bool, str]:
    if not path.is_file():
        return False, "missing"
    size = path.stat().st_size
    if size < 16:
        return False, f"too small ({size} bytes)"
    try:
        with gzip.open(path, "rb") as gz:
            data = gz.read()
        if len(data) < 8:
            return False, f"decompressed payload too small ({len(data)} bytes)"
        # Minecraft level.dat root NBT tag must be TAG_Compound (0x0A)
        if data[0] != 0x0A:
            return False, f"invalid NBT root tag 0x{data[0]:02x}"
        if b"Data" not in data[:128]:
            return False, "missing expected 'Data' compound in NBT header"
        return True, f"valid gzip+NBT ({size}B -> {len(data)}B)"
    except Exception as exc:
        return False, f"gzip/read error: {exc}"


def atomic_copy(src: Path, dst: Path) -> None:
    tmp = dst.parent / f".{dst.name}.recover.{os.getpid()}"
    shutil.copy2(src, tmp)
    with open(tmp, "rb") as f:
        os.fsync(f.fileno())
    os.replace(tmp, dst)
    dir_fd = os.open(dst.parent, os.O_RDONLY)
    try:
        os.fsync(dir_fd)
    finally:
        os.close(dir_fd)


def list_snapshot_dirs() -> list[Path]:
    if not SNAP_DIR.is_dir():
        return []
    snaps = [p for p in SNAP_DIR.iterdir() if p.is_dir() and p.name.startswith("snap-")]
    snaps.sort(key=lambda p: p.name, reverse=True)
    return snaps


def check_and_recover_level_dat() -> None:
    level_dat = WORLD_DIR / "level.dat"
    level_old = WORLD_DIR / "level.dat_old"
    region_dir = WORLD_DIR / "region"
    has_existing_world = region_dir.is_dir() and any(region_dir.glob("*.mca"))

    if not WORLD_DIR.exists() or (not level_dat.exists() and not level_old.exists() and not has_existing_world):
        log("Fresh world detected (no existing level.dat/region); skipping level.dat check.")
        return

    ok, detail = is_valid_level_dat(level_dat)
    if ok:
        log(f"OK: world/level.dat {detail}")
        return

    log(f"WARN: world/level.dat failed validation ({detail})!")
    ts = time.strftime("%Y%m%d-%H%M%S")
    if level_dat.exists():
        BACKUP_DIR.mkdir(parents=True, exist_ok=True)
        quarantine = BACKUP_DIR / f"corrupt-level.dat-{ts}"
        shutil.copy2(level_dat, quarantine)
        log(f"Preserved corrupt level.dat at {quarantine}")

    candidates: list[Path] = []
    if level_old.exists():
        candidates.append(level_old)
    for snap in list_snapshot_dirs():
        cand = snap / "world" / "level.dat"
        if cand.exists():
            candidates.append(cand)

    for cand in candidates:
        c_ok, c_detail = is_valid_level_dat(cand)
        if c_ok:
            atomic_copy(cand, level_dat)
            log(f"RECOVERED: restored world/level.dat from {cand} ({c_detail})")
            return
        else:
            log(f"Skipping invalid fallback {cand} ({c_detail})")

    log("FATAL: world/level.dat is corrupt and NO valid fallback (level.dat_old or snapshot) was found!")
    log("Aborting server startup to prevent Minecraft from overwriting the existing world with a new seed.")
    sys.exit(1)


def is_valid_sqlite(path: Path) -> tuple[bool, str]:
    if not path.is_file():
        return True, "not present"
    if path.stat().st_size == 0:
        return False, "0 bytes"
    try:
        conn = sqlite3.connect(f"file:{path}?mode=ro", uri=True, timeout=5)
        try:
            res = conn.execute("PRAGMA quick_check(1)").fetchone()
            if res and res[0] == "ok":
                return True, f"ok ({path.stat().st_size}B)"
            return False, f"quick_check={res}"
        finally:
            conn.close()
    except Exception as exc:
        return False, f"sqlite error: {exc}"


def check_and_recover_easyauth_db() -> None:
    db_path = SERVER_DIR / "EasyAuth" / "easyauth.db"
    if not db_path.exists():
        return
    ok, detail = is_valid_sqlite(db_path)
    if ok:
        log(f"OK: EasyAuth/easyauth.db {detail}")
        return

    log(f"WARN: EasyAuth/easyauth.db failed quick_check ({detail})!")
    ts = time.strftime("%Y%m%d-%H%M%S")
    BACKUP_DIR.mkdir(parents=True, exist_ok=True)
    quarantine = BACKUP_DIR / f"corrupt-easyauth.db-{ts}"
    shutil.copy2(db_path, quarantine)
    log(f"Preserved corrupt easyauth.db at {quarantine}")

    for snap in list_snapshot_dirs():
        cand = snap / "EasyAuth" / "easyauth.db"
        if cand.exists():
            c_ok, c_detail = is_valid_sqlite(cand)
            if c_ok:
                atomic_copy(cand, db_path)
                for suf in ("-wal", "-shm"):
                    extra = Path(str(db_path) + suf)
                    if extra.exists():
                        extra.unlink()
                log(f"RECOVERED: restored EasyAuth/easyauth.db from {cand} ({c_detail})")
                return
    log("WARN: No valid snapshot fallback found for EasyAuth/easyauth.db; continuing startup.")


def check_ledger_sqlite() -> None:
    db_path = WORLD_DIR / "ledger.sqlite"
    if not db_path.exists():
        return
    ok, detail = is_valid_sqlite(db_path)
    if ok:
        log(f"OK: world/ledger.sqlite {detail}")
    else:
        log(f"WARN: world/ledger.sqlite failed quick_check ({detail}); consider restoring from /home/mc/snapshots if Ledger errors.")


def main() -> int:
    check_and_recover_level_dat()
    check_and_recover_easyauth_db()
    check_ledger_sqlite()
    return 0


if __name__ == "__main__":
    sys.exit(main())
