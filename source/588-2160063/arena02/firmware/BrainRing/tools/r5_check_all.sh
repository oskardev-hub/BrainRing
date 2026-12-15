#!/bin/bash
# BrainRing Arena R5: all host-side checks in one run (no hardware needed).
#   bash tools/r5_check_all.sh            from firmware/BrainRing
# Needs: g++ with libcrypto, python3, node with playwright (NODE_PATH may point
# to it) and Chromium (BR_CHROMIUM=/path if Playwright cannot find one).
# Optional: ANDROID_SDK_ROOT for the Android LAN allowlist check.
set -u
cd "$(dirname "$0")/.."
FW=$PWD; ROOT=$(realpath ../../../../..); TMP=$(mktemp -d); trap 'rm -rf "$TMP"' EXIT
pass=0; fail=0
ok(){ echo "PASS $*"; pass=$((pass+1)); }
bad(){ echo "FAIL $*"; fail=$((fail+1)); }

echo "== native lamp tests (tests/*.cpp, tests/*.py)"
for t in tests/*.cpp; do n=$(basename "$t" .cpp); arg=
  [[ $n == scenario_package_store_test ]] && arg=$ROOT
  if g++ -std=gnu++17 -O1 -w -Isrc/runtime -Isrc -Isrc/arena -I../WirelessCommon -I../WirelessButtons/src -Itests \
       "$t" -o "$TMP/$n" -lcrypto -lpthread 2>"$TMP/$n.cerr"; then
    if timeout 180 "$TMP/$n" $arg >"$TMP/$n.out" 2>&1; then ok "$n"; else bad "$n"; tail -3 "$TMP/$n.out"; fi
  else bad "$n (compile)"; tail -3 "$TMP/$n.cerr"; fi
done
for t in tests/*.py; do n=$(basename "$t" .py)
  if timeout 180 python3 "$t" >"$TMP/$n.out" 2>&1; then ok "$n"; else bad "$n"; tail -3 "$TMP/$n.out"; fi
done

echo "== simulator + browser («Покоління 12–18», USB page)"
g++ -std=c++17 -O1 -Isrc/runtime tools/lamp-sim/lamp_sim.cpp -lcrypto -o "$TMP/lamp-sim" || { bad lamp-sim build; exit 1; }
python3 tools/lamp-sim/make_demo_game.py "$TMP/demo.zip" >/dev/null
port=18900
browser(){ port=$((port+1)); local n=$1; shift
  if out=$(BR_OG_TEST_PORT=$port BR_SIM_PORT=$port timeout 400 node "tools/lamp-sim/$n" "$@" 2>&1); then ok "$n"; else bad "$n"; echo "$out" | grep -v '^\s*at ' | tail -5; fi; }
for n in original_smoke.cjs original_r5_e2e.cjs original_scoring_e2e.cjs original_takeover_e2e.cjs original_reconnect_e2e.cjs \
         original_mobile_e2e.cjs original_edition_e2e.cjs original_editor_features.cjs; do browser $n "$TMP/lamp-sim" "$FW"; done
browser original_zip_e2e.cjs "$TMP/lamp-sim" "$FW" "$TMP/demo.zip"
browser original_screens.cjs "$TMP/lamp-sim" "$FW" "$TMP/demo.zip" "$TMP/screens"
browser original_tx_stress.cjs "$TMP/lamp-sim" "$FW" 300
browser usb_owner_page.test.cjs "$(realpath ../../android/assets/owner.html)"
if node --test tools/lamp-sim/original_stability.test.cjs >"$TMP/stab.out" 2>&1; then ok original_stability.test.cjs; else bad original_stability.test.cjs; tail -5 "$TMP/stab.out"; fi
echo "== classic operator (regression)"
for n in classic_flow_e2e.cjs operator_533_regressions.cjs operator_confirmation_scope.cjs operator_poll_race.cjs network_e2e.cjs; do browser $n "$TMP/lamp-sim" "$FW/web/operator"; done

if [[ -n "${ANDROID_SDK_ROOT:-}" ]]; then
  echo "== Android"
  if (cd ../../android && bash checks/run-lan-check.sh) >"$TMP/lan.out" 2>&1; then ok android LAN allowlist; else bad android LAN allowlist; tail -5 "$TMP/lan.out"; fi
fi
echo "== total: $pass passed, $fail failed"
exit $((fail>0))
