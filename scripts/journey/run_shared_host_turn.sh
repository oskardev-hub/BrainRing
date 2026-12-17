#!/usr/bin/env bash
# Usage: run_shared_host_turn.sh CANDIDATE_ROOT LAMP_SIM OUTPUT [WEB_ROOT]
# Android test class is staged in an isolated workspace, never installed into
# the device or added to ordinary test discovery. WEB_ROOT contains web/arena.
set -euo pipefail
here=$(cd "$(dirname "$0")" && pwd)
root=$(realpath "$1")
export BR_SHARED_LAMP=$(realpath "$2")
out=$(realpath -m "$3")
arena="$root/source/588-2160063/arena02"
fw="$arena/firmware/BrainRing"
export BR_SHARED_WEB=$(realpath "${4:-$fw}")
export BR_SHARED_HELPER="$fw/tools/lamp-sim/web_sim.cjs"
export BR_SHARED_JS="$here/shared_host_turn.cjs"
export BR_SHARED_SHOTS="$out/shots" BR_UI_BUILD_DIR="$out/build"
export BR_TESTS=SharedHostTurnTest
mkdir -p "$out/android/test-ui" "$BR_SHARED_SHOTS"
for file in AndroidManifest.xml run-ui-checks.py res src test-ui; do
  cp -R "$arena/android/$file" "$out/android/"
done
cp "$here/SharedHostTurnTest.java" "$out/android/test-ui/"
cd "$out/android"
python3 run-ui-checks.py --sdks 35
