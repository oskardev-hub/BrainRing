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


def validate_lamp_profile(profile, paired_release, version_name, require_paired_ota=False):
    labels = re.findall(r'BrainRing_Arena_([0-9]+(?:[.][0-9]+){2})_(OTA2_LOCAL|ACCESS_USB|ACCESS)_(\d+)(?=\W|$)', profile)
    overrides = re.findall(r'^\s*-DBRAINRING_RELEASE_SEQUENCE=(\d+)(?:\s*;[^\n]*)?\s*$', profile, re.MULTILINE)
    require(len(labels) == 1 and len(overrides) <= 1, "expected one lamp release label and at most one build counter override")
    semver, channel, lamp_id = labels[0]
    lamp = int(lamp_id)
    require(semver == version_name, "lamp label disagrees with Android version name")
    require(lamp == (int(overrides[0]) if overrides else paired_release), "lamp label disagrees with its compiled release counter")
    if channel == "OTA2_LOCAL" or require_paired_ota:
        require(channel == "OTA2_LOCAL" and lamp == paired_release,
                "paired OTA requires OTA2_LOCAL and identical lamp/button counters")
    else:
        require(lamp >= paired_release, "manual lamp build counter cannot precede the button baseline")
    return lamp, channel


def check(previous_firmware, previous_android, require_paired_ota=False):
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
    lamp, channel = validate_lamp_profile(profile, firmware, app_name, require_paired_ota)
    return lamp, firmware, app_code, app_name, channel


if __name__ == "__main__":
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument("--previous-firmware", required=True, type=int)
    p.add_argument("--previous-android", required=True, type=int)
    p.add_argument("--require-paired-ota", action="store_true", help="reject manual-only or mismatched firmware identities before preparing a signed OTA")
    a = p.parse_args()
    try:
        lamp, button, code, name, channel = check(a.previous_firmware, a.previous_android, a.require_paired_ota)
    except (AttributeError, KeyError, ValueError) as e:
        p.error(str(e))
    print(f"OK: lamp {lamp} ({channel}); buttons {button}; Android {name} ({code})")
