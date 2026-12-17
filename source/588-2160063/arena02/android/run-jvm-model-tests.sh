#!/usr/bin/env bash
# JVM model tests for the Android app without an emulator: the BLE fakes in
# test-ble-fakes replace android.bluetooth/os/content, test-jvm-stubs replaces
# UpdateCoordinator (the real one needs MainActivity), and javac pulls only the
# classes the tests reach (-sourcepath). Needs:
#   BR_TEST_DEPS  directory with android-all-15-robolectric-12650502.jar and json.jar
#                 (org.robolectric:android-all, org.json:json from Maven Central)
#   ANDROID_SDK_ROOT + BR_COMPILE_API for the aapt2-generated R.java (run build-arena-apk.sh first
#                 or set BR_R_JAVA_DIR to a directory with com/quizbuzzer/kolyademo/R.java)
#   Companion firmware/BrainRing checkout and g++ (C++17), for the two wire contracts.
set -euo pipefail
cd "$(dirname "$0")"
: "${BR_TEST_DEPS:?Set BR_TEST_DEPS}"
R="${BR_R_JAVA_DIR:-build/arena/gen}"
[[ -f "$R/com/quizbuzzer/kolyademo/R.java" ]] || { echo "R.java missing: run build-arena-apk.sh first" >&2; exit 2; }
FW_TESTS=../firmware/BrainRing/tests
[[ -f "$FW_TESTS/scoped_ble_test.cpp" && -f "$FW_TESTS/score_history_ble_test.cpp" ]] || {
  echo "BLE contracts require the adjacent firmware/BrainRing tree; use the full project checkout." >&2; exit 2;
}
command -v g++ >/dev/null || { echo "BLE contracts require g++ with C++17 support." >&2; exit 2; }
CP="$BR_TEST_DEPS/json.jar:$BR_TEST_DEPS/android-all-15-robolectric-12650502.jar"
B=build/jvm-model; rm -rf "$B"; mkdir -p "$B/protocols"
python3 - "$B/protocols" <<'PY'
import sys
from pathlib import Path
out = Path(sys.argv[1]); src = Path('src/com/quizbuzzer/kolyademo')
for name in ['WirelessScreen', 'TeamExtension']:  # only their pure protocol method
    t = (src / (name + '.java')).read_text(); start = t.index('static boolean response'); pos = t.index('{', start); level = 1; end = pos + 1
    while level:
        level += {'{': 1, '}': -1}.get(t[end], 0); end += 1
    (out / (name + '.java')).write_text('package com.quizbuzzer.kolyademo; final class ' + name + '{' + t[start:end] + '}')
PY
java com.sun.tools.javac.Main -nowarn -encoding UTF-8 -cp "$CP" -sourcepath "src:$R" -d "$B" \
  $(find test-ble-fakes test-jvm-stubs -name '*.java') "$B"/protocols/*.java test/*.java
pass=0; fail=0; xfail=0
known=" $(sed -e 's/#.*//' -e 's/|.*//' test/KNOWN-FAILING.txt 2>/dev/null | tr -s ' \n' ' ') "
for t in test/*.java; do
  n=$(basename "$t" .java); grep -q 'static void main' "$t" || continue
  # LightFrames only prints pixels. The two wire programs consume C++ fixtures below.
  case "$n" in LightFrames|ControllerScoreHistoryTest|ScopedBlePacketTest) continue;; esac
  grep -q '^package com.quizbuzzer' "$t" && cls=com.quizbuzzer.kolyademo.$n || cls=$n
  if out=$(java -cp "$B:$CP" "$cls" 2>&1); then
    if [[ $known == *" $n "* ]]; then fail=$((fail+1)); echo "XPASS $n: now passes, remove it from test/KNOWN-FAILING.txt"
    else pass=$((pass+1)); echo "PASS $n: $(echo "$out" | tail -1 | cut -c1-120)"; fi
  elif [[ $known == *" $n "* ]]; then xfail=$((xfail+1)); echo "XFAIL $n (known, test/KNOWN-FAILING.txt): $(echo "$out" | grep -m1 -E 'Error|Exception' | cut -c1-160)"
  else fail=$((fail+1)); echo "FAIL $n"; echo "$out" | tail -5; fi
done
echo "jvm model programs: $pass passed, $fail failed, $xfail known failures"
[[ $fail == 0 ]]

# Testing each endpoint alone misses wire drift. The lamp serializes a real
# snapshot, Android interprets it, and the lamp decides the resulting command.
wire_roundtrip() {
  local fixture=$1 model=$2 frame response
  shift 2
  echo "Checking BLE contract: $fixture -> $model -> $fixture"
  g++ -std=c++17 -O1 "$FW_TESTS/$fixture.cpp" -o "$B/$fixture"
  frame=$("$B/$fixture" "$@")
  [[ $frame =~ ^([0-9a-fA-F]{2})+$ ]] || { echo "Invalid $fixture output" >&2; exit 1; }
  response=$(java -cp "$B:$CP" "com.quizbuzzer.kolyademo.$model" "$frame")
  [[ $response =~ ^[0-9a-fA-F]{40}$ ]] || { echo "Expected a 20-byte command from $model" >&2; exit 1; }
  "$B/$fixture" "$response"
}
wire_roundtrip scoped_ble_test ScopedBlePacketTest snapshot
wire_roundtrip score_history_ble_test ControllerScoreHistoryTest
echo "BLE round trips: 2 passed (verdict, score compensation)"
