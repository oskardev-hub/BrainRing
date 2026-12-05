#!/usr/bin/env bash
set -euo pipefail
w=$(cd "$(dirname "$0")" && pwd)
f="$w/source/arena02/firmware"
a="$w/source/arena02/android"
jdk="$HOME/projects/hardware/obd-dashboard/.android-build/jdk/sysroot/usr/lib/jvm/java-21-openjdk-arm64/bin"
api="$HOME/work/brainring-ota-priority-test7-20261127/android-37.jar"
mkdir -p "$w/reports"
tmp=$(mktemp -d); trap 'rm -rf "$tmp"' EXIT
python3 "$w/source/arena02/contracts/generate-managed-registry.py" --check
python3 "$f/BrainRing/tests/network_runtime_test.py"
python3 "$f/BrainRing/tests/show_authority_runtime_test.py"
python3 "$f/BrainRing/tests/show_storage_lane_test.py"
g++ -std=c++11 -O2 -pthread "$f/BrainRing/tests/managed_transaction_test.cpp" -o "$tmp/test"
"$tmp/test"
python3 "$f/WirelessCommon/tests/current_receiver_test.py"
python3 "$f/WirelessCommon/tests/full_radio_runtime_test.py"
for name in session_mode authority_gate managed_lease managed_round show_recovery_gesture quiz_entry false_start_boundary false_start_wake ble_epoch ble_peer button_bank mode_gate remote_team_press button_ota_evidence command_ingress settings_work settings_record settings_journal settings_replicas settings_storage input_arbitration audio_runtime sound_routing tone_melody lighting_projection radio_coordinator; do
  g++ -std=c++11 -O2 "$f/BrainRing/tests/${name}_test.cpp" -o "$tmp/test"
  "$tmp/test"
done
g++ -std=c++11 -O2 "$f/BrainRing/tests/managed_wire_test.cpp" -o "$tmp/test"
"$tmp/test" "$w/source/arena02/contracts/managed-v2-golden.hex"
for name in radio game_indicator options eco button_input_runtime button_radio_lane; do
  g++ -std=c++11 -O2 -I"$f/WirelessCommon" "$f/WirelessCommon/tests/${name}_test.cpp" -o "$tmp/test"
  "$tmp/test"
done
mkdir "$tmp/classes"
"$jdk/javac" -source 8 -target 8 -encoding UTF-8 -cp "$api" -d "$tmp/classes" "$a"/src/com/quizbuzzer/kolyademo/*.java
"$jdk/javac" -encoding UTF-8 -cp "$tmp/classes:$api" -d "$tmp/classes" "$a/test/ArchitecturePolicyTest.java" "$a/test/OperationLifecycleTest.java" "$a/test/ManagedWireTest.java" "$a/test/HardwareFactStreamTest.java" "$a/test/RoundWireTest.java"
"$jdk/java" -cp "$tmp/classes:$api" com.quizbuzzer.kolyademo.ArchitecturePolicyTest
"$jdk/java" -cp "$tmp/classes:$api" com.quizbuzzer.kolyademo.OperationLifecycleTest
"$jdk/java" -cp "$tmp/classes:$api" com.quizbuzzer.kolyademo.ManagedWireTest "$w/source/arena02/contracts/managed-v2-golden.hex"
g++ -std=c++11 -O2 "$f/BrainRing/tests/managed_fact_fixture.cpp" -o "$tmp/test"
"$tmp/test" > "$tmp/facts.hex"
"$jdk/java" -cp "$tmp/classes:$api" com.quizbuzzer.kolyademo.HardwareFactStreamTest "$tmp/facts.hex"
# Real JVM commands, independent golden bytes, serialized C++ executor, JVM receipt.
"$jdk/java" -cp "$tmp/classes:$api" com.quizbuzzer.kolyademo.RoundWireTest emit > "$tmp/commands.hex"
cmp "$tmp/commands.hex" "$w/source/arena02/contracts/managed-round-golden.hex"
g++ -std=c++11 -O2 "$f/BrainRing/tests/managed_round_executor_test.cpp" -o "$tmp/test"
"$tmp/test" "$tmp/commands.hex" > "$tmp/acks.hex"
"$jdk/java" -cp "$tmp/classes:$api" com.quizbuzzer.kolyademo.RoundWireTest "$tmp/acks.hex"
printf 'PASS architecture smoke suite (not full release gate)\n'
