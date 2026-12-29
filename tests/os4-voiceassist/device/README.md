# Verify the Xiaomi assistant contract on ART

This test has its own Android UID, requests no permissions, and never starts
the assistant, the translation service, or WeChat. It loads only APKs matching
the expected SHA-256 values. Use a trusted local build of HyperCeiler. The
supported assistant is 8.2.100.12415 (508002100).

Set ANDROID_HOME, select the device using ANDROID_SERIAL, and set HC_APK to
the local APK currently installed on the device. The build script uses Android
SDK 37.0, JDK 17 or newer and the standard local Android debug keystore.

```sh
apk=$(bash build.sh)
adb install -t "$apk"
sha=$(sha256sum "$HC_APK" | cut -d' ' -f1)
adb shell am instrument -w -r -e hcSha256 "$sha" org.hyperceiler.tests.voice/.VoiceCheck
adb uninstall org.hyperceiler.tests.voice
```

A pass confirms the method signatures, the original read-only set in the
installed service, and the packaged policy under a simulated foreground
package. The test checks default behavior, automatic requests, an explicit
manual request, subsequent cleanup, retirement and set identity. It cannot
establish that a user action triggers a translation or displays correct text.
Use a non-personal sample page for a separate end-to-end test.
