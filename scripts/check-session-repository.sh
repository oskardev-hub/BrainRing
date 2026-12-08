#!/usr/bin/env bash
set -euo pipefail
w=$(cd "$(dirname "$0")/.." && pwd)
cd "$w/source/arena02/android"
jdk=$HOME/projects/hardware/obd-dashboard/.android-build/jdk/sysroot/usr/lib/jvm/java-21-openjdk-arm64/bin
api=$HOME/work/brainring-ota-priority-test7-20261127/android-37.jar
lab=$HOME/work/brainring-virtual-lab-20261128/apk-lab/native-ui
t=$(mktemp -d); trap 'rm -rf "$t"' EXIT
"$jdk/javac" -source 8 -target 8 -encoding UTF-8 -cp "$api" -d "$t" src/com/quizbuzzer/kolyademo/*.java
cp="$t:$api:$(printf '%s:' "$lab"/deps/*.jar)"
"$jdk/javac" -encoding UTF-8 -cp "$cp" -d "$t" test-ui/SessionRepositoryTest.java
timeout 90 "$jdk/java" -Xmx1400m -Djava.awt.headless=true -Drobolectric.enabledSdks=35 -Drobolectric.offline=true -Drobolectric.dependency.dir="$lab/runtime" --add-opens=java.base/java.lang=ALL-UNNAMED --add-opens=java.base/java.util=ALL-UNNAMED -cp "$cp" org.junit.runner.JUnitCore com.quizbuzzer.kolyademo.SessionRepositoryTest
