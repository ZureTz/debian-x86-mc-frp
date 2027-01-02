#!/usr/bin/env bash
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
OUT_DIR="${SCRIPT_DIR}/build"
STUB_CLASSES="${OUT_DIR}/stubs"
MAIN_CLASSES="${OUT_DIR}/classes"
TEST_CLASSES="${OUT_DIR}/test-classes"
JAR_PATH="${OUT_DIR}/tweakeroo-smart-tool-switch-1.0.0.jar"

JAVAC_BIN="${JAVAC_BIN:-}"
JAVA_BIN="${JAVA_BIN:-}"
JAR_BIN="${JAR_BIN:-}"

if [ -z "${JAVAC_BIN}" ]; then
  for cand in \
    /opt/homebrew/opt/openjdk@25/bin/javac \
    /usr/lib/jvm/java-25-openjdk/bin/javac \
    /opt/homebrew/opt/openjdk@21/bin/javac \
    /opt/homebrew/opt/openjdk/bin/javac \
    /usr/bin/javac; do
    if [ -x "${cand}" ] && "${cand}" -version >/dev/null 2>&1; then
      JAVAC_BIN="${cand}"
      JAVA_BIN="$(dirname "${cand}")/java"
      JAR_BIN="$(dirname "${cand}")/jar"
      break
    fi
  done
fi

if [ -z "${JAVAC_BIN}" ]; then
  echo "ERROR: No working javac found (set JAVAC_BIN)." >&2
  exit 1
fi

rm -rf "${OUT_DIR}"
mkdir -p "${STUB_CLASSES}" "${MAIN_CLASSES}" "${TEST_CLASSES}"

# 1. Compile compile-time ABI stubs (excluded from final JAR)
find "${SCRIPT_DIR}/src/stubs/java" -name '*.java' -print0 \
  | xargs -0 "${JAVAC_BIN}" --release 21 -encoding UTF-8 -d "${STUB_CLASSES}"

# 2. Compile mod classes against stubs
find "${SCRIPT_DIR}/src/main/java" -name '*.java' -print0 \
  | xargs -0 "${JAVAC_BIN}" --release 21 -encoding UTF-8 -cp "${STUB_CLASSES}" -d "${MAIN_CLASSES}"

# 3. Copy resources
cp -R "${SCRIPT_DIR}/src/main/resources/." "${MAIN_CLASSES}/"

# 4. Run pure-Java unit tests
find "${SCRIPT_DIR}/src/test/java" -name '*.java' -print0 \
  | xargs -0 "${JAVAC_BIN}" --release 21 -encoding UTF-8 -cp "${MAIN_CLASSES}:${STUB_CLASSES}" -d "${TEST_CLASSES}"
"${JAVA_BIN}" -cp "${TEST_CLASSES}:${MAIN_CLASSES}:${STUB_CLASSES}" net.zuretz.tweakeroosmarttool.TweakerooSmartToolSwitchTest

# 5. Package deterministic mod JAR (only mod classes + resources, NO stubs!)
if "${JAR_BIN}" --help 2>&1 | grep -q -- "--date"; then
  "${JAR_BIN}" --create --date="2026-12-31T00:00:00Z" --file "${JAR_PATH}" -C "${MAIN_CLASSES}" .
else
  "${JAR_BIN}" --create --file "${JAR_PATH}" -C "${MAIN_CLASSES}" .
fi

echo "Built: ${JAR_PATH}"
ls -lh "${JAR_PATH}"
if command -v sha512sum >/dev/null 2>&1; then
  sha512sum "${JAR_PATH}"
else
  shasum -a 512 "${JAR_PATH}"
fi
