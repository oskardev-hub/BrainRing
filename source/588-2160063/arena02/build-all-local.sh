#!/usr/bin/env bash
# Builds lamp, button and Android with a LOCAL (non-production) signing key and
# collects them with checksums into ./dist. Nothing is published, nothing is
# flashed. USB images are not OTA packages; the APK is labelled LOCAL_KEY unless
# it is signed with the production key (see android/build-arena-apk.sh).
#   ANDROID_SDK_ROOT=… BR_SIGNING_KEYSTORE=… BR_SIGNING_ALIAS=… BR_SIGNING_STOREPASS=… ./build-all-local.sh
# Choose a fresh BR_DIST with an existing parent on each run.
set -euo pipefail
ROOT="$(cd "$(dirname "$0")" && pwd)"
DIST="${BR_DIST:-$ROOT/dist}"
if ! mkdir -- "$DIST"; then
  printf '%s\n' "Build output must be a new directory with an existing parent: $DIST" >&2
  exit 2
fi
DIST="$(cd -- "$DIST" && pwd -P)"
"$ROOT/firmware/BrainRing/build-local.sh"
cp "$ROOT/firmware/BrainRing/.pio/build/${BR_LAMP_ENV:-brainring_s3}/firmware.bin" "$DIST/BrainRing_lamp_APP_0x10000_LOCAL.bin"
( cd "$ROOT/firmware/WirelessButtons" && pio run -e "${BR_BUTTON_ENV:-button_4led_s3}" )
cp "$ROOT/firmware/WirelessButtons/.pio/build/${BR_BUTTON_ENV:-button_4led_s3}/firmware.bin" "$DIST/BrainRing_button_APP_0x10000_LOCAL.bin"
( cd "$ROOT/android" && BR_APK_EXPORT_DIR="$DIST" bash build-arena-apk.sh )
# The fresh output receives only this build even when build/ contains an older
# official APK or another file with exactly the same bytes.
shopt -s nullglob
apks=("$DIST"/BrainRing_Android_*_LOCAL_KEY.apk "$DIST"/BrainRing_Android_*_RELEASE_KEY.apk)
if (( ${#apks[@]} != 1 )) || ! cmp -s -- "${apks[0]}" "$ROOT/android/build/arena/signed.apk"; then
  echo "Expected exactly one named APK matching this build; no checksum list written." >&2
  exit 2
fi
( cd "$DIST" && sha256sum * > SHA256SUMS.txt && cat SHA256SUMS.txt )
