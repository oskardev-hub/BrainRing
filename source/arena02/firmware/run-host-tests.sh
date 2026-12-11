#!/usr/bin/env bash
# Host-side C++ checks for the lamp and wireless-common code. No hardware, no hardcoded paths.
# Needs g++ and OpenSSL headers (libssl-dev). Usage: firmware/run-host-tests.sh [-j N]
set -u
HERE="$(cd "$(dirname "$0")" && pwd)"; OUT="$(mktemp -d)"; J=8; [[ "${1:-}" == -j ]] && J="${2:-8}"
run_one(){ # dir name extra-flags...
  local dir="$1" f="$2"; shift 2; local n; n="$(basename "$f" .cpp)"
  if ! g++ -std=c++17 -O1 "$@" "$dir/$f" -lcrypto -o "$OUT/$n" 2>"$OUT/$n.err"; then echo "FAIL-COMPILE $n"; return; fi
  (cd "$HERE/BrainRing" && timeout 180 "$OUT/$n" $([[ $n == scenario_package_store_test ]] && echo "${BR_DOCS_ROOT:-$HERE/../../..}") >"$OUT/$n.out" 2>&1) && echo "PASS $n" || echo "FAIL-RUN $n"
}
export -f run_one; export HERE OUT
{ for f in "$HERE"/BrainRing/tests/*.cpp; do echo "$HERE/BrainRing/tests $(basename "$f") -I$HERE/BrainRing -I$HERE/BrainRing/src -I$HERE/BrainRing/src/runtime -I$HERE/WirelessCommon"; done
  for f in "$HERE"/WirelessCommon/tests/*.cpp; do echo "$HERE/WirelessCommon/tests $(basename "$f") -I$HERE/WirelessCommon -I$HERE/WirelessCommon/tests/direct_fakes -I$HERE/WirelessCommon/tests -I$HERE/BrainRing/src -I$HERE/BrainRing/src/runtime"; done
} | xargs -P "$J" -L1 bash -c 'run_one "$@"' _ | sort | tee "$OUT/summary"
echo "passed: $(grep -c '^PASS' "$OUT/summary")  failed: $(grep -vc '^PASS' "$OUT/summary")  (logs: $OUT)"
! grep -qv '^PASS' "$OUT/summary"
