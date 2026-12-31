#!/usr/bin/env bash
set -euo pipefail

MOD_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
BUILD_DIR="${MOD_ROOT}/build"
STUBS_CLASSES="${BUILD_DIR}/stubs-classes"
MAIN_CLASSES="${BUILD_DIR}/main-classes"
TEST_CLASSES="${BUILD_DIR}/test-classes"
JAR_PATH="${BUILD_DIR}/xaero-default-server-waypoint-1.0.0.jar"

if [ -x /opt/homebrew/opt/openjdk@21/bin/javac ]; then
  JAVA_BIN="/opt/homebrew/opt/openjdk@21/bin"
elif command -v javac >/dev/null 2>&1; then
  JAVA_BIN="$(dirname "$(command -v javac)")"
else
  echo "ERROR: No JDK javac found." >&2
  exit 1
fi

rm -rf "${BUILD_DIR}"
mkdir -p "${STUBS_CLASSES}" "${MAIN_CLASSES}" "${TEST_CLASSES}"

# 1. Compile stubs (compile-time only, never packaged)
find "${MOD_ROOT}/src/stubs/java" -name '*.java' -print0 \
  | xargs -0 "${JAVA_BIN}/javac" --release 21 -d "${STUBS_CLASSES}"

# 2. Compile main mod classes against stubs
find "${MOD_ROOT}/src/main/java" -name '*.java' -print0 \
  | xargs -0 "${JAVA_BIN}/javac" --release 21 -cp "${STUBS_CLASSES}" -d "${MAIN_CLASSES}"

# 3. Copy resources
cp -R "${MOD_ROOT}/src/main/resources/." "${MAIN_CLASSES}/"

# 4. Compile & run unit tests
find "${MOD_ROOT}/src/test/java" -name '*.java' -print0 \
  | xargs -0 "${JAVA_BIN}/javac" --release 21 -cp "${STUBS_CLASSES}:${MAIN_CLASSES}" -d "${TEST_CLASSES}"
"${JAVA_BIN}/java" -cp "${MAIN_CLASSES}:${TEST_CLASSES}" net.zuretz.xaerodefaultsw.CoordParserTest

# 5. Package clean JAR (only main classes + fabric.mod.json)
"${JAVA_BIN}/jar" --create --file "${JAR_PATH}" -C "${MAIN_CLASSES}" .

echo "Built: ${JAR_PATH} ($(wc -c < "${JAR_PATH}" | tr -d ' ') bytes)"
if command -v sha512sum >/dev/null 2>&1; then
  sha512sum "${JAR_PATH}"
else
  shasum -a 512 "${JAR_PATH}"
fi
