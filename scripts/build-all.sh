#!/usr/bin/env bash
# One reproducible build of everything that goes onto devices, from the maintained tree
# (source/CURRENT):
#   lamp firmware   ESP32-S3 APP image (flash at 0x10000, keeps settings)
#                   and FULL image (flash at 0x0: clean install, also boots a lamp that
#                   was running the second OTA slot; resets NVS settings)
#   button firmware the same two images
#   Android APK
# Output: dist/ with the files, SHA256SUMS.txt and BUILD-INFO.txt. Nothing is published,
# flashed or uploaded.
#
# Needs: scripts/setup.sh done once, PlatformIO Core (pio), JDK 17+, Android SDK
# (ANDROID_SDK_ROOT with build-tools and platform android-37).
#
# Signing: the production key is never in the repository. Pass your keystore with
# BR_SIGNING_KEYSTORE / BR_SIGNING_ALIAS / BR_SIGNING_STOREPASS(_FILE). Without it,
# BR_THROWAWAY_KEY=1 signs with a fresh one-off key: the APK is then marked LOCAL_KEY,
# installs only on a phone without the official app and can never update it.
# Firmware images are development builds: USB-only, never OTA (see AGENTS.md).
#
# Parts: BR_BUILD="web lamp buttons android" (default: all four).
# BR_DIST points to a new output directory. Never mix files from separate builds.
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
TREE="$ROOT/$(cat "$ROOT/source/CURRENT")"
FW="$TREE/firmware/BrainRing"
DIST="${BR_DIST:-$ROOT/dist}"
requested="${BR_BUILD-web lamp buttons android}"
if [[ "$requested" == *$'\n'* ]]; then
  echo "BR_BUILD must be a space-separated list on one line" >&2
  exit 2
fi
read -r -a selected <<< "$requested"
PARTS=" "
if (( ${#selected[@]} == 0 )); then
  echo "BR_BUILD must select at least one of: web lamp buttons android" >&2
  exit 2
fi
for part in "${selected[@]}"; do
  case "$part" in
    web|lamp|buttons|android) ;;
    *) printf 'Unknown BR_BUILD part: %s\n' "$part" >&2; exit 2 ;;
  esac
  if [[ "$PARTS" == *" $part "* ]]; then
    printf 'Duplicate BR_BUILD part: %s\n' "$part" >&2
    exit 2
  fi
  PARTS+="$part "
done
LAMP_ENV="${BR_LAMP_ENV:-brainring_s3}"
BUTTON_ENV="${BR_BUTTON_ENV:-button_4led_s3}"
REV="$(git -C "$ROOT" rev-parse --short=10 HEAD 2>/dev/null || echo unknown)"
[[ -z "$(git -C "$ROOT" status --porcelain --untracked-files=no 2>/dev/null)" ]] || REV="$REV-dirty"
mkdir -p -- "$(dirname -- "$DIST")"
if ! mkdir -- "$DIST" 2>/dev/null; then
  printf 'BR_DIST must be a new output directory (no existing files or link): %s\n' "$DIST" >&2
  exit 2
fi
DIST="$(cd -- "$DIST" && pwd -P)"
has(){ [[ $PARTS == *" $1 "* ]]; }

if has web; then
  echo "== web pages (embedded in the lamp and in the APK)"
  python3 "$FW/tools/operator_web_build.py"
  python3 "$FW/tools/arena_web_build.py"
  # A second run must produce identical bytes: the build is deterministic.
  python3 "$FW/tools/operator_web_build.py" --check
  python3 "$FW/tools/arena_web_build.py" --check
fi

# Full image for 0x0: bootloader, partition table, boot_app0 (selects app0) and the app.
# Flash header settings are kept exactly as PlatformIO built them.
full_image(){
  local build="$1" out="$2" boot0
  local core_dir="${PLATFORMIO_CORE_DIR:-$HOME/.platformio}"
  local -a bootloaders=("$core_dir"/packages/framework-arduinoespressif32*/tools/partitions/boot_app0.bin)
  boot0="${bootloaders[0]}"
  if [[ ! -f "$boot0" ]]; then
    printf 'Cannot find Arduino ESP32 boot_app0.bin under %s\n' "$core_dir" >&2
    return 2
  fi
  python3 -m esptool --chip esp32s3 merge_bin -o "$out" --flash_mode keep --flash_freq keep --flash_size keep \
    0x0 "$build/bootloader.bin" 0x8000 "$build/partitions.bin" 0xe000 "$boot0" 0x10000 "$build/firmware.bin"
}

if has lamp; then
  echo "== lamp firmware ($LAMP_ENV)"
  ( cd "$FW" && pio run -e "$LAMP_ENV" )
  cp "$FW/.pio/build/$LAMP_ENV/firmware.bin" "$DIST/BrainRing_lamp_${REV}_USB_ONLY_APP_0x10000.bin"
  full_image "$FW/.pio/build/$LAMP_ENV" "$DIST/BrainRing_lamp_${REV}_USB_ONLY_FULL_0x0.bin"
fi

if has buttons; then
  echo "== button firmware ($BUTTON_ENV)"
  ( cd "$TREE/firmware/WirelessButtons" && pio run -e "$BUTTON_ENV" )
  cp "$TREE/firmware/WirelessButtons/.pio/build/$BUTTON_ENV/firmware.bin" \
     "$DIST/BrainRing_button_${REV}_USB_ONLY_APP_0x10000.bin"
  full_image "$TREE/firmware/WirelessButtons/.pio/build/$BUTTON_ENV" "$DIST/BrainRing_button_${REV}_USB_ONLY_FULL_0x0.bin"
fi

if has android; then
  echo "== Android APK"
  : "${ANDROID_SDK_ROOT:?Set ANDROID_SDK_ROOT}"
  if [[ -z "${BR_SIGNING_KEYSTORE:-}" ]]; then
    [[ "${BR_THROWAWAY_KEY:-0}" == 1 ]] || { echo "Set BR_SIGNING_KEYSTORE (or BR_THROWAWAY_KEY=1 for a test-only key)" >&2; exit 2; }
    KEYDIR="$(mktemp -d)"; trap 'rm -rf "$KEYDIR"' EXIT
    export BR_SIGNING_KEYSTORE="$KEYDIR/throwaway.jks" BR_SIGNING_ALIAS=throwaway BR_SIGNING_STOREPASS_FILE="$KEYDIR/pass"
    head -c 24 /dev/urandom | base64 > "$BR_SIGNING_STOREPASS_FILE"
    keytool -genkeypair -keystore "$BR_SIGNING_KEYSTORE" -alias throwaway -keyalg EC -groupname secp256r1 \
      -validity 30 -dname "CN=BrainRing test build, O=NOT FOR RELEASE" \
      -storepass:file "$BR_SIGNING_STOREPASS_FILE" -keypass:file "$BR_SIGNING_STOREPASS_FILE" >/dev/null 2>&1
  fi
  ( cd "$TREE/android" && BR_APK_EXPORT_DIR="$DIST" bash build-arena-apk.sh )
  # The leaf writes the named APK into this fresh output. Never clear or glob
  # previous (possibly official) builds in the Android working directory.
  shopt -s nullglob
  apks=("$DIST"/BrainRing_Android_*_LOCAL_KEY.apk "$DIST"/BrainRing_Android_*_RELEASE_KEY.apk)
  if (( ${#apks[@]} != 1 )) || ! cmp -s -- "${apks[0]}" "$TREE/android/build/arena/signed.apk"; then
    echo "Expected exactly one named APK matching this build; no checksum list written." >&2
    exit 2
  fi
  base="$(basename -- "${apks[0]}" .apk)"
  mv -- "${apks[0]}" "$DIST/${base}_${REV}.apk"
  # Same bytes before signing: only the holder of the official key signs for release.
  stem="${base%_LOCAL_KEY}"; stem="${stem%_RELEASE_KEY}"
  cp -- "$TREE/android/build/arena/aligned.apk" "$DIST/${stem}_UNSIGNED_${REV}.apk"
fi

{
  echo "BrainRing build $REV ($(date -u +%Y-%m-%dT%H:%MZ))"
  echo "tree: $(cat "$ROOT/source/CURRENT")"
  grep -o 'versionCode="[0-9]*"\|versionName="[^"]*"' "$TREE/android/AndroidManifest.xml" | tr '\n' ' '; echo
  echo "lamp env: $LAMP_ENV, button env: $BUTTON_ENV"
  echo "Firmware images are development builds: flash over USB only, never as OTA."
  echo "A *_LOCAL_KEY.apk is signed with a test key: it cannot update the official app."
  echo "A *_UNSIGNED_*.apk is the same app before signing: sign it with tools/release/sign-apk.sh where the official key is."
  echo "Built and host-tested only. Not tested on real lamps, buttons or phones."
} > "$DIST/BUILD-INFO.txt"
( cd "$DIST" && rm -f SHA256SUMS.txt && sha256sum -- * > SHA256SUMS.txt && cat SHA256SUMS.txt )
