#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
"${QUIZ_PIO:-pio}" run -e brainring_s3
mkdir -p ../firmware-built
cp .pio/build/brainring_s3/firmware.bin ../firmware-built/Lamp_BrainRing_Architecture_DEV_APP_0x10000.bin
printf '%s\n' 'APP image: flash at 0x10000; keep the existing NVS/filesystem.'
