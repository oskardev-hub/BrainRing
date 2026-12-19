"""Offline update preflight. No signing, network, device or publish operations."""
from pathlib import Path
import hashlib
import io
import os
import subprocess
import sys
import tempfile
import unittest
from unittest.mock import call, patch
import warnings
import zipfile

ROOT = Path(__file__).resolve().parents[1]
TOOL = ROOT / 'scripts/verify_update.py'
FIXTURE = os.environ.get('BR_TEST_RELEASE_602')
COMPACT_FIXTURE = os.environ.get('BR_TEST_RELEASE_618')
HASH618 = 'b8604affe8433235d459944ab4d5ae60a7857f45cac076a106f79e5488898b74'
HASH602 = '0c0ab9303d8a6e27e3009ddd01abe5631f8340c96f7458d9448181912b8acdf7'
OLD = ROOT / 'server/brainring-ota/repository/2160037'
sys.path.insert(0, str(ROOT / 'scripts'))
import verify_update as verify


def sha(data):
    return hashlib.sha256(data).hexdigest()


def invoke(*args):
    return subprocess.run([sys.executable, '-B', str(TOOL), *map(str, args)],
                          text=True, capture_output=True, timeout=60)


def zip_bytes(files):
    out = io.BytesIO()
    with zipfile.ZipFile(out, 'w') as z:
        for name, data in files.items():
            z.writestr(name, data)
    return out.getvalue()


class UpdateTest(unittest.TestCase):
    def setUp(self):
        tmp = tempfile.TemporaryDirectory(prefix='brainring-preflight-')
        self.addCleanup(tmp.cleanup)
        self.temp = Path(tmp.name)

    def blocked(self, message, *args):
        run = invoke(*args)
        self.assertEqual(run.returncode, 2, run.stderr + run.stdout)
        self.assertIn(message, run.stderr, run.stderr)
        self.assertNotIn('Traceback', run.stderr)
        self.assertEqual(run.stdout, '', 'failed verification must not print success')

    def test_identity_is_pinned_even_for_a_higher_version(self):
        with self.assertRaisesRegex(verify.Blocked, 'сертификат'):
            verify.check_identity('com.quizbuzzer.kolyademo.brainring', 'a'*64, 999, 588)
        with self.assertRaisesRegex(verify.Blocked, 'applicationId'):
            verify.check_identity('com.quizbuzzer.kolyademo.arena.bletest', 'a'*64, 999, 588)

    def test_ambiguous_zip_paths_and_nested_installers_are_never_accepted(self):
        link = zipfile.ZipInfo('link')
        link.create_system = 3
        link.external_attr = 0o120777 << 16
        for names in (['a', 'A'], ['twice', 'twice'], [link], ['../outside'], ['C:/absolute'],
                      ['source/old.APK'], ['source/sub.zip'], ['path/.env'], ['leftover.pem']):
            out = io.BytesIO()
            with self.subTest(names=names), warnings.catch_warnings(), zipfile.ZipFile(out, 'w') as z:
                warnings.simplefilter('ignore', UserWarning)
                for name in names:
                    z.writestr(name, b'fixture')
            with self.subTest(names=names), zipfile.ZipFile(out) as z:
                with self.assertRaises(verify.Blocked):
                    verify.safe_names(z, source=True)

    def test_compact_inventory_has_separate_trust_and_checks_both_pairs(self):
        # Fixture bytes only: exercise the format dispatcher and ensure it calls
        # all the existing validators. The real-file test below runs the actual SDK.
        files = {'BrainRing.apk': b'apk', 'INSTALL.txt': b'BrainRing 0.7.19 (619)\n',
                 **{f'{role}-{form}.bin': f'{role}-{form}'.encode()
                    for role in verify.SLOTS for form in ('app', 'full')}}
        def bundle(assets):
            return zip_bytes({**assets, 'checksums.txt': verify.checksum_list(assets)})
        raw = bundle(files)
        with patch.object(verify, 'inspect_apk', return_value=(619, '0.7.19')) as apk, \
             patch.object(verify, 'check_app') as app, patch.object(verify, 'check_full') as full:
            selected, summary = verify.verify_release(raw, 618, True)
            self.assertEqual(selected['android/BrainRing-619.apk'], b'apk')
            self.assertIn('отчёта CI в этом ZIP нет', summary)
            apk.assert_called_once_with(files['BrainRing.apk'], 618)
            self.assertEqual(app.call_args_list, [call(files[r + '-app.bin'], r) for r in verify.SLOTS])
            self.assertEqual(full.call_args_list, [call(files[r + '-full.bin'], files[r + '-app.bin'], r)
                                                   for r in verify.SLOTS])
            with self.assertRaisesRegex(verify.Blocked, 'INSTALL'):
                verify.verify_release(bundle(dict(files, **{'INSTALL.txt': b'BrainRing 0.7.18 (618)'})), 618, False)
        for name in ('INSTALL.txt', 'lamp-full.bin', 'button-app.bin'):
            with self.subTest(missing=name), self.assertRaisesRegex(verify.Blocked, 'компактный'):
                verify.release_files(bundle({k: v for k, v in files.items() if k != name}))
        with self.assertRaisesRegex(verify.Blocked, 'SHA-256'):
            verify.release_files(zip_bytes({**files, 'checksums.txt': b'no sums'}))
        for code, message in ((602, 'старым'), (618, 'Неизменяемый')):
            with self.subTest(code=code), patch.object(verify, 'inspect_apk', return_value=(code, '0.7.2')), \
                 self.assertRaisesRegex(verify.Blocked, message):
                verify.verify_release(raw, 588, False)

    @unittest.skipUnless(COMPACT_FIXTURE, 'set BR_TEST_RELEASE_618 for the real compact APK/USB kit')
    def test_real_compact_618_is_verified_and_only_app_images_prepared(self):
        args = (COMPACT_FIXTURE, '--installed-code', 611, '--sha256', HASH618)
        output = self.temp / 'prepared.zip'
        run = invoke(*args, '--prepare', output)
        self.assertEqual(run.returncode, 0, run.stderr)
        self.assertIn('0.7.18 (618)', run.stdout)
        self.assertIn('отчёта CI в этом ZIP нет', run.stdout)
        with zipfile.ZipFile(output) as prepared, zipfile.ZipFile(COMPACT_FIXTURE) as release:
            expected = {'android/BrainRing-618.apk': release.read('BrainRing.apk'),
                        'README.txt': (ROOT / 'scripts/dist-README.txt').read_bytes()}
            for role in verify.SLOTS:
                expected[f'usb-only/{role}/BrainRing_{role}_USB_ONLY_APP_0x10000.bin'] = release.read(role + '-app.bin')
            self.assertEqual(set(prepared.namelist()), {*expected, verify.SUMS})
            for name, contents in expected.items():
                self.assertEqual(prepared.read(name), contents)
            self.assertEqual(prepared.read(verify.SUMS), verify.checksum_list(expected))
        run = invoke(*args, '--check-prepared', output)
        self.assertEqual(run.returncode, 0, run.stderr)
        self.blocked('versionCode', COMPACT_FIXTURE, '--installed-code', 618, '--sha256', HASH618)
        self.blocked('внешней SHA-256', COMPACT_FIXTURE, '--installed-code', 611)

    def test_unpinned_zip_or_corruption_is_not_recommended(self):
        data = zip_bytes({'BrainRing-602.apk': b'fixture'})
        path = self.temp / 'download.zip'
        path.write_bytes(data)
        self.blocked('SHA-256', path, '--installed-code', 588)
        self.blocked('SHA-256', path, '--installed-code', 588, '--sha256', '1'*64)
        path.write_bytes(data[:-20])
        self.blocked('СТОП', path, '--installed-code', 588, '--sha256', sha(path.read_bytes()))

    def test_no_signed_apk_in_ci_download(self):
        for ci in ('LOCAL_KEY', 'UNSIGNED'):
            data = zip_bytes({f'BrainRing_Android_0.7.2_602_{ci}_6db7c3fa78.apk': b'fixture'})
            path = self.temp / 'ci.zip'
            path.write_bytes(data)
            self.blocked('APK', path, '--installed-code', 588, '--sha256', sha(data))

    def test_neither_usb_image_is_an_ota_update(self):
        for label in ('FULL_0x0', 'APP_0x10000'):
            path = self.temp / f'BrainRing_lamp_6db7c3fa78_USB_ONLY_{label}.bin'
            path.write_bytes(b'\xe9' + bytes(65535))
            self.blocked('USB', path, '--installed-sequence', 2160036)
            renamed = path.with_suffix('.brota')
            path.rename(renamed)
            self.blocked('OTA', renamed, '--installed-sequence', 2160036)

    @unittest.skipUnless(FIXTURE, 'set BR_TEST_RELEASE_602 to inspect all four real BIN files')
    def test_usb_type_and_role_come_from_content_not_filename(self):
        with zipfile.ZipFile(FIXTURE) as release:
            for name in release.namelist():
                if not name.endswith('.bin'):
                    continue
                role = name.split('_')[1]
                other = 'button' if role == 'lamp' else 'lamp'
                form = 'APP_0x10000' if 'APP' in name else 'FULL_0x0'
                path = self.temp / name
                path.write_bytes(release.read(name))
                run = invoke(path, '--usb-role', role)
                self.assertEqual(run.returncode, 0, run.stderr)
                self.assertIn(form, run.stdout)
                self.assertIn('не OTA', run.stdout)
                self.blocked('APP', path, '--usb-role', other)
                opposite = 'FULL_0x0' if form.startswith('APP') else 'APP_0x10000'
                wrong = self.temp / ('wrong_' + name.replace(form, opposite))
                wrong.write_bytes(path.read_bytes())
                self.blocked('имя', wrong, '--usb-role', role)
                wrong = self.temp / name.replace(form, form.split('_')[0] + '_0x1000')
                wrong.write_bytes(path.read_bytes())
                self.blocked('имя', wrong, '--usb-role', role)

    @unittest.skipUnless(FIXTURE, 'set BR_TEST_RELEASE_602 for simulated repackaging')
    def test_immutable_602_cannot_be_relabeled_with_recomputed_hashes_or_wrong_instructions(self):
        # Synthetic packaging of the original signed APK, not a new build or approved release.
        with zipfile.ZipFile(FIXTURE) as release:
            files = {name: release.read(name) for name in release.namelist() if name != 'SHA256SUMS.txt'}
        source = 'BrainRing-source-6db7c3fa78.zip'
        with zipfile.ZipFile(io.BytesIO(files[source])) as archive:
            commit = archive.comment
            contents = {name: archive.read(name) for name in archive.namelist()}
        template = (ROOT / 'scripts/dist-README.txt').read_bytes()
        path = self.temp / 'synthetic.zip'
        for readme in [template, b'unapproved instructions']:
            buf = io.BytesIO()
            with zipfile.ZipFile(buf, 'w') as z:
                z.comment = commit
                for name, data in contents.items():
                    z.writestr(name, readme if name == 'scripts/dist-README.txt' else data)
            payload = files | {'README.txt': readme, source: buf.getvalue()}
            payload['SHA256SUMS.txt'] = ''.join(f'{sha(d)}  {n}\n' for n, d in payload.items()).encode()
            data = zip_bytes(payload)
            path.write_bytes(data)
            args = (path, '--installed-code', 588, '--sha256', sha(data))
            reason = '602' if readme == template else 'README'
            self.blocked(reason, *args, '--prepare', self.temp / 'forbidden.zip')
            self.assertFalse((self.temp / 'forbidden.zip').exists())

    @unittest.skipUnless((OLD / 'manifest.bin').exists(), 'historical fixture omitted from release ZIP')
    def test_signed_ota_is_separate_monotonic_and_byte_bound(self):
        raw = b''.join((OLD / name).read_bytes() for name in ('manifest.bin', 'lamp.bin', 'button.bin'))
        path = self.temp / 'historical.brota'
        path.write_bytes(raw)
        run = invoke(path, '--installed-sequence', 2160036)
        self.assertEqual(run.returncode, 0, run.stderr)
        self.assertIn('2160037', run.stdout)
        self.blocked('sequence', path, '--installed-sequence', 2160037)
        self.blocked('sequence', path, '--installed-sequence', 2160063)
        for altered in (raw[:-1], raw+b'x', raw[:210]+bytes([raw[210]^1])+raw[211:],
                        raw[:999]+bytes([raw[999]^1])+raw[1000:]):
            path.write_bytes(altered)
            self.blocked('OTA', path, '--installed-sequence', 2160036)

    @unittest.skipUnless(FIXTURE, 'set BR_TEST_RELEASE_602 to exercise the actual APK and USB images')
    def test_real_release_prepares_only_verified_files_without_destructive_readme(self):
        args = (FIXTURE, '--installed-code', 588, '--sha256', HASH602)
        self.blocked('README', *args)
        outputs = [self.temp / n for n in ('one.zip', 'two.zip')]
        for output in outputs:
            run = invoke(*args, '--prepare', output)
            self.assertEqual(run.returncode, 0, run.stderr)
            self.assertIn('OTA', run.stdout)
        self.assertEqual(outputs[0].read_bytes(), outputs[1].read_bytes())
        with zipfile.ZipFile(outputs[0]) as prepared, zipfile.ZipFile(FIXTURE) as source:
            apk = 'BrainRing-602.apk'
            expected = {'android/' + apk: source.read(apk)}
            for role in ('lamp', 'button'):
                name = f'BrainRing_{role}_6db7c3fa78_USB_ONLY_APP_0x10000.bin'
                expected[f'usb-only/{role}/{name}'] = source.read(name)
            self.assertEqual(set(prepared.namelist()), {*expected, 'README.txt', 'SHA256SUMS.txt'})
            self.assertEqual(prepared.read('README.txt'), (ROOT / 'scripts/dist-README.txt').read_bytes())
            self.assertNotIn('сначала нужно удалить', prepared.read('README.txt').decode())
            for name, data in expected.items():
                self.assertEqual(prepared.read(name), data)
            listed = prepared.read('SHA256SUMS.txt').decode().splitlines()
            self.assertEqual(sorted(listed), sorted(f'{sha(prepared.read(n))}  {n}'
                                                    for n in {*expected, 'README.txt'}))
        self.blocked('уже существует', *args, '--prepare', outputs[0])
        self.assertEqual(outputs[0].read_bytes(), outputs[1].read_bytes())
        run = invoke(*args, '--check-prepared', outputs[0])
        self.assertEqual(run.returncode, 0, run.stderr)
        outputs[1].write_bytes(outputs[1].read_bytes() + b'unlisted payload')
        self.blocked('не совпадает', *args, '--check-prepared', outputs[1])
        link = self.temp / 'through-link.zip'
        link.symlink_to(outputs[0])
        self.blocked('уже существует', *args, '--prepare', link)
        self.assertTrue(link.is_symlink())
        self.assertEqual(sha(Path(FIXTURE).read_bytes()), HASH602)

    @unittest.skipUnless(FIXTURE, 'set BR_TEST_RELEASE_602 for full adversarial checks')
    def test_real_release_rejects_rehashed_mixups_before_writing(self):
        with zipfile.ZipFile(FIXTURE) as z:
            files = {n: z.read(n) for n in z.namelist()}
        lamp = 'BrainRing_lamp_6db7c3fa78_USB_ONLY_APP_0x10000.bin'
        button = lamp.replace('lamp', 'button')
        full = lamp.replace('APP_0x10000', 'FULL_0x0')
        source = 'BrainRing-source-6db7c3fa78.zip'
        path, target = self.temp / 'changed.zip', self.temp / 'out.zip'
        self.blocked('SHA-256', FIXTURE, '--installed-code', 588, '--sha256', '0'*64,
                     '--prepare', target)
        for message, changes in [
            ('SHA-256', {'SHA256SUMS.txt': files['SHA256SUMS.txt']*2}),
            ('SHA-256', {'SHA256SUMS.txt': files['SHA256SUMS.txt'].split(b'\n', 1)[1]}),
            ('APP', {lamp: files[button]}),
            ('FULL', {full: files[full][:-1]}),
            ('APP', {lamp: files[full]}),
            ('APP', {lamp: files[lamp][:-1] + bytes([files[lamp][-1]^1])}),
            ('FULL', {full: files[full][:0x8000] + b'\x00' + files[full][0x8001:]}),
            ('FULL', {full: files[full][:0xe000] + b'\x00' + files[full][0xe001:]}),
            ('FULL', {full: files[full][:0x1000] + bytes([files[full][0x1000]^1]) + files[full][0x1001:]}),
            ('CHECKS', {'CHECKS.txt': files['CHECKS.txt'].replace(b'success', b'failure')}),
            ('commit', {source: files[source][:-40] + b'1'*40}),
            ('APK', {'BUILD-INFO.txt': files['BUILD-INFO.txt'].replace(b'"602"', b'"999"')}),
            ('OTA', {'fake.brota': files[lamp]}),
            ('ZIP', {'../other.txt': b'bad'}),
        ]:
            with self.subTest(message=message, name=next(iter(changes))):
                changed = files | changes
                if 'SHA256SUMS.txt' not in changes:
                    changed['SHA256SUMS.txt'] = ''.join(f'{sha(d)}  {n}\n' for n,d in changed.items()
                                                        if n != 'SHA256SUMS.txt').encode()
                data = zip_bytes(changed)
                path.write_bytes(data)
                self.blocked(message, path, '--installed-code', 588, '--sha256', sha(data),
                             '--prepare', target)
                self.assertFalse(target.exists())

    @unittest.skipUnless(FIXTURE, 'set BR_TEST_RELEASE_602 to verify the real APK')
    def test_actual_apk_refuses_repeat_downgrade_or_bad_signature(self):
        apk = self.temp / 'BrainRing-602.apk'
        with zipfile.ZipFile(FIXTURE) as z:
            data = z.read(apk.name)
        apk.write_bytes(data)
        run = invoke(apk, '--installed-code', 588)
        self.assertEqual(run.returncode, 0, run.stderr)
        self.assertIn('0.7.2 (602)', run.stdout)
        self.blocked('versionCode', apk, '--installed-code', 602)
        self.blocked('versionCode', apk, '--installed-apk', apk)
        self.blocked('versionCode', apk, '--installed-code', 588, '--published-code', 603)
        apk.write_bytes(data[:4096] + bytes([data[4096]^1]) + data[4097:])
        self.blocked('APK', apk, '--installed-code', 588)

    @unittest.skipUnless(FIXTURE and os.environ.get('ANDROID_SDK_ROOT'), 'set the SDK root and release fixture')
    def test_sdk_root_suffices_but_missing_sdk_is_not_a_pass(self):
        apk = self.temp / 'candidate.apk'
        with zipfile.ZipFile(FIXTURE) as z:
            apk.write_bytes(z.read('BrainRing-602.apk'))
        cmd = [sys.executable, '-B', str(TOOL), str(apk), '--installed-code', '588']
        env = dict(os.environ, BR_BUILD_TOOLS='', ANDROID_HOME='')
        ok = subprocess.run(cmd, capture_output=True, text=True, env=env, timeout=60)
        self.assertEqual(ok.returncode, 0, ok.stderr)
        env['ANDROID_SDK_ROOT'] = ''
        missing = subprocess.run(cmd, capture_output=True, text=True, env=env, timeout=60)
        self.assertEqual(missing.returncode, 2)
        self.assertIn('BR_BUILD_TOOLS', missing.stderr)


if __name__ == '__main__':
    unittest.main(verbosity=2)
