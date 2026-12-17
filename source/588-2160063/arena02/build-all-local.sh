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
"$ROOT/firmware/BrainRing/build-local.sh"
cp "$ROOT/firmware/BrainRing/.pio/build/${BR_LAMP_ENV:-brainring_s3}/firmware.bin" "$DIST/BrainRing_lamp_APP_0x10000_LOCAL.bin"
( cd "$ROOT/firmware/WirelessButtons" && pio run -e "${BR_BUTTON_ENV:-button_4led_s3}" )
cp "$ROOT/firmware/WirelessButtons/.pio/build/${BR_BUTTON_ENV:-button_4led_s3}/firmware.bin" "$DIST/BrainRing_button_APP_0x10000_LOCAL.bin"
( cd "$ROOT/android" && bash build-arena-apk.sh )
# Only package the file produced by this invocation, never earlier APKs in build/.
signed="$ROOT/android/build/arena/signed.apk"
apk=()
shopt -s nullglob
for f in "$ROOT"/android/build/BrainRing_Android_*.apk; do
  if [[ -f "$f" && ! -L "$f" ]] && cmp -s -- "$signed" "$f"; then
    apk+=("$f")
  fi
done
if (( ${#apk[@]} != 1 )); then
  echo "Expected exactly one named APK matching this build; no checksum list written." >&2
  exit 2
fi
cp -- "${apk[0]}" "$DIST/"
( cd "$DIST" && sha256sum * > SHA256SUMS.txt && cat SHA256SUMS.txt )
