#!/bin/sh
set -eu

ROOT_DIR=$(CDPATH= cd -- "$(dirname -- "$0")/.." && pwd)
BUILD_DIR="$ROOT_DIR/build/phone-apk"
DIST_DIR="$ROOT_DIR/dist"
KEYSTORE_DIR="$ROOT_DIR/keystore"
KEYSTORE_FILE="$KEYSTORE_DIR/picklewatch-release.keystore"
KEY_ALIAS="picklewatch-release"
PHONE_MANIFEST="$ROOT_DIR/phone/AndroidManifest.xml"
PHONE_VERSION_CODE=$(sed -n 's/.*android:versionCode="\([^"]*\)".*/\1/p' "$PHONE_MANIFEST" | head -n 1)
PHONE_VERSION_NAME=$(sed -n 's/.*android:versionName="\([^"]*\)".*/\1/p' "$PHONE_MANIFEST" | head -n 1)

case "$PHONE_VERSION_CODE" in
    ''|*[!0-9]*)
        echo "ERROR: Invalid phone versionCode in $PHONE_MANIFEST" >&2
        exit 1
        ;;
esac
case "$PHONE_VERSION_NAME" in
    ''|*[!0-9A-Za-z._-]*)
        echo "ERROR: Invalid phone versionName in $PHONE_MANIFEST" >&2
        exit 1
        ;;
esac

APK_FILE="$DIST_DIR/picklewatch-phone-v$PHONE_VERSION_NAME.apk"
LEGACY_APK_FILE="$DIST_DIR/picklewatch-phone-debug.apk"

find_sdk_root() {
    for candidate in \
        "${ANDROID_SDK_ROOT:-}" \
        "${ANDROID_HOME:-}" \
        "${HOME:-}/Library/Android/sdk" \
        "${HOME:-}/Android/Sdk"; do
        if [ -n "$candidate" ] \
                && [ -f "$candidate/platforms/android-35/android.jar" ]; then
            printf '%s\n' "$candidate"
            return 0
        fi
    done
    return 1
}

SDK_ROOT=$(find_sdk_root) || {
    echo "ERROR: Android SDK with platforms/android-35/android.jar was not found." >&2
    exit 1
}

BUILD_TOOLS_DIR=
for version in 35.0.0 36.0.0; do
    candidate="$SDK_ROOT/build-tools/$version"
    if [ -x "$candidate/aapt2" ] \
            && [ -x "$candidate/d8" ] \
            && [ -x "$candidate/zipalign" ] \
            && [ -x "$candidate/apksigner" ]; then
        BUILD_TOOLS_DIR="$candidate"
        break
    fi
done

if [ -z "$BUILD_TOOLS_DIR" ]; then
    echo "ERROR: Android build-tools 35.0.0 or 36.0.0 are required." >&2
    exit 1
fi

for command_name in javac jar keytool zip; do
    if ! command -v "$command_name" >/dev/null 2>&1; then
        echo "ERROR: Required command not found: $command_name" >&2
        exit 1
    fi
done

AAPT2="$BUILD_TOOLS_DIR/aapt2"
D8="$BUILD_TOOLS_DIR/d8"
ZIPALIGN="$BUILD_TOOLS_DIR/zipalign"
APKSIGNER="$BUILD_TOOLS_DIR/apksigner"
ANDROID_JAR="$SDK_ROOT/platforms/android-35/android.jar"

rm -rf "$BUILD_DIR"
mkdir -p \
    "$BUILD_DIR/classes" \
    "$BUILD_DIR/dex" \
    "$BUILD_DIR/generated" \
    "$DIST_DIR" \
    "$KEYSTORE_DIR"
rm -f "$APK_FILE" "$APK_FILE.idsig"

"$AAPT2" compile \
    --dir "$ROOT_DIR/phone/res" \
    -o "$BUILD_DIR/resources.zip"

"$AAPT2" link \
    -o "$BUILD_DIR/resources.apk" \
    -I "$ANDROID_JAR" \
    --manifest "$ROOT_DIR/phone/AndroidManifest.xml" \
    --java "$BUILD_DIR/generated" \
    --min-sdk-version 23 \
    --target-sdk-version 35 \
    --version-code "$PHONE_VERSION_CODE" \
    --version-name "$PHONE_VERSION_NAME" \
    "$BUILD_DIR/resources.zip"

find "$ROOT_DIR/phone/src" "$ROOT_DIR/shared/src" "$BUILD_DIR/generated" \
    -type f -name '*.java' -print | LC_ALL=C sort > "$BUILD_DIR/sources.list"

javac \
    -encoding UTF-8 \
    -source 8 \
    -target 8 \
    -Xlint:-options \
    -bootclasspath "$ANDROID_JAR" \
    -d "$BUILD_DIR/classes" \
    @"$BUILD_DIR/sources.list"

jar cf "$BUILD_DIR/classes.jar" -C "$BUILD_DIR/classes" .

"$D8" \
    --release \
    --min-api 23 \
    --lib "$ANDROID_JAR" \
    --output "$BUILD_DIR/dex" \
    "$BUILD_DIR/classes.jar"

cp "$BUILD_DIR/resources.apk" "$BUILD_DIR/unaligned.apk"
(
    cd "$BUILD_DIR/dex"
    zip -q -j "$BUILD_DIR/unaligned.apk" classes.dex
)

"$ZIPALIGN" -f -p 4 \
    "$BUILD_DIR/unaligned.apk" \
    "$BUILD_DIR/aligned.apk"

if [ ! -f "$KEYSTORE_FILE" ]; then
    echo "ERROR: Stable PickleWatch release keystore is missing: $KEYSTORE_FILE" >&2
    exit 1
fi
if [ -z "${PICKLEWATCH_KEYSTORE_PASSWORD:-}" ]; then
    if command -v security >/dev/null 2>&1; then
        PICKLEWATCH_KEYSTORE_PASSWORD=$(
            security find-generic-password \
                -s picklewatch-release-keystore-password -w
        )
    else
        echo "ERROR: Set PICKLEWATCH_KEYSTORE_PASSWORD for release signing" >&2
        exit 1
    fi
fi
export PICKLEWATCH_KEYSTORE_PASSWORD

"$APKSIGNER" sign \
    --ks "$KEYSTORE_FILE" \
    --ks-key-alias "$KEY_ALIAS" \
    --ks-pass env:PICKLEWATCH_KEYSTORE_PASSWORD \
    --key-pass env:PICKLEWATCH_KEYSTORE_PASSWORD \
    --min-sdk-version 23 \
    --v4-signing-enabled false \
    --out "$APK_FILE" \
    "$BUILD_DIR/aligned.apk"

"$ZIPALIGN" -c -p 4 "$APK_FILE"
"$APKSIGNER" verify --verbose "$APK_FILE"

rm -f "$LEGACY_APK_FILE" "$LEGACY_APK_FILE.idsig"
find "$DIST_DIR" -maxdepth 1 -type f -name 'picklewatch-phone-v*.apk' \
    -exec ls -1t {} + \
    | sed -n '4,$p' \
    | while IFS= read -r old_apk; do
        rm -f "$old_apk" "$old_apk.idsig"
    done

echo "Built with Android SDK: $SDK_ROOT"
echo "Build tools: $(basename "$BUILD_TOOLS_DIR")"
echo "Phone version: $PHONE_VERSION_NAME ($PHONE_VERSION_CODE)"
echo "Signed phone APK: $APK_FILE"
