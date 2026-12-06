#!/usr/bin/env bash
set -euo pipefail
W=$(cd "$(dirname "$0")" && pwd)
cd "$W/source/arena02/android"
SDK="$HOME/projects/hardware/obd-dashboard/.android-build/sdk"
export JAVA_HOME="$HOME/projects/hardware/obd-dashboard/.android-build/jdk/sysroot/usr/lib/jvm/java-21-openjdk-arm64"
export PATH="$JAVA_HOME/bin:$PATH"
BT="$SDK/build-tools/34.0.0"
API="$HOME/work/brainring-ota-priority-test7-20261127/android-37.jar"
BASE="${BR_BASE_APK:-$HOME/work/brainring-architecture-v1-20261201/release/stage30/BrainRing_Android_stage30_499.apk}"
[[ "$(sha256sum "$BASE" | cut -d' ' -f1)" == 2098b0e67d59a6559890140699d291403e902599098bfbfc8d7e7cd3c2ab650e ]]
mkdir -p build/ota501/{classes,gen,dex}
D=build/ota501
"$BT/aapt2" compile --dir res -o "$D/res.zip"
"$BT/aapt2" link --custom-package com.quizbuzzer.kolyademo --manifest AndroidManifest.xml -I "$API" --java "$D/gen" -o "$D/base.apk" "$D/res.zip"
# Compile the freshly generated resource IDs, not the previous APK's R.java.
mapfile -t SOURCES < <(find src -name '*.java' ! -name R.java | sort)
javac -source 8 -target 8 -encoding UTF-8 -classpath "$API" -d "$D/classes" "${SOURCES[@]}" "$D/gen/com/quizbuzzer/kolyademo/R.java"
java -cp "$HOME/projects/keyora-pocket/tools/r8.jar" com.android.tools.r8.D8 --min-api 23 --lib "$API" --output "$D/dex" "$D/classes"/com/quizbuzzer/kolyademo/*.class
cp "$D/base.apk" "$D/unsigned.apk"
python3 - <<'PY'
from pathlib import Path
import zipfile
p=Path('build/ota501')
with zipfile.ZipFile(p/'unsigned.apk','a',compression=zipfile.ZIP_DEFLATED) as z:
 for dex in sorted((p/'dex').glob('classes*.dex')):z.write(dex,dex.name)
PY
python3 patch_manifest.py "$D/unsigned.apk"
"$BT/zipalign" -f 4 "$D/unsigned.apk" "$D/aligned.apk"
# Use the authorized existing compatible signer. Password stays in subprocess environment.
python3 - "$BT/apksigner" "$D/aligned.apk" "$D/signed.apk" <<'PY'
import os,sys,json,subprocess
from pathlib import Path
signing=Path.home()/'.config/brainring-preview-signing'
c=json.loads((signing/'credentials.json').read_text());e=os.environ.copy()
e['BR_KEYPASS']=c['password']
subprocess.run([sys.argv[1],'sign','--ks',str(signing/'ui-preview.jks'),'--ks-key-alias',c['alias'],'--ks-pass','env:BR_KEYPASS','--key-pass','env:BR_KEYPASS','--out',sys.argv[3],sys.argv[2]],env=e,check=True)
PY
"$BT/apksigner" verify --verbose --print-certs "$D/signed.apk" > "$W/reports/apk501-signature.log"
"$BT/apksigner" verify --print-certs "$BASE" > "$D/baseline-cert.log"
"$BT/aapt2" dump badging "$D/signed.apk" > "$D/badging.log"
"$BT/aapt2" dump badging "$BASE" > "$D/baseline-badging.log"
python3 - <<'PY'
from pathlib import Path
import re
p=Path('build/ota501');w=Path.cwd().parents[2]
# w = architecture root (android -> arena02 -> source -> workspace)
pattern=r'certificate SHA-256 digest: ([a-f0-9]+)'
a=re.findall(pattern,(p/'baseline-cert.log').read_text())
b=re.findall(pattern,(w/'reports/apk501-signature.log').read_text())
assert len(a)==1 and a==b, 'APK certificate mismatch'
def identity(path):
 return re.search(r"package: name='([^']+)' versionCode='(\d+)' versionName='([^']+)'",path.read_text()).groups()
old=identity(p/'baseline-badging.log');new=identity(p/'badging.log')
assert old==('com.quizbuzzer.kolyademo.arena.bletest','499','0.2.16') and new==(old[0],'501',old[2])
print('PASS exact APK package + incremented version + same verified signing certificate')
PY
cp "$D/signed.apk" "$W/release/BrainRing_0.2.16_Android501.apk"
sha256sum "$W/release/BrainRing_0.2.16_Android501.apk"
