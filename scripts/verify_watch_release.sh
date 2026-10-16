#!/bin/sh
set -eu
ROOT_DIR=$(CDPATH= cd -- "$(dirname -- "$0")/.." && pwd)
SDK_ROOT=${ANDROID_SDK_ROOT:-${ANDROID_HOME:-$HOME/Library/Android/sdk}}
BT="$SDK_ROOT/build-tools/35.0.0"
APK="${1:-$ROOT_DIR/dist/picklewatch-watch-x3.apk}"
OUT="${2:-$ROOT_DIR/evidence/round-1.6.20}"
mkdir -p "$OUT"
"$BT/apksigner" verify --verbose --print-certs "$APK" > "$OUT/release-signature.txt"
"$BT/aapt2" dump badging "$APK" > "$OUT/release-badging.txt"
"$BT/aapt2" dump xmltree "$APK" --file AndroidManifest.xml > "$OUT/release-manifest-tree.txt"
"$BT/zipalign" -c -p 4 "$APK" > "$OUT/release-zipalign.txt"
unzip -t "$APK" > "$OUT/release-zip-integrity.txt"
# Compare public certificate against an existing release, never rotate/sign here.
BASELINE="$ROOT_DIR/dist/picklewatch-watch-square-v1.3.7-private.apk"
if [ -f "$BASELINE" ]; then
    "$BT/apksigner" verify --print-certs "$BASELINE" > "$OUT/stable-signer-baseline.txt"
fi
python3 - "$ROOT_DIR" "$APK" "$OUT" <<'PY'
from pathlib import Path
import hashlib,re,sys,zipfile
root=Path(sys.argv[1]);apk=Path(sys.argv[2]);out=Path(sys.argv[3])
badging=(out/'release-badging.txt').read_text()
assert "name='com.iamzz.picklewatch'" in badging
assert "versionCode='73'" in badging and "versionName='1.6.20'" in badging
assert 'application-debuggable' not in badging
manifest=(out/'release-manifest-tree.txt').read_text()
assert re.search(r'android:debuggable.*(?:\(type 0x12\)0x0\b|=false\b)',manifest), 'debuggable must be explicitly false'
sig=(out/'release-signature.txt').read_text()
cert=re.search(r'Signer #1 certificate SHA-256 digest: (\w+)',sig).group(1)
assert cert=='57dc4e8b6ff25c947eedab301d77c4be3b5bbd03602d2ef4aec79d8df46e96ad','unexpected release signer'
baseline=out/'stable-signer-baseline.txt'
if baseline.is_file():
    old=re.search(r'Signer #1 certificate SHA-256 digest: (\w+)',baseline.read_text()).group(1)
    assert cert==old,'release signer changed'
with zipfile.ZipFile(apk) as z:
    assert z.testzip() is None
    assert len(z.namelist())==len(set(z.namelist())), 'duplicate ZIP entries'
    dex=z.read('classes.dex')
    for forbidden in (b'HoldErgonomicsEvidence',b'WorkoutSummaryDisplayTest',b'RoundPreviewData',b'RoundPreviewActivity',b'RoundRasterSurface',b'RoundEvidence',b'HeartRateRingEvidence',b'fixture-',b'TestRunner'):
        assert forbidden not in dex,forbidden
    entries=len(z.namelist())
sources=(root/'build/apk-x3/sources.list').read_text()
assert '/tests/' not in sources and '/phone/' not in sources
sha=hashlib.sha256(apk.read_bytes()).hexdigest()
(out/'APK-SHA256.txt').write_text(f'{sha}  dist/picklewatch-watch-x3.apk\n')
(out/'release-verification.txt').write_text(
    'PASS package com.iamzz.picklewatch / version 1.6.20 / code 73\n'
    'PASS android:debuggable=false; application-debuggable absent\n'
    f'PASS apksigner verify; stable certificate SHA-256 {cert}\n'
    f'PASS ZIP CRCs / unique entries ({entries}) / zipalign 4\n'
    'PASS no preview Activity/data/raster harness/test classes/fixture IDs in release DEX\n'
    'PASS release source list excludes tests and phone\n'
    f'APK SHA-256 {sha}\n')
print((out/'release-verification.txt').read_text())
PY
