#!/usr/bin/env bash
# One-time tool setup for scripts/check.py and scripts/build-all.sh (Linux or macOS).
# Needs: Python 3.10+, Node.js 20+, npm, g++ (C++17), OpenSSL headers (libssl-dev); the browser group also ffmpeg.
# Python packages go into the active Python; use a virtualenv if you prefer.
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
FW="$ROOT/$(cat "$ROOT/source/CURRENT")/firmware/BrainRing"
# Pinned minifier/zopfli: the embedded pages must be byte-identical on every machine.
npm ci --ignore-scripts --no-audit --no-fund --prefix "$FW"
python3 -m pip install --disable-pip-version-check -q -r "$FW/tools/requirements-web.txt" cryptography pyyaml
echo "Ready: python3 scripts/check.py"
