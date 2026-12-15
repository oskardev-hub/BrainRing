#!/usr/bin/env python3
"""Package the lamp web pages archive (arena-web.pack) into the APK assets.

The phone no longer embeds any web page: the host console runs on the laptop
and the phone has its own native remote. The APK only carries the verified
web pack that WebPackProvisioner installs on lamps whose firmware has no room
for the pages (the lamp checks it against its own firmware before use).
"""
from pathlib import Path
import argparse
import subprocess
import sys

parser = argparse.ArgumentParser()
parser.add_argument("assets", type=Path)
args = parser.parse_args()
here = Path(__file__).resolve().parent
args.assets.mkdir(exist_ok=True, parents=True)
pack = args.assets / "arena-web.pack"
subprocess.run([sys.executable, str(here.parent / "firmware" / "BrainRing" / "tools" / "arena_web_build.py"),
                "--pack", str(pack)], check=True)
if not 0 < pack.stat().st_size <= 65536:
    raise ValueError("Arena web pack exceeds the native protocol limit")
