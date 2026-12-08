#!/usr/bin/env python3
"""Check that source versions agree and supersede the stated deployed versions."""
import argparse
from pathlib import Path
import re
from xml.etree import ElementTree

ROOT = Path(__file__).resolve().parents[1]
NS = "{http://schemas.android.com/apk/res/android}"


def read(path):
    return (ROOT / path).read_text(encoding="utf-8")


def require(flag, message):
    if not flag:
        raise ValueError(message)


def check(previous_firmware, previous_android):
    firmware = int(re.search(
        r"^#define BRAINRING_PAIRED_RELEASE_SEQUENCE (\d+)$",
        read("firmware/WirelessCommon/ReleaseVersion.h"), re.MULTILINE
    ).group(1))
    manifest = ElementTree.fromstring(read("android/AndroidManifest.xml"))
    app_code = int(manifest.attrib[NS + "versionCode"])
    app_name = manifest.attrib[NS + "versionName"]
    build_info = read("android/src/com/quizbuzzer/kolyademo/BuildInfo.java")
    profile = read("firmware/BrainRing/platformio_override.ini")
    require(firmware > previous_firmware, f"firmware {firmware} is not newer than {previous_firmware}")
    require(app_code > previous_android, f"Android {app_code} is not newer than {previous_android}")
    require(f'"{app_name} ({app_code})"' in build_info, "Android BuildInfo disagrees with manifest")
    label = re.search(r"BrainRing_Arena_([0-9.]+)_[A-Z_]+_(\d+)", profile)
    require(label and label.groups() == (app_name, str(firmware)),
            "lamp build label disagrees with Android version name or firmware sequence")
    return firmware, app_code, app_name


if __name__ == "__main__":
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument("--previous-firmware", required=True, type=int)
    p.add_argument("--previous-android", required=True, type=int)
    a = p.parse_args()
    try:
        firmware, code, name = check(a.previous_firmware, a.previous_android)
    except (AttributeError, KeyError, ValueError) as e:
        p.error(str(e))
    print(f"OK: lamp/button {firmware}; Android {name} ({code})")
