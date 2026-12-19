#!/usr/bin/env python3
"""Fail-closed OTA catalogue. Approval is separate from building and publishing.

No build hook calls approve. A device-test attestation applies to exact source
and image bytes; changing/rebuilding anything requires another attestation.
"""
import argparse
import fcntl
import hashlib
import json
import os
from pathlib import Path
import shutil
import struct
import tempfile
from cryptography.hazmat.primitives import hashes, serialization
from cryptography.hazmat.primitives.asymmetric import ec

FORMAT = struct.Struct('<8sHH8I32s32s32s32sI16s')
ENVELOPE_SIZE = 266
HARDWARE = 0x53330401
IGNORED = {'.pio', '.git', 'node_modules', '__pycache__', 'build', 'build_output', 'testclasses', 'classes'}
REQUIRED_TESTS = {'lamp_boot', 'button_boot', 'pairing_and_press', 'update_and_reconnect', 'power_loss_recovery'}


def digest(data):
    return hashlib.sha256(data).digest()


def source_digest(root):
    root = Path(root).resolve(strict=True)
    if not root.is_dir():
        raise ValueError('Source must be a directory')
    items = []
    for directory, dirs, names in os.walk(root, followlinks=False):
        base = Path(directory)
        dirs[:] = sorted(x for x in dirs if x not in IGNORED)
        for name in dirs + sorted(names):
            p = base / name
            if p.is_symlink():
                raise ValueError('Source symlinks are not permitted: ' + str(p.relative_to(root)))
        for name in sorted(names):
            p = base / name
            if not p.is_file():
                raise ValueError('Non-regular source entry')
            rel = p.relative_to(root).as_posix()
            items.append((rel, digest(p.read_bytes()).hex(), p.stat().st_size))
    if not items:
        raise ValueError('Empty source tree')
    return digest(json.dumps(sorted(items), ensure_ascii=False, separators=(',', ':')).encode())


def image(path, role):
    data = Path(path).read_bytes()
    limit = 0x1b0000 if role == 'LAMP' else 0x140000
    own = ('BRAINRING_ROLE_' + role + '_S3_V1').encode()
    other = b'BRAINRING_ROLE_BUTTON_S3_V1' if role == 'LAMP' else b'BRAINRING_ROLE_LAMP_S3_V1'
    if not 65536 <= len(data) <= limit or data[0] != 0xe9 or data[12:14] != b'\x09\x00' or data[32:36] != bytes.fromhex('3254cdab') or own not in data or (role == 'BUTTON' and other in data):
        raise ValueError('Wrong APP image size/chip/role: ' + role)
    return data


def inspect(source, lamp, button):
    a, b = image(lamp, 'LAMP'), image(button, 'BUTTON')
    return {'source_sha256': source_digest(source).hex(), 'lamp_sha256': digest(a).hex(), 'button_sha256': digest(b).hex()}


def attest(evidence, exact):
    raw = Path(evidence).read_bytes()
    data = json.loads(raw)
    if data.get('schema') != 1 or data.get('decision') != 'device-tested' or not isinstance(data.get('tester'), str) or not data['tester'].strip():
        raise ValueError('Explicit real-device test decision required')
    if any(data.get(k) != v for k, v in exact.items()):
        raise ValueError('Test evidence does not match exact sources/images')
    checks = data.get('checks')
    if not isinstance(checks, dict) or any(checks.get(k) is not True for k in REQUIRED_TESTS):
        raise ValueError('Required device tests are incomplete')
    # Recorded identifiers and notes allow an operator to audit what was tested.
    if not all(isinstance(data.get(k), str) and data[k].strip() for k in ('lamp_device', 'button_device', 'tested_at', 'notes')):
        raise ValueError('Test device identities/time/notes required')
    return raw


def approve(source, lamp, button, evidence, keyfile, sequence, output):
    if type(sequence) is not int or not 1 <= sequence <= 0xffffffff:
        raise ValueError('Invalid release sequence')
    a, b = image(lamp, 'LAMP'), image(button, 'BUTTON')
    exact = {'source_sha256': source_digest(source).hex(), 'lamp_sha256': digest(a).hex(), 'button_sha256': digest(b).hex()}
    proof = attest(evidence, exact)
    # Key is deliberately outside source/release archives and never returned.
    keypath = Path(keyfile)
    if keypath.stat().st_mode & 0o077:
        raise ValueError('Approval private key permissions must be 0600 or stricter')
    key = serialization.load_pem_private_key(keypath.read_bytes(), None)
    if not isinstance(key, ec.EllipticCurvePrivateKey) or not isinstance(key.curve, ec.SECP256R1):
        raise ValueError('P-256 approval key required')
    body = FORMAT.pack(b'BRREL002', 2, 9, sequence, 3, 2, 2, 2, 2, len(a), len(b), digest(a), digest(b), bytes.fromhex(exact['source_sha256']), digest(proof), HARDWARE, bytes(16))
    signature = key.sign(body, ec.ECDSA(hashes.SHA256()))
    envelope = body + struct.pack('<H', len(signature)) + signature.ljust(72, b'\0')
    out = Path(output)
    out.parent.mkdir(parents=True, exist_ok=True)
    # Exclusive create: approvals never silently overwrite a previous decision.
    with out.open('xb') as f:
        f.write(envelope)
        f.flush()
        os.fsync(f.fileno())
    return envelope


def verify(envelope, publickey):
    if len(envelope) != ENVELOPE_SIZE:
        raise ValueError('Wrong signed envelope length')
    fields = FORMAT.unpack(envelope[:192])
    magic, schema, chip, seq, flags, lmin, lmax, bmin, bmax, ls, bs, lh, bh, sh, eh, hardware, reserved = fields
    n = struct.unpack_from('<H', envelope, 192)[0]
    if magic != b'BRREL002' or schema != 2 or chip != 9 or not seq or flags != 3 or hardware != HARDWARE or reserved != bytes(16):
        raise ValueError('Invalid release layout')
    if not (lmin == lmax == bmin == bmax == 2 and 65536 <= ls <= 0x1b0000 and 65536 <= bs <= 0x140000 and 8 <= n <= 72):
        raise ValueError('Incompatible release')
    if envelope[194+n:] != bytes(72-n) or any(h == bytes(32) for h in (lh, bh, sh, eh)):
        raise ValueError('Noncanonical release')
    key = serialization.load_pem_public_key(Path(publickey).read_bytes())
    if not isinstance(key, ec.EllipticCurvePublicKey) or not isinstance(key.curve, ec.SECP256R1):
        raise ValueError('P-256 public key required')
    key.verify(envelope[194:194+n], envelope[:192], ec.ECDSA(hashes.SHA256()))
    return {'release': seq, 'lamp_size': ls, 'button_size': bs, 'lamp_hash': lh, 'button_hash': bh, 'source_hash': sh, 'evidence_hash': eh}


def publish(repository, envelopefile, publickey, source, lamp, button, evidence):
    envelope = Path(envelopefile).read_bytes()
    m = verify(envelope, publickey)
    a, b = image(lamp, 'LAMP'), image(button, 'BUTTON')
    proof = attest(evidence, inspect(source, lamp, button))
    if (len(a), len(b), digest(a), digest(b), source_digest(source), digest(proof)) != (m['lamp_size'], m['button_size'], m['lamp_hash'], m['button_hash'], m['source_hash'], m['evidence_hash']):
        raise ValueError('Approval invalidated by changed sources/images/evidence')
    root = Path(repository)
    root.mkdir(parents=True, exist_ok=True)
    with (root / '.publish.lock').open('a') as lock:
        fcntl.flock(lock, fcntl.LOCK_EX)
        current = root / 'current.json'
        if current.exists() and json.loads(current.read_text())['release'] >= m['release']:
            raise ValueError('Release sequence must increase; no silent rollback/overwrite')
        target = root / str(m['release'])
        if target.exists():
            # An interrupted prior publish may have committed the immutable
            # directory but not the channel pointer. Reuse exact bytes only.
            expected = {'manifest.bin': envelope, 'lamp.bin': a, 'button.bin': b, 'evidence.json': proof}
            if any((target/k).read_bytes() != v for k, v in expected.items()):
                raise ValueError('Existing release differs')
        else:
            stage = Path(tempfile.mkdtemp(prefix='.pending-', dir=root))
            try:
                for name, data in {'manifest.bin': envelope, 'lamp.bin': a, 'button.bin': b, 'evidence.json': proof}.items():
                    with (stage/name).open('wb') as f:
                        f.write(data); f.flush(); os.fsync(f.fileno())
                os.rename(stage, target)
            finally:
                if stage.exists(): shutil.rmtree(stage)
        pointer = root / '.current.tmp'
        with pointer.open('w') as f:
            json.dump({'release': m['release'], 'manifest_sha256': digest(envelope).hex()}, f)
            f.flush(); os.fsync(f.fileno())
        os.replace(pointer, current)
        fd = os.open(root, os.O_RDONLY | os.O_DIRECTORY)
        try: os.fsync(fd)
        finally: os.close(fd)
    return m['release']


def bundle(approval,publickey,lamp,button,output):
    raw=Path(approval).read_bytes();m=verify(raw,publickey);a=image(lamp,'LAMP');b=image(button,'BUTTON')
    if digest(a)!=m['lamp_hash'] or digest(b)!=m['button_hash'] or len(a)!=m['lamp_size'] or len(b)!=m['button_size']:raise ValueError('Bundle images differ from approval')
    with Path(output).open('xb') as f:f.write(raw+a+b);f.flush();os.fsync(f.fileno())


def served_release(repository, publickey, release=None):
    root = Path(repository)
    current = root / 'current.json'
    if release is None and not current.exists():
        return None
    pointer = json.loads(current.read_text()) if release is None else None
    seq = pointer['release'] if pointer else release
    if type(seq) is not int or not 1 <= seq <= 0xffffffff:
        raise ValueError('Invalid channel pointer')
    folder = root / str(seq)
    if not folder.exists():
        if release is None:
            # A channel exists but its published directory vanished. Returning None
            # here lets phones mistake an outage (503) for no updates (204).
            raise ValueError('Current release directory is missing')
        return None
    envelope = (folder/'manifest.bin').read_bytes()
    if pointer and digest(envelope).hex() != pointer['manifest_sha256']:
        raise ValueError('Channel pointer digest mismatch')
    m = verify(envelope, publickey)
    if m['release'] != seq:
        raise ValueError('Wrong channel release')
    blobs = {'manifest.bin': envelope, 'lamp.bin': (folder/'lamp.bin').read_bytes(), 'button.bin': (folder/'button.bin').read_bytes()}
    if digest(blobs['lamp.bin']) != m['lamp_hash'] or digest(blobs['button.bin']) != m['button_hash'] or digest((folder/'evidence.json').read_bytes()) != m['evidence_hash']:
        raise ValueError('Published artifacts changed; OTA suspended')
    return seq, blobs


def main():
    p = argparse.ArgumentParser(description=__doc__)
    sub = p.add_subparsers(dest='command', required=True)
    inspectp = sub.add_parser('inspect')
    approvep = sub.add_parser('approve')
    publishp = sub.add_parser('publish')
    bundlep=sub.add_parser('bundle')
    for name in ('approval','public-key','lamp','button','output'):bundlep.add_argument('--'+name,required=True)
    for parser in (inspectp, approvep, publishp):
        for name in ('source', 'lamp', 'button'): parser.add_argument('--'+name, required=True)
    for parser in (approvep, publishp): parser.add_argument('--evidence', required=True)
    approvep.add_argument('--private-key', required=True)
    approvep.add_argument('--release', type=int, required=True)
    approvep.add_argument('--output', required=True)
    approvep.add_argument('--confirm-real-device-tests', action='store_true', required=True)
    publishp.add_argument('--repository', required=True)
    publishp.add_argument('--approval', required=True)
    publishp.add_argument('--public-key', required=True)
    args = p.parse_args()
    if args.command=='bundle':
        bundle(args.approval,args.public_key,args.lamp,args.button,args.output);print('Signed bundle written; not added to automatic OTA catalogue.')
    elif args.command == 'inspect': print(json.dumps(inspect(args.source, args.lamp, args.button), indent=2))
    elif args.command == 'approve':
        approve(args.source, args.lamp, args.button, args.evidence, args.private_key, args.release, args.output)
        print('Exact release approved; nothing published.')
    else:
        seq = publish(args.repository, args.approval, args.public_key, args.source, args.lamp, args.button, args.evidence)
        print('Approved OTA catalogue release:', seq)


if __name__ == '__main__': main()
