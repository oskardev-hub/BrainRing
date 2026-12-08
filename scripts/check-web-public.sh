#!/usr/bin/env bash
# Public (projector) data paths served by the lamp.
#  - /arena/api/v1/public: binary snapshot kept for older clients; encoder + runtime adapter tests.
#  - /arena/public + /arena/api/v2/public: the projector page. Its "no hidden data" and
#    stale-screen behaviour run against the real ControllerCore in the lamp simulator E2E
#    (tools/lamp-sim/e2e.cjs); the old v1 page decoder test was removed with that page.
set -euo pipefail
root=$(cd "$(dirname "$0")/.." && pwd)
tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT
firmware="$root/source/arena02/firmware/BrainRing"
g++ -std=c++11 -O2 "$firmware/tests/web_public_test.cpp" -o "$tmp/web"
"$tmp/web" >/dev/null
python3 "$firmware/tests/web_public_runtime_test.py"
python3 "$firmware/tools/operator_web_build.py" --check
node --test "$firmware/tools/lamp-sim/stage_popup.test.cjs"
