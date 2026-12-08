#!/usr/bin/env bash
set -euo pipefail
w=$(cd "$(dirname "$0")/.." && pwd)
f="$w/source/arena02/firmware"
a="$w/source/arena02/android"
jdk="$HOME/projects/hardware/obd-dashboard/.android-build/jdk/sysroot/usr/lib/jvm/java-21-openjdk-arm64/bin"
api="$HOME/work/brainring-ota-priority-test7-20261127/android-37.jar"
mkdir -p "$w/reports"
tmp=$(mktemp -d); trap 'rm -rf "$tmp"' EXIT
python3 "$f/BrainRing/tests/network_runtime_test.py"
python3 "$f/BrainRing/tests/desktop_runtime_test.py"
python3 "$f/BrainRing/tests/classic_recovery_runtime_test.py"
python3 "$f/WirelessCommon/tests/current_receiver_test.py"
python3 "$f/WirelessCommon/tests/full_radio_runtime_test.py"
for name in session_mode hold_deadline host_wiring false_start_boundary false_start_wake ble_epoch ble_peer button_bank mode_gate remote_team_press button_ota_evidence command_ingress settings_work settings_record settings_journal settings_replicas settings_storage score_journal input_arbitration audio_runtime sound_routing tone_melody lighting_projection radio_coordinator; do
  g++ -std=c++11 -O2 "$f/BrainRing/tests/${name}_test.cpp" -o "$tmp/test"
  "$tmp/test"
done
for name in radio game_indicator options eco button_input_runtime button_radio_lane; do
  g++ -std=c++11 -O2 -I"$f/WirelessCommon" "$f/WirelessCommon/tests/${name}_test.cpp" -o "$tmp/test"
  "$tmp/test"
done
mkdir "$tmp/classes"
"$jdk/javac" -source 8 -target 8 -encoding UTF-8 -cp "$api" -d "$tmp/classes" "$a"/src/com/quizbuzzer/kolyademo/*.java
"$jdk/javac" -encoding UTF-8 -cp "$tmp/classes:$api" -d "$tmp/classes" "$a/test/ArchitecturePolicyTest.java" "$a/test/OperationLifecycleTest.java" "$a/test/ScopedBlePacketTest.java" "$a/test/ControllerScoreHistoryTest.java" "$a/test/ReleaseAssetSourceTest.java"
"$jdk/java" -cp "$tmp/classes:$api" com.quizbuzzer.kolyademo.ArchitecturePolicyTest
"$jdk/java" -cp "$tmp/classes:$api" com.quizbuzzer.kolyademo.OperationLifecycleTest
"$jdk/java" -cp "$tmp/classes:$api" com.quizbuzzer.kolyademo.ReleaseAssetSourceTest
g++ -std=c++11 -O2 "$f/BrainRing/tests/scoped_ble_test.cpp" -o "$tmp/scoped-ble"
"$tmp/scoped-ble"
snapshot=$("$tmp/scoped-ble" snapshot)
verdict=$("$jdk/java" -cp "$tmp/classes:$api" com.quizbuzzer.kolyademo.ScopedBlePacketTest "$snapshot")
"$tmp/scoped-ble" "$verdict"
g++ -std=c++11 -O2 "$f/BrainRing/tests/score_history_ble_test.cpp" -o "$tmp/score-history"
history=$("$tmp/score-history")
undo=$("$jdk/java" -cp "$tmp/classes:$api" com.quizbuzzer.kolyademo.ControllerScoreHistoryTest "$history")
"$tmp/score-history" "$undo"
printf 'PASS architecture smoke suite (not full release gate)\n'
