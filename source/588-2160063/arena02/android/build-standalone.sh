#!/usr/bin/env bash
set -euo pipefail
BR_APP="$(cd "$(dirname "$0")" && pwd)"
: "${ANDROID_SDK_ROOT:?Set ANDROID_SDK_ROOT}"
: "${BR_SIGNING_KEYSTORE:?Set BR_SIGNING_KEYSTORE to your own keystore}"
: "${BR_SIGNING_ALIAS:?Set BR_SIGNING_ALIAS}"
BR_BT="${BR_BUILD_TOOLS:-$ANDROID_SDK_ROOT/build-tools/35.0.0}"
BR_API="${BR_COMPILE_API:-$ANDROID_SDK_ROOT/platforms/android-37.0/android.jar}"
cd "$BR_APP"
mkdir -p build
BR_CLASSES="$(mktemp -d "$BR_APP/build/classes.XXXXXX")"
BR_VER_TAG="$(python3 - <<'BR_TAG'
import re
t=open('AndroidManifest.xml').read()
print(re.search(r'versionName="([^"]+)"',t)[1]+'_'+re.search(r'versionCode="([0-9]+)"',t)[1])
BR_TAG
)"
BR_APK_NAME="BrainRing_${BR_VER_TAG}.apk"
if [[ "${BR_PREVIEW_BUILD:-0}" == 1 ]]; then BR_APK_NAME="BrainRing_${BR_VER_TAG}_UI_Preview.apk"; fi
# Keep display identity derived from the actual package manifest on every build.
python3 - <<'BR_VERSION'
from pathlib import Path
import xml.etree.ElementTree as ET
import re
root=ET.parse('AndroidManifest.xml').getroot()
ns='{http://schemas.android.com/apk/res/android}'
version=root.attrib[ns+'versionName']
code=int(root.attrib[ns+'versionCode'])
assert re.fullmatch(r'[0-9]+[.][0-9]+[.][0-9]+',version) and code>0
p=Path('src/com/quizbuzzer/kolyademo/BuildInfo.java')
s=p.read_text()
s,n=re.subn(r'(public static final String VERSION = ")[^"]+(";)',lambda m:m[1]+f'{version} ({code})'+m[2],s)
assert n==1
p.write_text(s)
BR_VERSION
cp AndroidManifest.xml build/AndroidManifest.xml
if [[ "${BR_PREVIEW_BUILD:-0}" == 1 ]]; then
  sed -i 's/package="com.quizbuzzer.kolyademo.arena"/package="com.quizbuzzer.kolyademo.arena.preview"/; s/android:label="Bible Arena"/android:label="Bible Arena Preview"/' build/AndroidManifest.xml
fi
python3 ../firmware/BrainRing/tools/arena_web_build.py --export build/arena-assets
cp -r assets/. build/arena-assets/
python3 export-operator-assets.py build/arena-assets
"$BR_BT/aapt2" compile --dir res -o build/res.zip
"$BR_BT/aapt2" link --custom-package com.quizbuzzer.kolyademo --manifest build/AndroidManifest.xml -I "$BR_API" -A build/arena-assets --java src -o build/base.apk build/res.zip
java com.sun.tools.javac.Main -source 8 -target 8 -encoding UTF-8 -bootclasspath "$BR_API" -d "$BR_CLASSES" src/com/quizbuzzer/kolyademo/*.java
"$BR_BT/d8" --min-api 23 --lib "$BR_API" --output build "$BR_CLASSES"/com/quizbuzzer/kolyademo/*.class
cp build/base.apk build/unsigned.apk
(cd build && "$BR_BT/aapt" add unsigned.apk classes.dex)
python3 patch_manifest.py
"$BR_BT/zipalign" -f 4 build/unsigned.apk build/aligned.apk
BR_SIGN_ARGS=()
if [[ -n "${BR_SIGNING_STOREPASS:-}" ]]; then BR_SIGN_ARGS+=(--ks-pass env:BR_SIGNING_STOREPASS); fi
if [[ -n "${BR_SIGNING_KEYPASS:-}" ]]; then BR_SIGN_ARGS+=(--key-pass env:BR_SIGNING_KEYPASS); fi
"$BR_BT/apksigner" sign --ks "$BR_SIGNING_KEYSTORE" --ks-key-alias "$BR_SIGNING_ALIAS" "${BR_SIGN_ARGS[@]}" --out "build/$BR_APK_NAME" build/aligned.apk
"$BR_BT/apksigner" verify --verbose "build/$BR_APK_NAME"

# Refuse to label a mismatched key as an in-place Arena update.
if [[ "${BR_PREVIEW_BUILD:-0}" != 1 ]]; then
  "$BR_BT/apksigner" verify --print-certs "build/$BR_APK_NAME" | grep -Fq "0fdf3e6171f3042010284df26d1d22e1f643d163eaa31192a9e0fd565ea8e430" || { rm -f "build/$BR_APK_NAME"; echo "Wrong Arena signing key" >&2; exit 1; }
fi
