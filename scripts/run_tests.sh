#!/bin/sh
set -eu

ROOT_DIR=$(CDPATH= cd -- "$(dirname -- "$0")/.." && pwd)
OUT_DIR="$ROOT_DIR/build/test-classes"

rm -rf "$OUT_DIR"
mkdir -p "$OUT_DIR"

CORE_SOURCES=$(find "$ROOT_DIR/src/com/iamzz/picklewatch/core" -name '*.java' -print 2>/dev/null || true)
SHARED_SOURCES=$(find "$ROOT_DIR/shared/src" -name '*.java' -print 2>/dev/null || true)
PHONE_CORE_SOURCES=$(find "$ROOT_DIR/phone/src/com/iamzz/picklewatch/phone/core" \
  -name '*.java' -print 2>/dev/null || true)
PHONE_UI_GEOMETRY_SOURCES="$ROOT_DIR/phone/src/com/iamzz/picklewatch/phone/PhoneScrollBehavior.java $ROOT_DIR/phone/src/com/iamzz/picklewatch/phone/PhoneInsetGeometry.java"
TEST_SOURCES=$(find "$ROOT_DIR/tests/java" "$ROOT_DIR/phone/tests/java" \
  -name '*.java' -print)

if [ -z "$CORE_SOURCES" ]; then
  echo "ERROR: 尚未找到纯 Java 实现（TDD 红灯阶段）。" >&2
  exit 1
fi

javac -encoding UTF-8 -source 8 -target 8 -Xlint:-options \
  -d "$OUT_DIR" $CORE_SOURCES $SHARED_SOURCES $PHONE_CORE_SOURCES $PHONE_UI_GEOMETRY_SOURCES $TEST_SOURCES

java -Djava.awt.headless=true -Dpicklewatch.root="$ROOT_DIR" \
  -cp "$OUT_DIR" com.iamzz.picklewatch.core.TestRunner
java -Dpicklewatch.root="$ROOT_DIR" -cp "$OUT_DIR" com.iamzz.picklewatch.phone.PhoneUiInteractionTest

java -cp "$OUT_DIR" com.iamzz.picklewatch.phone.core.TcxExporterTest

java -cp "$OUT_DIR" com.iamzz.picklewatch.phone.core.TcxSaveTransactionTest
java -cp "$OUT_DIR" com.iamzz.picklewatch.core.BleTransferPolicyTest
java -cp "$OUT_DIR" com.iamzz.picklewatch.phone.core.BleBatchTransferTest
