#!/bin/bash
# Build the test-only APK with the same local debug keystore as the app.
set -euo pipefail
cd "$(dirname "$0")"
sdk="${ANDROID_HOME:?Set ANDROID_HOME}"
export PATH="$sdk/build-tools/37.0.0:$PATH"
api="$sdk/platforms/android-37.0/android.jar"
d=$(mktemp -d)
javac --release 17 -classpath "$api" -d "$d" Inspect.java
d8 --lib "$api" --min-api 35 --output "$d" "$d"/org/hc14/os4compare/*.class
aapt2 link -I "$api" --manifest AndroidManifest.xml -o "$d/unsigned.apk"
jar --update --file "$d/unsigned.apk" -C "$d" classes.dex
zipalign -f 4 "$d/unsigned.apk" "$d/aligned.apk"
apksigner sign --ks "$HOME/.android/debug.keystore" --ks-pass pass:android --out "$d/observe.apk" "$d/aligned.apk"
apksigner verify "$d/observe.apk"
echo "$d/observe.apk"
