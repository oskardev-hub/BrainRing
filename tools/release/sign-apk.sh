#!/usr/bin/env bash
# Sign a CI-built APK with the official BrainRing key ON THE MACHINE THAT HOLDS THE KEY.
# This offline helper never uploads the key. The optional protected GitHub Actions route
# is separately documented in docs/development/ANDROID-AUTOSIGN-RU.md.
#
#   bash sign-apk.sh BrainRing_Android_<ver>_<code>_UNSIGNED_<commit>.apk
#
# Environment (or answer the prompts):
#   BR_SIGNING_KEYSTORE  path to the official keystore (.jks/.keystore)
#   BR_SIGNING_ALIAS     key alias inside it
#   ANDROID_SDK_ROOT     Android SDK with build-tools (apksigner, aapt2)
# The store password is asked interactively by apksigner (not stored, not echoed).
#
# Refuses to produce an APK unless:
#   - the input is unsigned (comes from the CI bundle, *_UNSIGNED_*.apk);
#   - the package is com.quizbuzzer.kolyademo.brainring;
#   - versionCode is above the last published one (BR_LAST_PUBLISHED_CODE, default 588),
#     so two different builds never share a version number;
#   - the resulting certificate is the official one (SHA-256 below).
# Output: <same name with UNSIGNED replaced by RELEASE_KEY>.apk next to the input, plus its SHA-256.
# This script does not publish anything.
set -euo pipefail
OFFICIAL_CERT=85b8d0700bac8d823403d4060d61a70f754279c4e423d0db92af60f988d498df
PACKAGE=com.quizbuzzer.kolyademo.brainring
LAST_CODE="${BR_LAST_PUBLISHED_CODE:-588}"
in="$(realpath "${1:?Usage: sign-apk.sh <..._UNSIGNED_...apk>}")"
[[ "$in" == *_UNSIGNED_*.apk ]] || { echo "Expected an *_UNSIGNED_*.apk from the CI bundle" >&2; exit 2; }
out="${in/_UNSIGNED_/_RELEASE_KEY_}"
[[ ! -e "$out" ]] || { echo "Already exists: $out" >&2; exit 2; }

sdk="${ANDROID_SDK_ROOT:-${ANDROID_HOME:-$HOME/Android/Sdk}}"
bt="${BR_BUILD_TOOLS:-$(ls -d "$sdk"/build-tools/* 2>/dev/null | sort -V | tail -1)}"
[[ -x "$bt/apksigner" && -x "$bt/aapt2" ]] || { echo "apksigner/aapt2 not found; set ANDROID_SDK_ROOT or BR_BUILD_TOOLS" >&2; exit 2; }
keystore="${BR_SIGNING_KEYSTORE:-}"; alias="${BR_SIGNING_ALIAS:-}"
[[ -n "$keystore" ]] || read -r -p "Path to the official keystore: " keystore
[[ -n "$alias" ]] || read -r -p "Key alias: " alias
[[ -f "$keystore" ]] || { echo "Keystore not found: $keystore" >&2; exit 2; }

if "$bt/apksigner" verify "$in" >/dev/null 2>&1; then
  echo "Input is already signed; take the *_UNSIGNED_* APK from the CI bundle" >&2; exit 2
fi
badging="$("$bt/aapt2" dump badging "$in")"
pkg="$(sed -n "s/^package: name='\([^']*\)'.*/\1/p" <<<"$badging")"
code="$(sed -n "s/.* versionCode='\([0-9]*\)'.*/\1/p" <<<"$badging")"
name="$(sed -n "s/.* versionName='\([^']*\)'.*/\1/p" <<<"$badging")"
[[ "$pkg" == "$PACKAGE" ]] || { echo "Unexpected package $pkg" >&2; exit 2; }
(( code > LAST_CODE )) || { echo "versionCode $code is not above the last published $LAST_CODE: two different builds must not share a version. Bump versionCode in AndroidManifest.xml." >&2; exit 2; }

tmp="$(mktemp "${out}.XXXXXX")"; trap 'rm -f "$tmp"' EXIT
"$bt/apksigner" sign --ks "$keystore" --ks-key-alias "$alias" --out "$tmp" "$in"
cert="$("$bt/apksigner" verify --print-certs "$tmp")"
grep -Fq "SHA-256 digest: $OFFICIAL_CERT" <<<"$cert" || { echo "Signed with a different certificate: refusing (not the official key)" >&2; exit 3; }
mv "$tmp" "$out"; trap - EXIT
echo "OK $name ($code) signed with the official key: installs over the official app."
sha256sum "$out"
