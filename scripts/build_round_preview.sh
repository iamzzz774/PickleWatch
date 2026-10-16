#!/bin/sh
# Nonproduction, standalone Android renderer harness. No ADB or device operation.
set -eu
ROOT_DIR=$(CDPATH= cd -- "$(dirname -- "$0")/.." && pwd)
SDK_ROOT=${ANDROID_SDK_ROOT:-${ANDROID_HOME:-$HOME/Library/Android/sdk}}
BT="$SDK_ROOT/build-tools/35.0.0"
OUT="$ROOT_DIR/build/round-preview"
mkdir -p "$OUT/classes" "$OUT/dex" "$OUT/res" "$ROOT_DIR/dist"
# Only render code + TEST fixtures. Never compile the workout application here.
find "$ROOT_DIR/src/com/iamzz/picklewatch/core" -name '*.java' -print > "$OUT/sources.list"
printf '%s\n' "$ROOT_DIR/src/com/iamzz/picklewatch/RoundScreenView.java" \
    "$ROOT_DIR/tests/java/com/iamzz/picklewatch/core/RoundPreviewData.java" \
    "$ROOT_DIR/tests/render/com/iamzz/picklewatch/preview/RoundPreviewActivity.java" >> "$OUT/sources.list"
"$BT/aapt2" link -o "$OUT/base.apk" -I "$SDK_ROOT/platforms/android-35/android.jar" \
    --manifest "$ROOT_DIR/tests/render/AndroidManifest.xml"
javac -encoding UTF-8 -source 8 -target 8 -Xlint:-options \
    -bootclasspath "$SDK_ROOT/platforms/android-35/android.jar" -d "$OUT/classes" @"$OUT/sources.list"
jar cf "$OUT/classes.jar" -C "$OUT/classes" .
"$BT/d8" --min-api 23 --lib "$SDK_ROOT/platforms/android-35/android.jar" --output "$OUT/dex" "$OUT/classes.jar"
cp "$OUT/base.apk" "$OUT/unaligned.apk"
(cd "$OUT/dex" && zip -q -j "$OUT/unaligned.apk" classes.dex)
"$BT/zipalign" -f -p 4 "$OUT/unaligned.apk" "$OUT/aligned.apk"
# Deliberately a separate test signer, never the release keystore.
if [ ! -f "$OUT/preview.keystore" ]; then
    keytool -genkeypair -keystore "$OUT/preview.keystore" -alias preview -storepass android -keypass android \
        -keyalg RSA -keysize 2048 -validity 30 -dname 'CN=Offline Renderer TEST ONLY' >/dev/null 2>&1
    chmod 600 "$OUT/preview.keystore"
fi
"$BT/apksigner" sign --ks "$OUT/preview.keystore" --ks-key-alias preview --ks-pass pass:android \
    --v4-signing-enabled false --out "$ROOT_DIR/dist/picklewatch-round-preview-TEST-ONLY.apk" "$OUT/aligned.apk"
"$BT/apksigner" verify "$ROOT_DIR/dist/picklewatch-round-preview-TEST-ONLY.apk"
echo "TEST ONLY Android preview: $ROOT_DIR/dist/picklewatch-round-preview-TEST-ONLY.apk"
