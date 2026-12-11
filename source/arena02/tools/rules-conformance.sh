#!/usr/bin/env bash
# Runs the same randomized scripts (1920 runs, 64 rule configurations) through the lamp rules
# (firmware/BrainRing/src/runtime/ControllerCore.h) and the app rules (android Game.java)
# and fails on the first difference in phase, answering team, question, scores or attempts.
set -euo pipefail
H="$(cd "$(dirname "$0")" && pwd)"; T="$(mktemp -d)"
g++ -std=c++17 -DBRAINRING_WIRELESS=1 "$H/conformance/lamp_rules_trace.cpp" -o "$T/lamp"
mkdir -p "$T/cls"
SRC="$H/../android/src/com/quizbuzzer/kolyademo"
javac -d "$T/cls" "$H/conformance/AppRulesTrace.java" "$SRC/Game.java" 2>&1 | grep -v JAVA_ || true
"$T/lamp" > "$T/lamp.txt"; java -cp "$T/cls" com.quizbuzzer.kolyademo.AppRulesTrace > "$T/app.txt" 2>/dev/null
python3 -I "$H/conformance/compare.py" "$T/lamp.txt" "$T/app.txt"
