#!/usr/bin/env python3
"""Package the canonical lamp operator and audience pages with the Android-only bridge."""
from pathlib import Path
import argparse
import shutil
import subprocess
import sys

parser = argparse.ArgumentParser()
parser.add_argument("assets", type=Path)
args = parser.parse_args()
here = Path(__file__).resolve().parent
sys.path.insert(0, str(here.parent / "firmware" / "BrainRing" / "tools"))
from operator_web_build import read_page
destination = args.assets / "operator"
destination.mkdir(exist_ok=True, parents=True)
for name in ("console.html", "public.html"):
    html = read_page(name)
    if "</head>" not in html:
        raise ValueError(f"{name} has no head")
    html = html.replace("</head>", '<script src="/arena/android-local.js"></script>\n</head>', 1)
    (destination / name).write_text(html, encoding="utf-8")
shutil.copyfile(here / "assets" / "operator-android-local.js", destination / "android-local.js")

# The exact same minified bytes and examples are used by both device shells.
from arena_web_build import export
export(str(args.assets))

# The hard-coded «Покоління» pages (web/original) were retired in Dec 2026:
# Bible Arena is a game file on the universal engine, and the lamp forwards
# /arena/og to the new console. Package the old pages only from a tree that
# still has them.
source = here.parent / "firmware" / "BrainRing" / "web" / "original"
if (source / "index.html").is_file():
    original = args.assets / "original"
    original.mkdir(exist_ok=True, parents=True)
    html = (source / "index.html").read_text(encoding="utf-8")
    entry = '<script src="/arena/og/app.js"></script>'
    if html.count(entry) != 1:
        raise ValueError("Original Show index must load its canonical script once")
    html = html.replace(entry, '<script src="/arena/android-local.js"></script>\n' + entry)
    (original / "index.html").write_text(html, encoding="utf-8")
    for name in ("app.css", "app.js"):
        shutil.copyfile(source / name, original / name)

# The lamp verifies this exact archive against its own firmware before activation.
pack = args.assets / "arena-web.pack"
subprocess.run([sys.executable, str(here.parent / "firmware" / "BrainRing" / "tools" / "arena_web_build.py"),
                "--pack", str(pack)], check=True)
if not 0 < pack.stat().st_size <= 65536:
    raise ValueError("Arena web pack exceeds the native protocol limit")
