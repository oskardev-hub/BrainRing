#!/usr/bin/env python3
"""Lay out signed files under the names the app reads from GitHub Latest (ADR-11).

  latest_assets.py --package BrainRing-suite.brota --apk BrainRing-629.apk \
      --version 0.7.29 --code 629 --lamp lamp.bin --button button.bin --output ota-assets

Input is already signed. The tool checks the package signature with the public key,
the image digests and that the images are exactly the given lamp and button APP files.
It signs nothing and publishes nothing.
"""
import argparse
import hashlib
import json
from pathlib import Path
import re
import sys

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / 'tools'))
import release_gate as gate  # noqa: E402

PACKAGE = 'com.quizbuzzer.kolyademo.brainring'


def layout(package, apk, version, code, lamp, button, public_key):
    if not re.fullmatch(r'[0-9]{1,4}[.][0-9]{1,4}[.][0-9]{1,4}', version) or code < 1:
        raise ValueError('Invalid Android version')
    size = gate.ENVELOPE_SIZE
    envelope = package[:size]
    meta = gate.verify(envelope, public_key)
    a = package[size:size + meta['lamp_size']]
    b = package[size + meta['lamp_size']:]
    if (hashlib.sha256(a).digest(), hashlib.sha256(b).digest(), len(b)) != (
            meta['lamp_hash'], meta['button_hash'], meta['button_size']):
        raise ValueError('Package images differ from the signed manifest')
    if a != lamp or b != button:
        raise ValueError('Package images differ from the release lamp and button files')
    seq = meta['release']
    if b'OTA2_LOCAL_%d' % seq not in a:
        raise ValueError('Lamp image reports another release number')
    name = f'BrainRing_{version}_Android{code}.apk'
    catalog = {'schema': 1, 'package': PACKAGE, 'versionCode': code, 'versionName': version,
               'path': '/bootstrap/' + name, 'sha256': hashlib.sha256(apk).hexdigest()}
    return {
        'BrainRing-suite.brota': package,
        'BrainRing_OTA_current_manifest.bin': envelope,
        'BrainRing_OTA_current_package.brota': package,
        f'BrainRing_OTA_{seq}_manifest.bin': envelope,
        f'BrainRing_OTA_{seq}_lamp.bin': a,
        f'BrainRing_OTA_{seq}_button.bin': b,
        name: apk,
        'BrainRing_Android_brainring_latest.json': (json.dumps(catalog) + '\n').encode(),
    }


def main():
    p = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    for name in ('package', 'apk', 'lamp', 'button', 'output'):
        p.add_argument('--' + name, required=True, type=Path)
    p.add_argument('--version', required=True)
    p.add_argument('--code', required=True, type=int)
    p.add_argument('--public-key', type=Path, default=ROOT / 'server/brainring-ota/approval-public.pem')
    x = p.parse_args()
    files = layout(x.package.read_bytes(), x.apk.read_bytes(), x.version, x.code,
                   x.lamp.read_bytes(), x.button.read_bytes(), x.public_key)
    x.output.mkdir(parents=True)
    for name, data in files.items():
        (x.output / name).write_bytes(data)
        print(hashlib.sha256(data).hexdigest(), '', name)


if __name__ == '__main__':
    main()
