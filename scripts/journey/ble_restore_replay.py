"""Play in-memory ESP model ATT frames through the Android parser and native views.

Use the same SDK, BR_TEST_DEPS, BR_RUNTIME_DIR, BR_COMPILE_API and
BR_RESOURCE_APK as android/run-ui-checks.py. Example, from this repository:
  python3 scripts/journey/ble_restore_replay.py --sdk 35
Repeat with an API 37 dependency set and --sdk 37. No USB, GATT, signing,
firmware installation, device identifiers or external test data are required.
"""
import argparse
import base64
import hashlib
import os
from pathlib import Path
import shutil
import subprocess
import sys
import tempfile
import zlib

ROOT = Path(__file__).resolve().parents[2]
ARENA = ROOT / "source/588-2160063/arena02"
ANDROID = ARENA / "android"
RUNTIME = ARENA / "firmware/BrainRing/tests/scenario_recovery_runtime_test.py"
TEST = Path(__file__).with_name("BleOwnerPacketReplayTest.java")
# Frozen regression input: C++ serializers at c45ece84af589ff66b23b48446c669d2ddcef2b3.
# The model rebooted during a response at scores 600/300/400/400, then emitted
# the three settings, 20 status/score pairs and 100 roster/name ATT frames.
# This is not a physical radio trace. No hand-composed owner bytes or IDs.
LEGACY = zlib.decompress(base64.b64decode(
    b"eNpzY+HidGVgZJBkYOQxT2EAASd3FgYY4GdI0QXKMrAEs0Qw6TBOAEJGmJxiBEuIA5BOYWQw////PyMDM5B"
    b"TDFTHwKADVDQBihkZC1gYWLgZ/gMlev6zgOUZvxUC7RC4MOvCvgt7Lmy4sPfCFgYGF6AYj8CFDQqGcOsZJA"
    b"pYGFmYGf4DDXwK1Asyl3FaIQsjul5XYt0C1Au2wwhhh1QBCxPIjgmM/xVPsrCA1c0oZGFCt8MNKAbWa4ziP"
    b"mao3g0MUL0HiXcLM7od7kAxsB0mCDvksIUftnDB5g/i4wjTH5TYS0m4UNtebOYR7xbq2ovNPOLdQl17R9PL"
    b"aHoZTS+j6WU0vYyml9H0QtgfABieeOs="
))
LEGACY_SHA = "dad78f4c086aba4ac81fc5162f24660159f918027594022228f818d0a1fe6aa4"


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--sdk", type=int, choices=(35, 37), required=True)
    args = parser.parse_args()
    deps = Path(os.environ.get("BR_TEST_DEPS", ANDROID / "test-deps")).resolve()
    apk = Path(os.environ.get("BR_RESOURCE_APK", ANDROID / "build/base.apk")).resolve()
    if not apk.is_file() or not deps.is_dir():
        parser.error("Set BR_RESOURCE_APK and BR_TEST_DEPS as for android/run-ui-checks.py")
    if hashlib.sha256(LEGACY).hexdigest() != LEGACY_SHA:
        raise RuntimeError("602 fixture checksum mismatch")
    with tempfile.TemporaryDirectory(prefix="br-restore-") as name:
        tmp = Path(name)
        wire = tmp / "wire"
        subprocess.run([sys.executable, "-B", str(RUNTIME), "--emit-wire", str(wire)], check=True)
        (wire / "legacy-pause.att").write_bytes(LEGACY)
        for f in sorted(wire.glob("*.att")):
            data = f.read_bytes()
            if len(data) != 143 * 20:
                raise RuntimeError(f"unexpected frame count in {f.name}")
            print(f"{f.name}: 143 frames, sha256={hashlib.sha256(data).hexdigest()}", flush=True)
        # No extra test in --all and no writes to the checkout or shared AAR caches.
        copy = tmp / "android"
        copy.mkdir()
        for folder in ("src", "res", "test-ui"):
            shutil.copytree(ANDROID / folder, copy / folder)
        for file in ("AndroidManifest.xml", "run-ui-checks.py"):
            shutil.copyfile(ANDROID / file, copy / file)
        shutil.copyfile(TEST, copy / "test-ui" / TEST.name)
        isolated = tmp / "deps"
        isolated.mkdir()
        extracted = {p.stem for p in deps.glob("*.aar")}
        for jar in deps.glob("*.jar"):
            if jar.stem not in extracted:
                (isolated / jar.name).symlink_to(jar)
        for aar in deps.glob("*.aar"):
            shutil.copyfile(aar, isolated / aar.name)
        env = os.environ.copy()
        for var in ("BR_COMPILE_API", "BR_RUNTIME_DIR"):
            if env.get(var):
                env[var] = str(Path(env[var]).resolve())
        env.update(BR_TESTS=TEST.stem, BR_WIRE_DIR=str(wire), BR_RESOURCE_APK=str(apk),
                   BR_TEST_DEPS=str(isolated), BR_UI_BUILD_DIR=str(tmp / "build"))
        subprocess.run([sys.executable, "-B", "run-ui-checks.py", "--sdks", str(args.sdk)],
                       cwd=copy, env=env, check=True)


if __name__ == "__main__":
    main()
