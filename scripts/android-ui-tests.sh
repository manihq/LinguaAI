#!/usr/bin/env bash
# Runs on the CI emulator: Compose UI tests (including the screenshot tour), then pulls the screenshots.
set -euo pipefail
adb shell settings put global hide_error_dialogs 1 || true
sleep 15
cd android
./gradlew :app:connectedDebugAndroidTest -Pandroid.injected.androidTest.leaveApksInstalledAfterRun=true --stacktrace
mkdir -p ../docs/screenshots
adb pull /sdcard/Android/data/com.manihq.linguaai/files/screenshots/. ../docs/screenshots/
ls -la ../docs/screenshots
