#!/usr/bin/env bash
# JVM model tests for the Android app without an emulator: the BLE fakes in
# test-ble-fakes replace android.bluetooth/os/content, test-jvm-stubs replaces
# UpdateCoordinator (the real one needs MainActivity), and javac pulls only the
# classes the tests reach (-sourcepath). Needs:
#   BR_TEST_DEPS  directory with android-all-15-robolectric-12650502.jar and json.jar
#                 (org.robolectric:android-all, org.json:json from Maven Central)
#   ANDROID_SDK_ROOT + BR_COMPILE_API for the aapt2-generated R.java (run build-arena-apk.sh first
#                 or set BR_R_JAVA_DIR to a directory with com/quizbuzzer/kolyademo/R.java)
set -euo pipefail
cd "$(dirname "$0")"
: "${BR_TEST_DEPS:?Set BR_TEST_DEPS}"
R="${BR_R_JAVA_DIR:-build/arena/gen}"
[[ -f "$R/com/quizbuzzer/kolyademo/R.java" ]] || { echo "R.java missing: run build-arena-apk.sh first" >&2; exit 2; }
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
  case "$n" in LightFrames|ControllerScoreHistoryTest|ScopedBlePacketTest) continue;; esac # driven by firmware cross-check scripts
  grep -q '^package com.quizbuzzer' "$t" && cls=com.quizbuzzer.kolyademo.$n || cls=$n
  if out=$(java -cp "$B:$CP" "$cls" 2>&1); then
    if [[ $known == *" $n "* ]]; then fail=$((fail+1)); echo "XPASS $n: now passes, remove it from test/KNOWN-FAILING.txt"
    else pass=$((pass+1)); echo "PASS $n: $(echo "$out" | tail -1 | cut -c1-120)"; fi
  elif [[ $known == *" $n "* ]]; then xfail=$((xfail+1)); echo "XFAIL $n (known, test/KNOWN-FAILING.txt): $(echo "$out" | grep -m1 -E 'Error|Exception' | cut -c1-160)"
  else fail=$((fail+1)); echo "FAIL $n"; echo "$out" | tail -5; fi
done
echo "jvm model programs: $pass passed, $fail failed, $xfail known failures"
[[ $fail == 0 ]]
