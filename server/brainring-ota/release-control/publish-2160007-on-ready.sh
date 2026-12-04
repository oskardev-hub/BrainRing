#!/bin/bash
set -euo pipefail
base=/home/ubuntu/bots/brainring-ota
w=/home/ubuntu/work/brainring-checkpoint-compat-20261127
lamp="$w/release/BrainRing_Controller_2160007_APP_0x10000.bin"
# This one job only watches the exact already-requested build. No arbitrary
# input, indefinite retries or execution of uploaded code.
for i in $(seq 1 120); do
 python3 "$base/release-control/policy.py" check-owner-test >/dev/null
 if test -s "$lamp" && grep -q '\[SUCCESS\]' "$w/reports/build-lamp.log"; then
   python3 "$base/release-control/publish_candidate.py" "$w" 2160007
   curl -fsS --max-time 15 https://brainring-ota.oskarpp.pp.ua/health
   tmp=$(mktemp); trap 'rm -f "$tmp"' EXIT
   curl -fsS --max-time 30 -o "$tmp" -w '\nPACKAGE HTTP %{http_code} %{size_download}\n' https://brainring-ota.oskarpp.pp.ua/v2/current/package.brota
   cat "$w/release/manifest-2160007.bin" "$lamp" "$w/release/BrainRing_Button_2160007_APP.bin" | cmp - "$tmp"
   echo 'PUBLIC PACKAGE VERIFIED'
   exit 0
 fi
 if grep -q '\[FAILED\]' "$w/reports/build-lamp.log"; then echo 'Build failed; not published'; exit 1; fi
 sleep 15
done
echo 'Build not ready within 30 min; not published'; exit 1
