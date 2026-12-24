#!/bin/sh
# Builds MIXXXO.apk without Android Studio or Gradle:
# aapt2 (resources) + javac + d8 (dex) + zipalign + apksigner.
# Needs a JDK and the Android SDK (tools/install-android-sdk.sh).
set -eu
cd "$(dirname "$0")"

SDK="${ANDROID_HOME:-$HOME/Android/Sdk}"
BT="$SDK/build-tools/36.0.0"
JAR="$SDK/platforms/android-36/android.jar"
if [ ! -x "$BT/aapt2" ] || [ ! -f "$JAR" ]; then
    echo "Android SDK not found in $SDK - run: sh tools/install-android-sdk.sh" >&2
    exit 1
fi

B=build
rm -rf "$B"
mkdir -p "$B/gen" "$B/classes" "$B/dex"

"$BT/aapt2" compile --dir res -o "$B/res.zip"
"$BT/aapt2" link -o "$B/base.apk" -I "$JAR" --manifest AndroidManifest.xml --java "$B/gen" "$B/res.zip"
# shellcheck disable=SC2046
javac -encoding UTF-8 --release 17 -Xlint:all,-options -classpath "$JAR" -d "$B/classes" \
    $(find src "$B/gen" -name '*.java')
# shellcheck disable=SC2046
"$BT/d8" --release --min-api 23 --lib "$JAR" --output "$B/dex" $(find "$B/classes" -name '*.class')

cp "$B/base.apk" "$B/unsigned.apk"
(cd "$B/dex" && zip -q -X ../unsigned.apk classes.dex)
"$BT/zipalign" -f -p 4 "$B/unsigned.apk" "$B/aligned.apk"

# Own signing key, made once. Keep it: updates must be signed with the same key.
KS=mixxxo.keystore
if [ ! -f "$KS" ]; then
    keytool -genkeypair -keystore "$KS" -storepass mixxxo -keypass mixxxo -alias mixxxo \
        -keyalg RSA -keysize 2048 -validity 10000 -dname "CN=MIXXXO" >/dev/null 2>&1
fi
"$BT/apksigner" sign --ks "$KS" --ks-pass pass:mixxxo --key-pass pass:mixxxo \
    --v4-signing-enabled false --out MIXXXO.apk "$B/aligned.apk"
"$BT/apksigner" verify MIXXXO.apk
echo "built $(pwd)/MIXXXO.apk"
