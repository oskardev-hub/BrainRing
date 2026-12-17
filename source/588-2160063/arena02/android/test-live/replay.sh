#!/usr/bin/env bash
# Local Android -> native ScenarioService replay. No target phone, radio, keys or network.
set -euo pipefail
here="$(cd "$(dirname "$0")" && pwd)"
source_root="$(cd "$here/.." && pwd)"
fw="$(cd "$source_root/../firmware/BrainRing" && pwd)"
if [[ $# -lt 1 || $# -gt 2 ]]; then
  echo 'Usage: bash replay.sh NEW_OUTPUT [OWNER_JSON_DIRECTORY | --pictures-only]' >&2
  exit 2
fi
: "${BR_TEST_DEPS:?Set BR_TEST_DEPS to the local API 35 test dependency directory}"
: "${BR_RUNTIME_DIR:?Set BR_RUNTIME_DIR to the local Robolectric SDK directory}"
: "${BR_RESOURCE_APK:?Set BR_RESOURCE_APK to the compiled Android resource package}"
mkdir -p "$(dirname "$1")"
mkdir "$1" # keep older runs intact
out="$(cd "$1" && pwd)"
mkdir "$out/android"
cp -R "$source_root"/{AndroidManifest.xml,res,src,test-ui,run-ui-checks.py} "$out/android/"
cp "$here/LiveHostPictures.java" "$out/android/test-ui/"
export BR_UI_BUILD_DIR="$out/build" BR_PREVIEW_DIR="$out/previews"
export BR_TESTS=LiveHostPictures
unset BR_SIGNED_FIXTURE BR_MISHA_DIR
if [[ "${2:-}" != "--pictures-only" ]]; then
  g++ -std=c++17 -O0 -I"$fw/tests" "$here/live_stage_bridge.cpp" -o "$out/bridge"
  export BR_LIVE_BRIDGE="$out/bridge"
  cp "$here/LiveLampBridgeTest.java" "$out/android/test-ui/"
  fixture=LiveLampBridgeTest
  if [[ $# == 2 ]]; then
    export BR_MISHA_DIR="$(cd "$2" && pwd)"
    for name in original tournament; do
      test -s "$BR_MISHA_DIR/$name.json" || { echo "Missing $name.json" >&2; exit 2; }
    done
    cp "$here/LiveOwnerJourneyTest.java" "$out/android/test-ui/"
    fixture=LiveOwnerJourneyTest
  else
    echo "Synthetic replay only. No owner scenarios loaded."
  fi
  export BR_TESTS="LiveStageFlowTest,StageJourneyTest,RestoredRoundJourneyTest,HostGameFlowTest,LiveHostPictures,$fixture"
fi
python3 "$out/android/run-ui-checks.py" --sdks 35 2>&1 | tee "$out/replay.log"
