#!/usr/bin/env python3
"""The files for GitHub Latest: names the app asks for, signature and image checks."""
from pathlib import Path
import hashlib
import json
import re
import struct
import sys
import tempfile

from cryptography.exceptions import InvalidSignature
from cryptography.hazmat.primitives import hashes, serialization
from cryptography.hazmat.primitives.asymmetric import ec

ROOT = Path(__file__).resolve().parents[1]
sys.path[:0] = [str(ROOT / 'tools'), str(ROOT / 'tools/release')]
import latest_assets  # noqa: E402
import release_gate as gate  # noqa: E402

SEQ = 2160072
lamp = b'OTA2_LOCAL_%d' % SEQ + b'L' * 70000
button = b'B' * 70000
apk = b'signed apk fixture'


def package(key, a=lamp, b=button):
    h = lambda x: hashlib.sha256(x).digest()  # noqa: E731
    body = gate.FORMAT.pack(b'BRREL002', 2, 9, SEQ, 3, 2, 2, 2, 2, len(a), len(b), h(a), h(b),
                            h(b'source'), h(b'evidence'), gate.HARDWARE, bytes(16))
    s = key.sign(body, ec.ECDSA(hashes.SHA256()))
    return body + struct.pack('<H', len(s)) + s.ljust(72, b'\0') + a + b


def refused(error, *args):
    try:
        latest_assets.layout(*args)
    except error:
        return
    raise AssertionError('accepted a wrong file')


with tempfile.TemporaryDirectory() as d:
    key = ec.generate_private_key(ec.SECP256R1())
    pub = Path(d) / 'public.pem'
    pub.write_bytes(key.public_key().public_bytes(serialization.Encoding.PEM,
                                                  serialization.PublicFormat.SubjectPublicKeyInfo))
    good = package(key)
    files = latest_assets.layout(good, apk, '0.7.29', 629, lamp, button, pub)
    current = files['BrainRing_OTA_current_manifest.bin']
    assert len(current) == 266 and good == files['BrainRing_OTA_current_package.brota']
    assert current + files[f'BrainRing_OTA_{SEQ}_lamp.bin'] + files[f'BrainRing_OTA_{SEQ}_button.bin'] == good
    catalog = json.loads(files['BrainRing_Android_brainring_latest.json'])
    assert files[catalog['path'].removeprefix('/bootstrap/')] == apk
    assert catalog['sha256'] == hashlib.sha256(apk).hexdigest() and catalog['versionCode'] == 629

    refused(ValueError, good, apk, '0.7.29', 629, lamp + b'x', button, pub)
    refused(ValueError, good[:-1], apk, '0.7.29', 629, lamp, button[:-1], pub)
    refused(ValueError, good, apk, '0.7', 629, lamp, button, pub)
    old = lamp.replace(b'2160072', b'2160070')
    refused(ValueError, package(key, a=old), apk, '0.7.29', 629, old, button, pub)
    other = package(ec.generate_private_key(ec.SECP256R1()))
    refused(InvalidSignature, other, apk, '0.7.29', 629, lamp, button, pub)

# Every fixed name must be one the Android transport can ask for.
java = next(ROOT.glob('source/*/arena02/android/src/com/quizbuzzer/kolyademo/ReleaseAssetSource.java')).read_text(encoding='utf-8')
for name in ('BrainRing_OTA_current_manifest.bin', 'BrainRing_OTA_current_package.brota',
             'BrainRing_Android_brainring_latest.json'):
    assert name in files and f'"{name}"' in java
assert re.search(r'PUBLIC_REPOSITORY = "oskardev-hub/BrainRing"', java)
print('PASS GitHub Latest assets: app names, signature, exact images, release number')
