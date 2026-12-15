#!/usr/bin/env bash
# Builds the new BrainRing Android line (package com.quizbuzzer.kolyademo.brainring).
# from source without Gradle. The production signing key is NOT part of the
# repository: pass your own keystore. The script labels the result honestly:
#   *_RELEASE_KEY.apk  only when the certificate equals the production one
#                      (in-place update over this Android line is possible);
#   *_LOCAL_KEY.apk    any other certificate (own/test key). It installs fresh or over
#                      an APK signed with the same key; it can NOT update an install
#                      signed with the production key.
# Usage:
#   ANDROID_SDK_ROOT=... BR_SIGNING_KEYSTORE=... BR_SIGNING_ALIAS=... \
#   [BR_SIGNING_STOREPASS=...] ./build-arena-apk.sh
set -euo pipefail
APP="$(cd "$(dirname "$0")" && pwd)"
: "${ANDROID_SDK_ROOT:?Set ANDROID_SDK_ROOT}"
: "${BR_SIGNING_KEYSTORE:?Set BR_SIGNING_KEYSTORE}"
: "${BR_SIGNING_ALIAS:?Set BR_SIGNING_ALIAS}"
BT="${BR_BUILD_TOOLS:-$(ls -d "$ANDROID_SDK_ROOT"/build-tools/* | sort -V | tail -1)}"
API="${BR_COMPILE_API:-$(ls -d "$ANDROID_SDK_ROOT"/platforms/android-*/android.jar | sort -V | tail -1)}"
PRODUCTION_CERT=85b8d0700bac8d823403d4060d61a70f754279c4e423d0db92af60f988d498df
cd "$APP"
OUT=build/arena; rm -rf "$OUT"; mkdir -p "$OUT/classes" "$OUT/gen" "$OUT/dex"
read -r PKG CODE NAME < <(python3 - <<'PY'
import xml.etree.ElementTree as ET, re
from pathlib import Path
root = ET.parse('AndroidManifest.xml').getroot(); ns = '{http://schemas.android.com/apk/res/android}'
name, code = root.attrib[ns + 'versionName'], int(root.attrib[ns + 'versionCode'])
assert re.fullmatch(r'[0-9]+[.][0-9]+[.][0-9]+', name) and code > 501
p = Path('src/com/quizbuzzer/kolyademo/BuildInfo.java'); s = p.read_text()
s, n = re.subn(r'(public static final String VERSION = ")[^"]+(";)', lambda m: m[1] + f'{name} ({code})' + m[2], s); assert n == 1
p.write_text(s)
print(root.attrib['package'], code, name)
PY
)
# The Arena console and public screen are bundled from the firmware's web sources
# (one code base for lamp and app) plus the in-app knowledge base.
python3 "$(realpath ../firmware/BrainRing/tools/arena_web_build.py)" --export "$OUT/assets"
[[ -d assets ]] && cp -r assets/. "$OUT/assets/"
python3 export-operator-assets.py "$OUT/assets"
"$BT/aapt2" compile --dir res -o "$OUT/res.zip"
"$BT/aapt2" link --custom-package com.quizbuzzer.kolyademo --manifest AndroidManifest.xml -I "$API" -A "$OUT/assets" --java "$OUT/gen" -o "$OUT/base.apk" "$OUT/res.zip"
mapfile -t SOURCES < <(find src -name '*.java' ! -name R.java | sort)
javac -source 8 -target 8 -nowarn -Xlint:-options -encoding UTF-8 -classpath "$API" -d "$OUT/classes" "${SOURCES[@]}" "$OUT/gen/com/quizbuzzer/kolyademo/R.java"
# A newer standalone D8 can compile against a newer SDK with older host build tools.
D8=("$BT/d8")
if [[ -n "${BR_R8_JAR:-}" ]]; then D8=(java -cp "$BR_R8_JAR" com.android.tools.r8.D8); fi
"${D8[@]}" --min-api 23 --lib "$API" --output "$OUT/dex" $(find "$OUT/classes" -name '*.class')
cp "$OUT/base.apk" "$OUT/unsigned.apk"
python3 - "$OUT" <<'PY'
import sys, zipfile
from pathlib import Path
p = Path(sys.argv[1])
with zipfile.ZipFile(p / 'unsigned.apk', 'a', compression=zipfile.ZIP_DEFLATED) as z:
    for dex in sorted((p / 'dex').glob('classes*.dex')): z.write(dex, dex.name)
PY
python3 patch_manifest.py "$OUT/unsigned.apk"
"$BT/zipalign" -f 4 "$OUT/unsigned.apk" "$OUT/aligned.apk"
SIGN=(); if [[ -n "${BR_SIGNING_STOREPASS_FILE:-}" ]]; then
  SIGN+=(--ks-pass "file:$BR_SIGNING_STOREPASS_FILE")
elif [[ -n "${BR_SIGNING_STOREPASS:-}" ]]; then
  SIGN+=(--ks-pass env:BR_SIGNING_STOREPASS)
fi
"$BT/apksigner" sign --ks "$BR_SIGNING_KEYSTORE" --ks-key-alias "$BR_SIGNING_ALIAS" "${SIGN[@]}" --out "$OUT/signed.apk" "$OUT/aligned.apk"
"$BT/apksigner" verify --print-certs "$OUT/signed.apk" > "$OUT/cert.txt"
"$BT/aapt2" dump badging "$OUT/signed.apk" > "$OUT/badging.txt"
grep -q "package: name='$PKG' versionCode='$CODE' versionName='$NAME'" "$OUT/badging.txt"
if grep -Fq "SHA-256 digest: $PRODUCTION_CERT" "$OUT/cert.txt"; then LABEL=RELEASE_KEY; else LABEL=LOCAL_KEY; echo "NOTE: signed with a non-production certificate; in-place update of a production-signed install is impossible." >&2; fi
FINAL="build/BrainRing_Android_${NAME}_${CODE}_${LABEL}.apk"
cp "$OUT/signed.apk" "$FINAL"
echo "package=$PKG versionCode=$CODE versionName=$NAME signing=$LABEL"
sha256sum "$FINAL"
