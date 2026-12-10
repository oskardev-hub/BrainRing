#!/usr/bin/env python3
"""Package the canonical lamp operator and audience pages with the Android-only bridge."""
from pathlib import Path
import argparse
import shutil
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
