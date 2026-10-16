#!/bin/sh
set -eu
ROOT_DIR=$(CDPATH= cd -- "$(dirname -- "$0")/.." && pwd)
"$ROOT_DIR/scripts/run_tests.sh"
java -Djava.awt.headless=true -cp "$ROOT_DIR/build/test-classes" \
    com.iamzz.picklewatch.core.RoundEvidence "$ROOT_DIR/evidence/round-1.6.8"
