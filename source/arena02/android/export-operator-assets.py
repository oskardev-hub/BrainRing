#!/usr/bin/env python3
"""Package the canonical lamp operator and audience pages with the Android-only bridge."""
from pathlib import Path
import argparse
import shutil

parser = argparse.ArgumentParser()
parser.add_argument("assets", type=Path)
args = parser.parse_args()
here = Path(__file__).resolve().parent
source = here.parent / "firmware" / "BrainRing" / "web" / "operator"
destination = args.assets / "operator"
destination.mkdir(exist_ok=True, parents=True)
for name in ("console.html", "public.html"):
    html = (source / name).read_text(encoding="utf-8")
    if "</head>" not in html:
        raise ValueError(f"{name} has no head")
    html = html.replace("</head>", '<script src="/arena/android-local.js"></script>\n</head>', 1)
    (destination / name).write_text(html, encoding="utf-8")
shutil.copyfile(here / "assets" / "operator-android-local.js", destination / "android-local.js")
