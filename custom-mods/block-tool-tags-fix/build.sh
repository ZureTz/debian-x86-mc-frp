#!/usr/bin/env bash
set -euo pipefail

MOD_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
BUILD_DIR="${MOD_ROOT}/build"
STUBS_CLASSES="${BUILD_DIR}/stubs-classes"
MAIN_CLASSES="${BUILD_DIR}/main-classes"
TEST_CLASSES="${BUILD_DIR}/test-classes"
JAR_PATH="${BUILD_DIR}/block-tool-tags-fix-1.0.0.jar"

JAVAC_BIN="${JAVAC_BIN:-}"
if [ -z "${JAVAC_BIN}" ]; then
  for cand in \
    /opt/homebrew/opt/openjdk@25/bin/javac \
    /opt/homebrew/opt/openjdk@21/bin/javac \
    /opt/homebrew/opt/openjdk/bin/javac \
    /usr/lib/jvm/java-25-openjdk/bin/javac \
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
mkdir -p "${STUBS_CLASSES}" "${MAIN_CLASSES}" "${TEST_CLASSES}"

# 1. Compile compile-time ABI stubs (never packaged in final JAR)
find "${MOD_ROOT}/src/stubs/java" -name '*.java' | sort > "${BUILD_DIR}/stubs-sources.txt"
"${JAVAC_BIN}" --release 21 -encoding UTF-8 -d "${STUBS_CLASSES}" @"${BUILD_DIR}/stubs-sources.txt"

# 2. Compile main mod classes against stubs (or optional MC_CLASSPATH override)
COMPILE_CP="${MC_CLASSPATH:-${STUBS_CLASSES}}"
find "${MOD_ROOT}/src/main/java" -name '*.java' | sort > "${BUILD_DIR}/main-sources.txt"
"${JAVAC_BIN}" --release 21 -encoding UTF-8 -Xlint:all,-classfile -Werror -cp "${COMPILE_CP}" -d "${MAIN_CLASSES}" @"${BUILD_DIR}/main-sources.txt"

# 3. Copy resources
cp -R "${MOD_ROOT}/src/main/resources/." "${MAIN_CLASSES}/"

# 4. Compile & run pure-Java unit tests
find "${MOD_ROOT}/src/test/java" -name '*.java' | sort > "${BUILD_DIR}/test-sources.txt"
"${JAVAC_BIN}" --release 21 -encoding UTF-8 -cp "${MAIN_CLASSES}:${STUBS_CLASSES}" -d "${TEST_CLASSES}" @"${BUILD_DIR}/test-sources.txt"
"${JAVA_BIN}" -cp "${TEST_CLASSES}:${MAIN_CLASSES}:${STUBS_CLASSES}" com.zuretz.blocktooltagsfix.BlockToolTagsFixUnitTest

# 5. Package deterministic clean JAR (only main classes + resources, zero stubs)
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
