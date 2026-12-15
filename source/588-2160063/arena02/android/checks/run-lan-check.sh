#!/bin/bash
# R5: the APK forwards only allowlisted «Покоління 12–18» requests to the lamp.
# Checks that every request form the console sends (transactions, hall telemetry)
# passes and that writes from the hall or unknown operations do not.
#   ANDROID_SDK_ROOT=... bash checks/run-lan-check.sh
set -euo pipefail
cd "$(dirname "$0")/.."
API="${BR_COMPILE_API:-$(ls -d "$ANDROID_SDK_ROOT"/platforms/android-*/android.jar | sort -V | tail -1)}"
T=$(mktemp -d); trap 'rm -rf "$T"' EXIT
mkdir -p "$T/src/com/quizbuzzer/kolyademo"
cp src/com/quizbuzzer/kolyademo/ArenaOperatorLan.java checks/LanCheck.java "$T/src/com/quizbuzzer/kolyademo/"
javac -cp "$API" -d "$T/out" "$T"/src/com/quizbuzzer/kolyademo/*.java
java -cp "$T/out:$API" com.quizbuzzer.kolyademo.LanCheck
