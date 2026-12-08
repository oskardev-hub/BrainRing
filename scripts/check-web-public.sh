#!/usr/bin/env bash
set -euo pipefail
root=$(cd "$(dirname "$0")/.." && pwd)
tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT
firmware="$root/source/arena02/firmware/BrainRing"
g++ -std=c++11 -O2 "$firmware/tests/web_public_test.cpp" -o "$tmp/web"
"$tmp/web" | node "$root/source/arena02/desktop/web-public.test.mjs"
python3 "$firmware/tests/web_public_runtime_test.py"
