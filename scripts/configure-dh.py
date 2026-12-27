#!/usr/bin/env python3
"""Apply server-tuned Distant Horizons 3.5.0 settings to config/DistantHorizons.toml."""
import re
import sys
import tomllib

CONFIG_PATH = sys.argv[1] if len(sys.argv) > 1 else "/home/mc/server/config/DistantHorizons.toml"

# Tuned for Intel N100 (4C4T, systemd CPUQuota=280%) + 200 Mbps Beijing VPS reverse proxy
# Dynamic player-following LOD generation: generationMaxChunkRadius=0 removes fixed radius cap.
UPDATES = {
    "server": {
        "synchronizeOnLoad": "true",
        "enableRealTimeUpdates": "true",
        "realTimeUpdateDistanceRadiusInChunks": "256",
        "maxGenerationRequestDistance": "384",
        "maxSyncOnLoadRequestDistance": "384",
        "generationRequestRateLimit": "25",
        "syncOnLoadRateLimit": "60",
        "playerBandwidthLimit": "1000",
        "globalBandwidthLimit": "2500",
        "savedLodsOnly": "false",
    },
    "common.multiThreading": {
        "numberOfThreads": "2",
        "threadRunTimeRatio": '"0.75"',
    },
    "common.worldGenerator": {
        "limitIfServerUnhealthy": "true",
        "generatorPlan": '"SURFACE_THEN_CHUNKS"',
        "chunkGeneratorMode": '"FEATURES"',
        "generationMaxChunkRadius": "0",
        "pauseIfMovingQuickly": "false",
    },
}


def main():
    with open(CONFIG_PATH, "r", encoding="utf-8") as f:
        lines = f.readlines()

    section = None
    applied = {}
    out = []
    for line in lines:
        m_sec = re.match(r"^\s*\[([^\]]+)\]\s*$", line)
        if m_sec:
            section = m_sec.group(1).strip()
            out.append(line)
            continue
        if section in UPDATES:
            m_kv = re.match(r"^(\s*)([A-Za-z0-9_]+)(\s*=\s*)(.+?)(\s*(#.*)?)$", line.rstrip("\n"))
            if m_kv and m_kv.group(2) in UPDATES[section]:
                key = m_kv.group(2)
                out.append(f"{m_kv.group(1)}{key}{m_kv.group(3)}{UPDATES[section][key]}{m_kv.group(5)}\n")
                applied.setdefault(section, set()).add(key)
                continue
        out.append(line)

    for sec, kv in UPDATES.items():
        missing = set(kv.keys()) - applied.get(sec, set())
        if missing:
            raise RuntimeError(f"Failed to update keys in [{sec}]: {missing}")

    with open(CONFIG_PATH, "w", encoding="utf-8") as f:
        f.writelines(out)

    with open(CONFIG_PATH, "rb") as f:
        parsed = tomllib.load(f)

    print("Configured DistantHorizons.toml successfully:")
    print("  [server]:", {k: parsed["server"][k] for k in UPDATES["server"]})
    print("  [common.multiThreading]:", {k: parsed["common"]["multiThreading"][k] for k in UPDATES["common.multiThreading"]})
    print("  [common.worldGenerator]:", {k: parsed["common"]["worldGenerator"][k] for k in UPDATES["common.worldGenerator"]})


if __name__ == "__main__":
    main()
