#!/bin/sh
# Installs the parts of the Android SDK that MIXXXO needs (build-tools 36,
# platform android-36, platform-tools with adb) into ~/Android/Sdk, without
# root and without Android Studio. Downloads from Google's SDK server and
# checks every file against the checksum Google publishes for it.
#
# The Android SDK comes under Google's license, which you accept by installing:
#   https://developer.android.com/studio/terms
#
#   sh tools/install-android-sdk.sh --accept-android-sdk-license
set -eu

if [ "${1:-}" != "--accept-android-sdk-license" ]; then
    echo "The Android SDK is licensed by Google: https://developer.android.com/studio/terms"
    echo "Run again with --accept-android-sdk-license to accept it and install."
    exit 1
fi

SDK="${ANDROID_HOME:-$HOME/Android/Sdk}"
REPO=https://dl.google.com/android/repository
# target folder | file | sha1 (from Google's repository2-3.xml)
PACKAGES="build-tools/36.0.0|build-tools_r36_linux.zip|b0b6376977657e8ad9b969bacf4093601da2c6fb
platforms/android-36|platform-36_r02.zip|2c1a80dd4d9f7d0e6dd336ec603d9b5c55a6f576
platform-tools|platform-tools_r37.0.3-linux.zip|e1579b288a7ae4e9bc28dedec6a154d78b3c04ed"

WORK=$(mktemp -d)
trap 'rm -rf "$WORK"' EXIT
mkdir -p "$SDK"

echo "$PACKAGES" | while IFS='|' read -r target file sha; do
    if [ -e "$SDK/$target" ]; then
        echo "already there: $target"
        continue
    fi
    echo "downloading $file"
    curl -fsS -o "$WORK/$file" "$REPO/$file"
    if [ "$(sha1sum "$WORK/$file" | cut -d' ' -f1)" != "$sha" ]; then
        echo "CHECKSUM MISMATCH: $file - stopping." >&2
        exit 1
    fi
    echo "  ok  $file"
    rm -rf "$WORK/x"
    mkdir "$WORK/x"
    unzip -q "$WORK/$file" -d "$WORK/x"
    top=$(ls "$WORK/x")
    if [ "$(echo "$top" | wc -l)" != 1 ]; then
        echo "unexpected layout in $file" >&2
        exit 1
    fi
    mkdir -p "$(dirname "$SDK/$target")"
    mv "$WORK/x/$top" "$SDK/$target"
done

"$SDK/build-tools/36.0.0/aapt2" version
"$SDK/platform-tools/adb" version | head -n 1
echo "done. Android SDK in $SDK"
