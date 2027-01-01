#!/usr/bin/env python3
"""Download Fabric server launcher and Modrinth server mods with SHA-512 verification."""
import hashlib
import json
import os
import subprocess
import sys
import urllib.parse
import zipfile

MC_VER = os.environ.get("MC_VERSION", "26.4.1")
SERVER_DIR = os.environ.get("MC_SERVER_DIR", "/home/mc/server")
MODS_DIR = os.path.join(SERVER_DIR, "mods")
HTTP_PROXY = os.environ.get("DOWNLOAD_HTTP_PROXY", "")

TARGET_SLUGS = [
    "fabric-api",
    "lithium",
    "ferrite-core",
    "servercore",
    "alternate-current",
    "krypton",
    "clumps",
    "chunky",
    "distanthorizons",
    "spark",
    "easyauth",
    "luckperms",
    "vanilla-permissions",
    "skinrestorer",
    "appleskin",
    "universal-graves",
    "fallingtree",
    "veinminer",
    "rightclickharvest",
    "double-doors",
    "netherportalfix",
    "the-block-keeps-ticking",
    "ecl",
    "ledger",
    "xaeros-world-map",
    "xaeros-minimap",
    "server_waypoint",
    "mapsyncer-for-xaeroworldmap",
    # Combat / Weapon / Enchantment QoL
    "better-than-mending",
    "grind-enchantments",
    "bow-infinity-fix",
    "always-shield",
    "passive-shield",
    "axes-are-weapons",
    "easy-anvils",
    "easy-magic",
    "better-tridents",
    "friendly-fire",
    "universal-enchants",
    "weaponmaster",
    # Furniture / Building / Storage
    "beautify-refabricated",
    "skniros-furniture",
    "night-lights",
    "visual-workbench",
    "sit-anywhere",
    "diagonal-fences",
    "diagonal-walls",
    "diagonal-windows",
    "kleeslabs",
    "toms-storage",
    # Technical MC / Litematica / Carpet / Syncmatica
    "servux",
    "carpet",
    "syncmatica",
    # Client modpack hot-update hosting
    "automodpack",
    # Server-side nicknames & nametag/tablist formatting
    "styled-nicknames",
    "tab-was-taken",
]


def curl_fetch(url, dest=None):
    cmd = [
        "curl", "-fsSL", "--retry", "3",
        "--connect-timeout", "15", "--max-time", "60",
        "-A", "debian-x86-mc-deployer/1.0",
    ]
    if HTTP_PROXY:
        cmd += ["-x", HTTP_PROXY]
    if dest:
        cmd += ["-o", dest, url]
        subprocess.run(cmd, check=True)
        return None
    cmd.append(url)
    return json.loads(subprocess.check_output(cmd).decode("utf-8"))


def verify_zip(path):
    with zipfile.ZipFile(path) as zf:
        bad = zf.testzip()
        if bad is not None:
            raise RuntimeError(f"Corrupt zip entry {bad} in {path}")


def main():
    os.makedirs(MODS_DIR, exist_ok=True)

    # 1. Fabric server launcher jar
    loaders = curl_fetch(f"https://meta.fabricmc.net/v2/versions/loader/{MC_VER}")
    stable_loader = [x["loader"]["version"] for x in loaders if x["loader"]["stable"]][0]
    installers = curl_fetch("https://meta.fabricmc.net/v2/versions/installer")
    stable_inst = [x["version"] for x in installers if x["stable"]][0]
    fabric_url = (
        f"https://meta.fabricmc.net/v2/versions/loader/{MC_VER}/"
        f"{stable_loader}/{stable_inst}/server/jar"
    )
    fabric_jar = os.path.join(SERVER_DIR, "fabric-server-launch.jar")
    print(f"Downloading Fabric {MC_VER} (loader={stable_loader}, installer={stable_inst})...", flush=True)
    curl_fetch(fabric_url, dest=fabric_jar)
    verify_zip(fabric_jar)

    # 2. Recursive Modrinth resolver
    visited = set()
    queue = list(TARGET_SLUGS)
    major_minor = ".".join(MC_VER.split(".")[:2])

    while queue:
        item = queue.pop(0)
        proj = curl_fetch(f"https://api.modrinth.com/v2/project/{item}")
        pid = proj["id"]
        slug = proj["slug"]
        if pid in visited:
            continue
        visited.add(pid)

        chosen = None
        for gv in (MC_VER, major_minor):
            q = urllib.parse.urlencode({"loaders": '["fabric"]', "game_versions": json.dumps([gv])})
            vers = curl_fetch(f"https://api.modrinth.com/v2/project/{pid}/version?{q}")
            for vtype in ("release", "beta", "alpha"):
                cand = [v for v in vers if v.get("version_type") == vtype]
                if cand:
                    chosen = cand[0]
                    break
            if chosen:
                break
        if not chosen:
            vers = curl_fetch(f"https://api.modrinth.com/v2/project/{pid}/version?loaders=%5B%22fabric%22%5D")
            if vers:
                chosen = vers[0]
        if not chosen:
            raise RuntimeError(f"No compatible Fabric version found for {slug} ({pid})")

        files = chosen["files"]
        finfo = ([f for f in files if f.get("primary")] or files)[0]
        dest = os.path.join(MODS_DIR, finfo["filename"])
        expected_sha512 = finfo.get("hashes", {}).get("sha512")

        need_download = True
        if os.path.exists(dest) and expected_sha512:
            with open(dest, "rb") as f:
                if hashlib.sha512(f.read()).hexdigest() == expected_sha512:
                    need_download = False

        if need_download:
            print(f"Downloading {slug} ({chosen['version_number']}) -> {finfo['filename']}", flush=True)
            curl_fetch(finfo["url"], dest=dest)
            if expected_sha512:
                with open(dest, "rb") as f:
                    actual = hashlib.sha512(f.read()).hexdigest()
                if actual != expected_sha512:
                    os.remove(dest)
                    raise RuntimeError(f"SHA512 mismatch for {dest}")
            verify_zip(dest)
        else:
            print(f"Up-to-date {slug} ({chosen['version_number']}) -> {finfo['filename']}", flush=True)

        for dep in chosen.get("dependencies", []):
            if dep.get("dependency_type") == "required":
                dep_pid = dep.get("project_id")
                if dep_pid and dep_pid not in visited:
                    queue.append(dep_pid)

    print(f"Done. Total verified jars in {MODS_DIR}: {len(os.listdir(MODS_DIR))}", flush=True)

    # 3. Extract official classic wide Steve skin PNG from Mojang client jar for SkinRestorer
    skins_dir = os.path.join(SERVER_DIR, "config", "skinrestorer", "skins")
    steve_png = os.path.join(skins_dir, "steve.png")
    if not os.path.exists(steve_png):
        os.makedirs(skins_dir, exist_ok=True)
        manifest = curl_fetch("https://piston-meta.mojang.com/mc/game/version_manifest_v2.json")
        vinfo = [x for x in manifest["versions"] if x["id"] == MC_VER][0]
        vmeta = curl_fetch(vinfo["url"])
        client_url = vmeta["downloads"]["client"]["url"]
        tmp_client = os.path.join(skins_dir, ".client.jar.tmp")
        try:
            print(f"Extracting official wide/steve.png from Mojang {MC_VER} client jar...", flush=True)
            curl_fetch(client_url, dest=tmp_client)
            with zipfile.ZipFile(tmp_client) as zf:
                target = [n for n in zf.namelist() if n.endswith("wide/steve.png")][0]
                with open(steve_png, "wb") as out:
                    out.write(zf.read(target))
            print(f"Saved official Steve skin to {steve_png}", flush=True)
        finally:
            if os.path.exists(tmp_client):
                os.remove(tmp_client)


if __name__ == "__main__":
    try:
        main()
    except Exception as exc:
        print(f"ERROR: {exc}", file=sys.stderr)
        sys.exit(1)
