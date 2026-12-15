#!/usr/bin/env bash
# Run in a Python virtual environment with Node.js and npm installed.
set -euo pipefail
root="$(cd "$(dirname "$0")/../source/588-2160063" && pwd)"
apk="$(realpath "${1:?Pass the path to BrainRing.apk from Android release 588}")"
cd "$root/arena02/firmware/BrainRing"
npm ci --ignore-scripts --no-audit --no-fund
python3 -m pip install -r tools/requirements-web.txt
python3 tools/operator_web_build.py
python3 tools/arena_web_build.py
cd "$root"
python3 - "$apk" <<'PY'
from pathlib import Path
import sys, zipfile, hashlib
apk = Path(sys.argv[1])
if hashlib.sha256(apk.read_bytes()).hexdigest() != "16ed50966007d6883e02bf03aa18a9f706049bdc749a21ea9e931a51f352255b":
    raise SystemExit("Expected the signed BrainRing APK 588")
expected = {
    "arena02/firmware/BrainRing/src/adapters/OperatorPages.h": "0f02f6bee0fd579c85fb8a89f49aea40201a2405",
    "arena02/firmware/BrainRing/src/adapters/OperatorPages.cpp": "063c1b0a062901aeb8c342f6df5b71db58aec4b3",
    "arena02/firmware/BrainRing/src/arena/ArenaAssets.h": "22919dd352ac1180a92fa4c6a8957b8b8a971f2b",
    "arena02/firmware/BrainRing/src/arena/ArenaAssets.cpp": "71db16fa09c4d2a9e816cc3ca5e0818085211f73",
    "arena02/android/assets/arena-web-2160052.pack": "46ffbf498ff0127549e202e36bfe871e511b4786",
    "arena02/android/assets/arena-web-2160053.pack": "dc2ced70fde2717313fff041fff70af75cbc2483",
    "arena02/android/assets/arena-web-2160051.pack": "fda5867c8dc3e0d86202f6606dd31de305a85393"
}
with zipfile.ZipFile(apk) as z:
    for path, digest in expected.items():
        target = Path(path)
        packed = path.endswith(".pack")
        data = z.read("assets/" + target.name) if packed else target.read_bytes()
        if hashlib.sha1(b"blob %d\0" % len(data) + data).hexdigest() != digest:
            raise SystemExit("Unexpected content in " + path)
        if packed:
            target.write_bytes(data)
        print("OK", path)
PY
