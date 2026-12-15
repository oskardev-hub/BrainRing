"""The one place that names the maintained source tree.

Every check and build script imports these paths, so moving the tree later is a
one-line change here (plus BR_TREE in the shell scripts that source tree.sh).
"""
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
TREE = ROOT / (ROOT / 'source/CURRENT').read_text(encoding='utf-8').strip()
FW = TREE / 'firmware/BrainRing'
COMMON = TREE / 'firmware/WirelessCommon'
BUTTONS = TREE / 'firmware/WirelessButtons'
ANDROID = TREE / 'android'
