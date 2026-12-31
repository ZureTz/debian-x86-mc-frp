#!/usr/bin/env bash
set -euo pipefail

# Portable build script for Controller QoL Compat 1.6.0 (Client-Only, Minecraft 26.4.1 / Java 25).
# Modes:
#   1) ./build.sh --test-only
#      Compiles & runs pure-Java unit tests with ZERO external Minecraft/mod JARs.
#   2) MC_CLASSPATH="/path/to/mc_libs/*:/path/to/mods/*" ./build.sh
#      OR MC_GAME_DIR="/path/to/instance/minecraft" MC_LIBRARIES_DIR="/path/to/launcher/libraries" ./build.sh
#      Automatically extracts nested Fabric META-INF/jars/*.jar, runs all unit tests, and builds controller-qol-compat-1.6.0.jar.

MOD_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
BUILD_DIR="${MOD_ROOT}/build"
MAIN_CLASSES="${BUILD_DIR}/main-classes"
TEST_CLASSES="${BUILD_DIR}/test-classes"
NESTED_JARS="${BUILD_DIR}/nested-jars"
JAR_PATH="${BUILD_DIR}/controller-qol-compat-1.6.0.jar"

JAVAC_BIN="${JAVAC_BIN:-}"
if [ -z "${JAVAC_BIN}" ]; then
  for cand in \
    /opt/homebrew/opt/openjdk@25/bin/javac \
    /usr/lib/jvm/java-25-openjdk/bin/javac \
    /opt/homebrew/opt/openjdk/bin/javac \
    /opt/homebrew/opt/openjdk@21/bin/javac \
    "$(command -v javac 2>/dev/null || true)"; do
    if [ -n "${cand}" ] && [ -x "${cand}" ] && "${cand}" -version >/dev/null 2>&1; then
      JAVAC_BIN="${cand}"
      break
    fi
  done
fi

if [ -z "${JAVAC_BIN}" ]; then
  echo "ERROR: No working JDK javac found (set JAVAC_BIN)." >&2
  exit 1
fi
JAVA_BIN="$(dirname "${JAVAC_BIN}")/java"
JAR_BIN="$(dirname "${JAVAC_BIN}")/jar"

rm -rf "${BUILD_DIR}"
mkdir -p "${MAIN_CLASSES}" "${TEST_CLASSES}" "${NESTED_JARS}"

if [ "${1:-}" = "--test-only" ]; then
  echo "==> Running pure-Java unit tests (--test-only)..."
  "${JAVAC_BIN}" --release 21 -encoding UTF-8 -d "${TEST_CLASSES}" \
    "${MOD_ROOT}/src/main/java/com/zuretz/controllerqol/ControllerQolMath.java" \
    "${MOD_ROOT}/src/main/java/com/zuretz/controllerqol/HotbarWheelMath.java" \
    "${MOD_ROOT}/src/main/java/com/zuretz/controllerqol/GameplayQolMath.java" \
    "${MOD_ROOT}/src/main/java/com/zuretz/controllerqol/MobileInputLogic.java" \
    "${MOD_ROOT}/src/main/java/com/zuretz/controllerqol/XaeroWaypointFocusTracker.java" \
    "${MOD_ROOT}/src/main/java/com/zuretz/controllerqol/QrCodeMatrix.java" \
    "${MOD_ROOT}/src/main/java/com/zuretz/controllerqol/TechControllerLogic.java" \
    "${MOD_ROOT}/src/test/java/com/zuretz/controllerqol/ControllerQolMathTest.java" \
    "${MOD_ROOT}/src/test/java/com/zuretz/controllerqol/HotbarWheelMathTest.java" \
    "${MOD_ROOT}/src/test/java/com/zuretz/controllerqol/GameplayQolMathTest.java" \
    "${MOD_ROOT}/src/test/java/com/zuretz/controllerqol/MobileInputLogicTest.java" \
    "${MOD_ROOT}/src/test/java/com/zuretz/controllerqol/QrCodeMatrixTest.java" \
    "${MOD_ROOT}/src/test/java/com/zuretz/controllerqol/TechControllerLogicTest.java"
  "${JAVA_BIN}" -cp "${TEST_CLASSES}" com.zuretz.controllerqol.ControllerQolMathTest
  "${JAVA_BIN}" -cp "${TEST_CLASSES}" com.zuretz.controllerqol.HotbarWheelMathTest
  "${JAVA_BIN}" -cp "${TEST_CLASSES}" com.zuretz.controllerqol.GameplayQolMathTest
  "${JAVA_BIN}" -cp "${TEST_CLASSES}" com.zuretz.controllerqol.MobileInputLogicTest
  "${JAVA_BIN}" -cp "${TEST_CLASSES}" com.zuretz.controllerqol.QrCodeMatrixTest
  "${JAVA_BIN}" -cp "${TEST_CLASSES}" com.zuretz.controllerqol.TechControllerLogicTest
  exit 0
fi

RESOLVED_CP="${MC_CLASSPATH:-}"
if [ -z "${RESOLVED_CP}" ] && [ -n "${MC_GAME_DIR:-}" ]; then
  python3 - "${MC_GAME_DIR}" "${MC_LIBRARIES_DIR:-}" "${NESTED_JARS}" "${BUILD_DIR}/cp.txt" <<'PY'
import os, shutil, sys, zipfile
from pathlib import Path

game_dir = Path(sys.argv[1])
libs_dir = Path(sys.argv[2]) if sys.argv[2] else None
nested_dir = Path(sys.argv[3])
out_cp = Path(sys.argv[4])

jars = []
mods_dir = game_dir / "mods"
if mods_dir.is_dir():
    for j in sorted(mods_dir.glob("*.jar")):
        jars.append(str(j))
        try:
            with zipfile.ZipFile(j, "r") as zf:
                for n in zf.namelist():
                    if n.startswith("META-INF/jars/") and n.endswith(".jar"):
                        dest = nested_dir / Path(n).name
                        if not dest.exists():
                            with zf.open(n) as src, open(dest, "wb") as dst:
                                shutil.copyfileobj(src, dst)
                        jars.append(str(dest))
        except Exception:
            pass

if libs_dir and libs_dir.is_dir():
    for j in sorted(libs_dir.rglob("*.jar")):
        jars.append(str(j))

out_cp.write_text(":".join(jars), encoding="utf-8")
PY
  RESOLVED_CP="$(cat "${BUILD_DIR}/cp.txt")"
fi

if [ -z "${RESOLVED_CP}" ]; then
  echo "ERROR: Set MC_CLASSPATH or MC_GAME_DIR (+ MC_LIBRARIES_DIR) to compile against Minecraft 26.4.1 client libraries, or pass --test-only to run unit tests." >&2
  exit 1
fi

find "${MOD_ROOT}/src/main/java" -name '*.java' | sort > "${BUILD_DIR}/main-sources.txt"
"${JAVAC_BIN}" --release 25 -encoding UTF-8 -Xlint:all,-classfile -Werror -cp "${RESOLVED_CP}" -d "${MAIN_CLASSES}" @"${BUILD_DIR}/main-sources.txt"

cp -R "${MOD_ROOT}/src/main/resources/." "${MAIN_CLASSES}/"

find "${MOD_ROOT}/src/test/java" -name '*.java' | sort > "${BUILD_DIR}/test-sources.txt"
"${JAVAC_BIN}" --release 25 -encoding UTF-8 -Xlint:all,-classfile -Werror -cp "${MAIN_CLASSES}:${RESOLVED_CP}" -d "${TEST_CLASSES}" @"${BUILD_DIR}/test-sources.txt"

"${JAVA_BIN}" -cp "${TEST_CLASSES}:${MAIN_CLASSES}:${RESOLVED_CP}" com.zuretz.controllerqol.ControllerQolMathTest
"${JAVA_BIN}" -cp "${TEST_CLASSES}:${MAIN_CLASSES}:${RESOLVED_CP}" com.zuretz.controllerqol.HotbarWheelMathTest
"${JAVA_BIN}" -cp "${TEST_CLASSES}:${MAIN_CLASSES}:${RESOLVED_CP}" com.zuretz.controllerqol.GameplayQolMathTest
"${JAVA_BIN}" -cp "${TEST_CLASSES}:${MAIN_CLASSES}:${RESOLVED_CP}" com.zuretz.controllerqol.MobileInputLogicTest
"${JAVA_BIN}" -cp "${TEST_CLASSES}:${MAIN_CLASSES}:${RESOLVED_CP}" com.zuretz.controllerqol.QrCodeMatrixTest
"${JAVA_BIN}" -cp "${TEST_CLASSES}:${MAIN_CLASSES}:${RESOLVED_CP}" com.zuretz.controllerqol.TechControllerLogicTest

if "${JAR_BIN}" --help 2>&1 | grep -q -- "--date"; then
  "${JAR_BIN}" --create --date="2026-12-31T00:00:00Z" --file "${JAR_PATH}" -C "${MAIN_CLASSES}" .
else
  "${JAR_BIN}" --create --file "${JAR_PATH}" -C "${MAIN_CLASSES}" .
fi

echo "Built: ${JAR_PATH}"
if command -v sha512sum >/dev/null 2>&1; then
  sha512sum "${JAR_PATH}"
else
  shasum -a 512 "${JAR_PATH}"
fi
