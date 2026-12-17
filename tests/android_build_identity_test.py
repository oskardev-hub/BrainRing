#!/usr/bin/env python3
"""Keep the source test/IDE version and release Android manifest in agreement."""
import re
from pathlib import Path
from xml.etree import ElementTree as ET

root = Path(__file__).resolve().parents[1]
android = root / (root / "source/CURRENT").read_text(encoding="utf-8").strip() / "android"
manifest = ET.parse(android / "AndroidManifest.xml").getroot()
ns = "{http://schemas.android.com/apk/res/android}"
code, name = manifest.attrib[ns+"versionCode"], manifest.attrib[ns+"versionName"]
assert manifest.attrib["package"] == "com.quizbuzzer.kolyademo.brainring", "Update identity must stay unchanged"
source = (android / "src/com/quizbuzzer/kolyademo/BuildInfo.java").read_text(encoding="utf-8")
versions = re.findall(r'public static final String VERSION = "([^"]+)";', source)
assert versions == [f"{name} ({code})"], (f"source version {versions!r} does not match the Android manifest; "
                                          "the build must not be the only place that corrects it")
print(f"PASS source and manifest are both {name} ({code})")
