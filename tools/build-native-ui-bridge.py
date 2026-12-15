#!/usr/bin/env python3
"""Build Android's external native radio/Core fixture from current firmware.

Generated sources and executables go outside the git source tree. No expected
game outcome, radio ACK or score is implemented by these SDK/stdin adapters.
"""
import argparse
import hashlib
import json
from pathlib import Path
import runpy
import subprocess

REPO = Path(__file__).resolve().parents[1]
FIRMWARE = REPO / (REPO / "source/CURRENT").read_text().strip() / "firmware"
FIXTURE = REPO / "tests/native-ui"


def build(output: Path, compiler: str, sanitize: bool) -> None:
    radio = runpy.run_path(str(FIRMWARE / "WirelessCommon/tests/full_radio_runtime_test.py"))
    generated = output / "generated"
    executables = output / "tests"
    generated.mkdir(parents=True, exist_ok=True)
    executables.mkdir(parents=True, exist_ok=True)
    (generated / "Arduino.h").write_text("#pragma once\n")
    (generated / "lamp_bridge.cpp").write_text(
        radio["receiver_text"] + (FIXTURE / "lamp_bridge.cpp").read_text())
    # The linked radio harness already cut the old model out of the SDK stub.
    # Keep its peripheral definitions and replace only its cross-device calls.
    sdk, marker, _ = radio["sender"].partition("void receiverStart(")
    if not marker or "Slot lampSlot" in sdk:
        raise RuntimeError("synthetic receiver must never enter the UI fixture")
    (generated / "sender.cpp").write_text(
        sdk + (FIXTURE / "sender_transport.cpp").read_text() + radio["source"]
        + (FIXTURE / "sender_main.cpp").read_text())
    flags = [compiler, "-std=c++17", "-O1"]
    if sanitize:
        flags += ["-fsanitize=undefined", "-fno-sanitize-recover=undefined"]
    for include in (generated, FIXTURE, radio["common"], radio["button"], radio["runtime"]):
        flags.append("-I" + str(include))
    for name in ("lamp_bridge", "sender"):
        subprocess.run(flags + [str(generated / (name + ".cpp")), "-o", str(executables / name)], check=True)
    sources = [FIRMWARE / "BrainRing/src/runtime/WirelessRuntime.cpp",
               FIRMWARE / "BrainRing/src/runtime/ControllerCore.h",
               FIRMWARE / "BrainRing/src/runtime/ControllerProtocol.h",
               FIRMWARE / "WirelessButtons/src/main.cpp"]
    manifest = {
        "schema": "BrainRing-native-ui-fixture-1", "sanitizer": "undefined" if sanitize else None,
        "compiler": subprocess.check_output([compiler, "--version"], text=True).splitlines()[0],
        "production_sources": {str(p.relative_to(REPO)): hashlib.sha256(p.read_bytes()).hexdigest() for p in sources},
        "executables": {name: hashlib.sha256((executables / name).read_bytes()).hexdigest() for name in ("lamp_bridge", "sender")},
        "limits": ["SDK, peripheral, virtual clocks and in-memory Preferences are adapters",
                   "Core WRITE ACK is admission, not production BLE durable ACK",
                   "No RF propagation, timing, physical LEDs/audio, OTA or hardware acceptance"]
    }
    (output / "native-ui-manifest.json").write_text(json.dumps(manifest, indent=2) + "\n")
    print("BR_VIRTUAL_LAB=" + str(output))


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("output", type=Path, help="scratch fixture root (executables under tests/)")
    parser.add_argument("--compiler", default="g++")
    parser.add_argument("--ubsan", action="store_true")
    args = parser.parse_args()
    build(args.output.resolve(), args.compiler, args.ubsan)
