"""Check the public BLE identity embedded in a release lamp image."""
from pathlib import Path
import re
import sys

root = Path(__file__).resolve().parents[1]
fw = root / (root / 'source/CURRENT').read_text().strip() / 'firmware'
paired = re.search(r'(?m)^#define BRAINRING_PAIRED_RELEASE_SEQUENCE (\d+)$',
                   (fw/'WirelessCommon/ReleaseVersion.h').read_text()).group(1)
image = Path(sys.argv[1]).read_bytes()
versions = set(re.findall(rb'OTA2_LOCAL_(\d+)', image))
if versions != {paired.encode()} or b'BRAINRING_ROLE_LAMP_S3_V1' not in image:
    raise SystemExit(f'Unexpected lamp identity {versions!r}, expected {paired}')
print('PASS lamp BLE release', paired)
