#!/usr/bin/env bash
# Opt-in targeted regression. Offline Robolectric Android 17 framework; no GATT radio.
set -euo pipefail
root=$(cd "$(dirname "$0")/../.." && pwd)
android="$root/source/588-2160063/arena02/android"
: "${BR_RUNTIME_DIR:?Directory with Android-17 Robolectric runtime}"
: "${BR_TEST_DEPS:?Robolectric 4.18.1, Android-all 17, JUnit and AndroidX dependencies}"
: "${BR_COMPILE_API:?Path to Android SDK 37 android.jar}"
: "${BR_BUILD_TOOLS:?Path to Android build-tools with aapt2}"
test -r "$BR_RUNTIME_DIR/android-all-17-robolectric-16653203.jar"
run=$(mktemp -d "${TMPDIR:-/tmp}/brainring-android17-ble.XXXXXXXX")
echo "Independent Android 17 test output: $run"
mkdir -p "$run/gen" "$run/deps"
for jar in "$BR_TEST_DEPS"/*.jar; do ln -s "$(realpath "$jar")" "$run/deps/"; done
# The project runner extracts its AndroidX AARs; never write into a shared cache.
for aar in "$BR_TEST_DEPS"/*.aar; do
  [ -e "$aar" ] || continue
  name=$(basename "$aar" .aar)
  if [ ! -e "$run/deps/$name.jar" ]; then cp "$aar" "$run/deps/"; fi
done
export BR_TEST_DEPS="$run/deps" BR_UI_BUILD_DIR="$run/build" BR_RESOURCE_APK="$run/resources.apk" BR_R_JAVA_DIR="$run/gen" BR_PREVIEW_DIR="$run/previews" BR_PLAIN_ANDROID_ALL=1
export BR_RUNTIME_DIR=$(realpath "$BR_RUNTIME_DIR") BR_COMPILE_API=$(realpath "$BR_COMPILE_API") BR_BUILD_TOOLS=$(realpath "$BR_BUILD_TOOLS")
"$BR_BUILD_TOOLS/aapt2" compile --dir "$android/res" -o "$run/res.zip"
"$BR_BUILD_TOOLS/aapt2" link --custom-package com.quizbuzzer.kolyademo --manifest "$android/AndroidManifest.xml" -I "$BR_COMPILE_API" -A "$android/assets" --java "$run/gen" -o "$BR_RESOURCE_APK" "$run/res.zip"
# Keep only classes that declare API 37; they use official Android APIs or explicit test doubles.
export BR_TESTS=BleFrameworkContractTest,ActivityModernTest,KnownKitEntryTest,SessionActivityLifecycleTest,BleGameRoundEvidenceTest,BleVisitLifecycle610Test,PermissionDiscoveryAndroid17Test,PassiveLampWatchAndroid17Test,SavedLampAccessDenialTest,BleGameReadinessTest
(cd "$android" && python3 -B run-ui-checks.py --sdks 37) 2>&1 | tee "$run/runner.log"
grep -Eq '^OK \([1-9][0-9]* tests?\)' "$run/runner.log"
grep -q 'actual Android framework API37' "$run/runner.log"
(cd "$root" && python3 -B scripts/journey/ble_restore_replay.py --sdk 37) 2>&1 | tee "$run/packets.log"
echo "PASS Android 17 FRAMEWORK (not an Android emulator or real Pixel/ESP)."
