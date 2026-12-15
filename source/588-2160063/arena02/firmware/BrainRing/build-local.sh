#!/usr/bin/env bash
# Local lamp build: regenerates the embedded web pages first (the lamp embeds
# src/arena/ArenaAssets.cpp, which is generated from web/original and is NOT
# rebuilt by PlatformIO), then builds the USB/APP image.
#   firmware/BrainRing/build-local.sh            # lamp
# Needs: PlatformIO Core, `npm ci` once in this directory, python3 with tools/requirements-web.txt.
set -euo pipefail
cd "$(dirname "$0")"
[[ -d node_modules/terser ]] || npm ci
python3 tools/arena_web_build.py
python3 tools/arena_web_build.py --check
pio run -e "${BR_LAMP_ENV:-brainring_s3}"
ls -l .pio/build/"${BR_LAMP_ENV:-brainring_s3}"/firmware.bin
