#!/bin/sh
# Runs the on-device tests (app/src/androidTest) on the connected device or emulator WITHOUT uninstalling the app
# afterwards: Gradle's connectedDebugAndroidTest removes the app when it is done, and with it the app's data (setup,
# chosen drive, backup key). Here the debug app and its tests are installed, run with `am instrument`, and left as they are.
set -eu
app_id=$(sed -n 's/^APP_ID=//p' app.properties)
app_id=${APP_ID:-$app_id}
./gradlew installDebug installDebugAndroidTest -q
out=$(adb shell am instrument -w -r "$app_id.test/androidx.test.runner.AndroidJUnitRunner")
echo "$out" | grep -E "^INSTRUMENTATION_STATUS: (class|test)=|^OK|^FAILURES|^Tests run" || true
# `am instrument` exits 0 even when tests fail: read its result.
echo "$out" | grep -q "^OK (" || { echo "$out" | tail -40; echo "on-device tests: FAILED"; exit 1; }
echo "on-device tests: OK"
