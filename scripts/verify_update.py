#!/usr/bin/env python3
"""Проверка ZIP, APK, USB BIN и OTA BrainRing без подписи, установки, прошивки и отправки данных."""
import argparse
import base64
import hashlib
import io
import os
import re
import stat
import struct
import subprocess
import sys
import tempfile
import zipfile
import zlib
from functools import cache, reduce
from operator import xor
from pathlib import Path
from xml.etree import ElementTree as ET

ROOT = Path(__file__).resolve().parents[1]
PACKAGE = 'com.quizbuzzer.kolyademo.brainring'
OFFICIAL_CERT = '85b8d0700bac8d823403d4060d61a70f754279c4e423d0db92af60f988d498df'
# Only this exact older distribution is eligible for the README repair.
LEGACY_602 = '0c0ab9303d8a6e27e3009ddd01abe5631f8340c96f7458d9448181912b8acdf7'
# First published end-user bundle with simplified names; an immutable release.
COMPACT_618 = 'b8604affe8433235d459944ab4d5ae60a7857f45cac076a106f79e5488898b74'
SLOTS = {'lamp': 0x1b0000, 'button': 0x140000}
COMPACT_NAMES = {'BrainRing.apk', 'INSTALL.txt', 'checksums.txt',
                 *(f'{role}-{form}.bin' for role in SLOTS for form in ('app', 'full'))}
APP_DESC = b'\x32\x54\xcd\xab'
SUMS = 'SHA256SUMS.txt'
MIB = 1 << 20


class Blocked(Exception):
    """Safe to display; never include certificates, tool output or arbitrary file contents."""


def require(condition, message):
    if not condition:
        raise Blocked(message)


def sha(data):
    return hashlib.sha256(data).hexdigest()


def read_file(path):
    require(not path.is_symlink() and path.is_file() and 0 < path.stat().st_size <= 64*MIB,
            'Нужен обычный непустой файл до 64 МиБ, не ссылка.')
    return path.read_bytes()


@cache
def build_tools():
    bt = os.environ.get('BR_BUILD_TOOLS')
    if bt:
        return Path(bt).resolve()
    root = os.environ.get('ANDROID_SDK_ROOT') or os.environ.get('ANDROID_HOME')
    candidates = []
    if root:
        for path in (Path(root) / 'build-tools').glob('*'):
            version = path.name.removeprefix('android-')
            if re.fullmatch(r'[0-9]+(?:\.[0-9]+)*', version) and all(
                    (path / tool).is_file() for tool in ('aapt2', 'apksigner')):
                candidates.append((tuple(map(int, version.split('.'))), path.resolve()))
    require(candidates, 'Укажите BR_BUILD_TOOLS: каталог Android SDK с aapt2 и apksigner.')
    return max(candidates)[1]


def sdk(tool, *args):
    exe = build_tools() / tool
    require(exe.is_file(), f'Нет {tool} в BR_BUILD_TOOLS.')
    result = subprocess.run([exe, *args], stdin=subprocess.DEVNULL, capture_output=True, timeout=30)
    require(result.returncode == 0, f'APK: {tool} не подтвердил файл. Не удаляйте приложение.')
    return result.stdout.decode('utf-8')


def check_identity(package, digest, code, floor):
    require(package == PACKAGE, 'APK: другой applicationId. Это не обновление BrainRing.')
    require(digest == OFFICIAL_CERT, 'APK: сертификат неофициальный. Не удаляйте приложение.')
    require(528 <= code <= 2100000000 and code > floor,
            f'APK: versionCode {code} не подходит для обновления поверх {floor}.')


def inspect_apk(data, floor):
    # Both tools see exactly the same bytes, regardless of later changes at the input path.
    with tempfile.TemporaryDirectory(prefix='brainring-apk-') as temp:
        candidate = Path(temp) / 'candidate.apk'
        candidate.write_bytes(data)
        proof = sdk('apksigner', 'verify', '--verbose', '--print-certs-pem', candidate)
        badging = sdk('aapt2', 'dump', 'badging', candidate)
        manifest = sdk('aapt2', 'dump', 'xmltree', '--file', 'AndroidManifest.xml', candidate)
    certs = re.findall(r'^-----BEGIN CERTIFICATE-----\s+([a-zA-Z0-9+/=\s]+)-----END CERTIFICATE-----',
                       proof, re.M)
    require(len(certs) == 1 and re.search(r'^Number of signers: 1$', proof, re.M),
            'APK: требуется один подтверждённый сертификат.')
    require(re.search(r'^Verified using v[23] scheme .*: true$', proof, re.M),
            'APK: не подтверждена современная подпись APK v2/v3.')
    der = base64.b64decode(''.join(certs[0].split()), validate=True)
    package = re.match(r"package: name='([^']+)' versionCode='([0-9]+)' versionName='([0-9.]+)'", badging)
    require(package and 'application-debuggable' not in badging and
            not re.search(r':(?:testOnly|debuggable)\([^)]*\)=true|:(?:sharedUserId|versionCodeMajor)\(', manifest) and
            not re.search(r' (?:split|versionCodeMajor)=', badging.splitlines()[0]),
            'APK: нужен единый релизный APK с версией BrainRing.')
    code = int(package[2])
    check_identity(package[1], sha(der), code, floor)
    return code, package[3]


def esp_length(data, label):
    """Check the segment checksum and appended digest, excluding merged-image padding."""
    error = f'{label}: повреждён образ ESP32-S3 4 МБ.'
    require(len(data) >= 48 and data[0] == 0xe9 and 1 <= data[1] <= 16 and
            data[3] >> 4 == 2 and data[12:14] == b'\x09\x00' and data[23] == 1, error)
    offset, checksum = 24, 0xef
    for _ in range(data[1]):
        require(offset + 8 <= len(data), error)
        size = struct.unpack_from('<I', data, offset + 4)[0]
        offset += 8
        require(size % 4 == 0 and offset + size <= len(data), error)
        checksum = reduce(xor, data[offset:offset+size], checksum)
        offset += size
    end = (offset + 16) & ~15
    require(end + 32 <= len(data) and not any(data[offset:end-1]) and
            data[end-1] == checksum and hashlib.sha256(data[:end]).digest() == data[end:end+32], error)
    return end + 32


def check_app(app, role):
    label = f'APP {role}'
    markers = {r for r in SLOTS if f'BRAINRING_ROLE_{r.upper()}_S3_V1'.encode() in app}
    require(65536 <= len(app) <= SLOTS[role] and app[32:36] == APP_DESC
            and markers == {role} and esp_length(app, label) == len(app),
            f'{label}: не совпадают роль, формат или размер раздела.')


def check_full(full, app, role):
    label = f'FULL {role}'
    require(full[0x10000:] == app, f'{label}: в 0x10000 не тот APP.')
    end = esp_length(full[:0x8000], label)
    require(full[end:0x8000] == b'\xff' * (0x8000-end), f'{label}: некорректный загрузчик.')
    # Current S3 4 MiB layouts: BRAINRING_4MB.csv (lamp) and default.csv (button).
    slot = SLOTS[role]
    fs = 0x10000 + 2*slot
    parts = [(1, 2, 0x9000, 0x5000, b'nvs'), (1, 0, 0xe000, 0x2000, b'otadata'),
             (0, 16, 0x10000, slot, b'app0'), (0, 17, 0x10000+slot, slot, b'app1'),
             (1, 130, fs, 0x3f0000-fs, b'spiffs'), (1, 3, 0x3f0000, 0x10000, b'coredump')]
    table = b''.join(struct.pack('<HBBII16sI', 0x50aa, *entry, 0) for entry in parts)
    # MD5 is part of the ESP partition table format, not a trust anchor.
    table += b'\xeb\xeb' + b'\xff'*14 + hashlib.md5(table, usedforsecurity=False).digest()
    require(full[0x8000:0xe000] == table.ljust(0x6000, b'\xff'),
            f'{label}: неверная разметка или непустая область настроек.')
    # Arduino boot_app0.bin: select app0, never silently boot a stale app1.
    require(sha(full[0xe000:0x10000]) == 'f94c5d786a7a8fab06ac5d10e33bf37711a6697636dc037559ea19cc410a17f0',
            f'{label}: не подтверждён выбор app0.')


def inspect_usb(data, role, stem):
    """An isolated BIN can prove its shape, never the release that produced it."""
    is_app = data[32:36] == APP_DESC
    app = data if is_app else data[0x10000:]
    check_app(app, role)
    if not is_app:
        check_full(data, app, role)
    form = 'APP_0x10000' if is_app else 'FULL_0x0'
    tokens = set(re.split(r'[._ -]+', stem.lower()))
    labels = {t for t in tokens if t in {*SLOTS, 'app', 'full', 'ota'} or t.startswith('0x')}
    require(labels <= {role, *form.lower().split('_')}, 'USB: имя указывает другую роль, тип или адрес.')
    return form


def check_ota(data, installed):
    require(0 < installed < 2**31 and 266 < len(data) <= 0x300000 and data[:8] == b'BRREL002',
            'OTA: нужен подписанный .brota и известный sequence комплекта, не USB BIN.')
    # Reuse the maintained verifier, never a script or trust anchor from the download.
    sys.path.insert(0, str(ROOT / 'tools'))
    import release_gate as gate
    from cryptography.exceptions import InvalidSignature
    try:
        manifest = gate.verify(data[:gate.ENVELOPE_SIZE], ROOT / 'server/brainring-ota/approval-public.pem')
    except (ValueError, InvalidSignature, OSError) as error:
        raise Blocked('OTA: манифест или подпись не подтверждены.') from error
    seq = manifest['release']
    require(installed < seq < 2**31, f'OTA: sequence {seq} должен быть больше {installed}.')
    offset = gate.ENVELOPE_SIZE
    for role in ('lamp', 'button'):
        end = offset + manifest[role + '_size']
        image = data[offset:end]
        require(end <= len(data) and gate.digest(image) == manifest[role + '_hash'],
                f'OTA: размер или SHA-256 образа {role} не совпадает.')
        check_app(image, role)
        offset = end
    require(offset == len(data), 'OTA: лишние данные после двух APP.')
    return seq


def safe_names(archive, source=False):
    entries = archive.infolist()
    require(0 < len(entries) <= (8192 if source else 32) and
            sum(i.file_size for i in entries) <= (128 if source else 64)*MIB,
            'ZIP: превышено ограничение на число или размер файлов.')
    seen = set()
    for i in entries:
        name = i.filename.removesuffix('/')
        require(i.orig_filename == i.filename and name.casefold() not in seen and
                not re.search(r'[\\:\x00-\x1f\x7f]', i.filename) and
                not {'', '.', '..'}.intersection(name.split('/')) and
                stat.S_IFMT(i.external_attr >> 16) in (0, stat.S_IFDIR if i.is_dir() else stat.S_IFREG)
                and not (i.flag_bits & 1) and i.compress_type in (zipfile.ZIP_STORED, zipfile.ZIP_DEFLATED)
                and (source or ('/' not in i.filename and i.file_size > 0)),
                'ZIP: повтор, ссылка, опасный путь или неподдерживаемая запись.')
        seen.add(name.casefold())
        if source and name not in ('server/brainring-ota/approval-public.pem', 'server/brainring-ota/public-ca.pem'):
            require(not Path(name).name.lower().startswith('.env') and
                    Path(name).suffix.lower() not in {'.zip', '.apk', '.bin', '.brota', '.key',
                                                      '.keystore', '.jks', '.p12', '.pfx', '.pem'},
                    'ZIP исходников содержит лишние установочные файлы или ключи.')
        if not source and name.lower().endswith(('.txt', '.md')):
            require(i.file_size <= 256*1024, 'ZIP: служебный файл слишком велик.')
    return set(archive.namelist())


def checksum_list(files):
    return ''.join(f'{sha(files[n])}  {n}\n' for n in sorted(files)).encode()


def release_files(data):
    with zipfile.ZipFile(io.BytesIO(data)) as archive:
        names = safe_names(archive)
        require(not any(n.lower().endswith('.brota') for n in names),
                'OTA проверяется отдельно, не смешивайте .brota и USB.')
        if names == COMPACT_NAMES:
            apk, sums = 'BrainRing.apk', 'checksums.txt'
        else:
            require('BrainRing.apk' not in names, 'ZIP: неполный или смешанный компактный комплект.')
            apks = [n for n in names if n.lower().endswith('.apk')]
            require(len(apks) == 1 and re.fullmatch(r'BrainRing-[1-9]\d{2,9}\.apk', apks[0]),
                    'Нет единственного релизного APK. LOCAL_KEY и UNSIGNED не подходят для обновления.')
            apk, sums = apks[0], SUMS
        require(sums in names, 'ZIP: нет списка SHA-256.')
        files = {n: archive.read(n) for n in names - {sums}}
        require(sorted(archive.read(sums).splitlines()) == sorted(checksum_list(files).splitlines()),
                'ZIP: SHA-256 отсутствует, повторяется или не совпадает.')
    return files, apk


def check_source(data, commit, tree, code, version, files):
    with zipfile.ZipFile(io.BytesIO(data)) as src:
        names = safe_names(src, source=True)
        require(src.comment == commit.encode(), 'ZIP исходников: другой commit.')
        manifest = tree + '/android/AndroidManifest.xml'
        paired = {'INSTALL-RU.txt': 'docs/development/INSTALL-RELEASE-RU.txt',
                  'RELEASE-NOTES.md': f'docs/development/releases/{code}.md',
                  'README.txt': 'scripts/dist-README.txt'}
        require({'source/CURRENT', manifest, *paired.values()} <= names and
                src.read('source/CURRENT').decode().strip() == tree and
                all(src.read(path) == files[name] for name, path in paired.items()),
                'ZIP: исходники, дерево или инструкции не совпадают с выпуском.')
        xml = src.read(manifest)
        require(len(xml) < 65536 and b'<!DOCTYPE' not in xml.upper(), 'ZIP: неподдерживаемый XML манифеста.')
        node = ET.fromstring(xml)
        ns = '{http://schemas.android.com/apk/res/android}'
        require(node.tag == 'manifest' and node.get('package') == PACKAGE and
                node.get(ns + 'versionCode') == str(code) and node.get(ns + 'versionName') == version,
                'ZIP: applicationId или версия в исходниках не совпадает.')
        require(src.testzip() is None, 'ZIP исходников повреждён.')


def verify_compact_release(data, files, floor):
    # main() has already checked the caller's independent, trusted digest of the
    # original ZIP. The compact kit binds its six files but contains no source or
    # CI report: never claim the stronger provenance of the older developer kits.
    code, version = inspect_apk(files['BrainRing.apk'], floor)
    require(code >= 618, 'Компактный формат не применяется к старым выпускам.')
    if code == 618:
        require(sha(data) == COMPACT_618, 'Неизменяемый выпуск 618: SHA-256 ZIP не совпадает.')
    header = files['INSTALL.txt'].decode('utf-8-sig').splitlines()
    require(header and header[0].strip() == f'BrainRing {version} ({code})',
            'ZIP: версия INSTALL.txt не совпадает с подписанным APK.')
    selected = {f'android/BrainRing-{code}.apk': files['BrainRing.apk']}
    for role in SLOTS:
        app, full = files[f'{role}-app.bin'], files[f'{role}-full.bin']
        check_app(app, role)
        check_full(full, app, role)
        selected[f'usb-only/{role}/BrainRing_{role}_USB_ONLY_APP_0x10000.bin'] = app
    # Display only trusted local instructions in the separately prepared kit.
    selected['README.txt'] = read_file(ROOT / 'scripts/dist-README.txt')
    return selected, (f'Android {version} ({code}), официальный APK. Компактный комплект: '
                      'исходников и отчёта CI в этом ZIP нет; сборка из исходников не проверялась.')


def verify_release(data, floor, derived):
    files, apk = release_files(data)
    if apk == 'BrainRing.apk':
        return verify_compact_release(data, files, floor)
    require({'BUILD-INFO.txt', 'CHECKS.txt'} <= files.keys(), 'ZIP: нет BUILD-INFO или CHECKS.')
    info = files['BUILD-INFO.txt'].decode().splitlines()
    checks = files['CHECKS.txt'].decode().splitlines()
    require(len(checks) == 6 and re.fullmatch(r'BrainRing [0-9a-f]{40}', checks[0]) and checks[1:5] == [
        'host checks: success', 'browser scenarios: success', 'android apk + jvm + ui tests: success',
        'lamp and button firmware: success'], 'CHECKS: нет полного отчёта об успешных проверках.')
    commit = checks[0].split()[1]
    rev = commit[:10]
    require(len(info) >= 4 and info[0].startswith('BrainRing build ' + rev + ' (') and
            re.fullmatch(r'tree: source/[\w./-]+', info[1]) and
            info[3] == 'lamp env: brainring_s3, button env: button_4led_s3',
            'BUILD-INFO: другой commit, дерево или конфигурация платы.')
    version = re.fullmatch(r'versionCode="([1-9]\d{2,9})" versionName="([0-9.]+)"', info[2].strip())
    require(version and apk == f'BrainRing-{version[1]}.apk', 'APK: имя и версия сборки не совпадают.')
    code = int(version[1])
    source = f'BrainRing-source-{rev}.zip'
    expected = {apk, source, 'INSTALL-RU.txt', 'RELEASE-NOTES.md', 'BUILD-INFO.txt', 'CHECKS.txt', 'README.txt'}
    selected = {'android/' + apk: files[apk]}
    for role in SLOTS:
        prefix = f'BrainRing_{role}_{rev}_USB_ONLY_'
        app, full = prefix + 'APP_0x10000.bin', prefix + 'FULL_0x0.bin'
        require({app, full} <= files.keys(), f'Нет пары USB APP/FULL {role} того же commit.')
        check_app(files[app], role)
        check_full(files[full], files[app], role)
        expected.update((app, full))
        selected[f'usb-only/{role}/{app}'] = files[app]
    require(files.keys() == expected, 'ZIP: лишние или недостающие файлы, разные ревизии.')
    check_source(files[source], commit, info[1][6:], code, version[2], files)
    require(inspect_apk(files[apk], floor) == (code, version[2]), 'APK: версия не совпадает с выпуском.')
    readme = read_file(ROOT / 'scripts/dist-README.txt')
    legacy = sha(data) == LEGACY_602
    if legacy:
        require(derived and readme != files['README.txt'],
                'README выпуска 602 содержит ошибочный совет. Не удаляйте приложение. OTA нет. '
                'Запустите актуальный проверяющий скрипт с --prepare и новым именем ZIP.')
    else:
        require(files['README.txt'] == readme, 'README не совпадает с проверенной инструкцией.')
        require(code != 602, 'Неизменяемый выпуск 602: под другим SHA-256 этот ZIP не принимается.')
    selected['README.txt'] = readme
    summary = f'Android {version[2]} ({code}), официальный APK. Commit {commit}.'
    if legacy:
        summary += '\nВ локальном наборе 602 исправлен README. Исходный ZIP не изменён.'
    return selected, summary


def prepared_bytes(files):
    output = {**files, SUMS: checksum_list(files)}
    buf = io.BytesIO()
    with zipfile.ZipFile(buf, 'w') as archive:
        for name in sorted(output):
            # Fixed time, platform and stored bytes make the derived ZIP reproducible.
            entry = zipfile.ZipInfo(name)
            entry.create_system = 3
            archive.writestr(entry, output[name])
    return buf.getvalue()


def write_new(target, data):
    require(target.suffix.lower() == '.zip', 'Для --prepare укажите новый файл .zip.')
    with tempfile.TemporaryDirectory(prefix='.brainring-', dir=target.parent) as tmp:
        staged = Path(tmp) / 'update.zip'
        staged.write_bytes(data)
        require(staged.read_bytes() == data, 'Ошибка повторного чтения нового ZIP.')
        try:
            os.link(staged, target)  # Atomic, refuses existing paths (including symlinks).
        except FileExistsError as error:
            raise Blocked('Выходной файл уже существует. Выберите другое имя.') from error


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('file', type=Path, help='оригинальный .zip, .apk, .bin или отдельный .brota')
    parser.add_argument('--sha256', help='доверенная внешняя сумма входного файла; обязательна для ZIP')
    output = parser.add_mutually_exclusive_group()
    output.add_argument('--prepare', type=Path, help='создать новый ZIP с официальным APK и двумя USB APP')
    output.add_argument('--check-prepared', type=Path, help='сравнить готовый набор с оригинальным ZIP')
    baseline = parser.add_mutually_exclusive_group(required=True)
    baseline.add_argument('--installed-code', type=int, help='versionCode установленного официального APK')
    baseline.add_argument('--installed-apk', type=Path, help='точная копия ранее установленного APK')
    baseline.add_argument('--installed-sequence', type=int, help='максимальный sequence комплекта для OTA')
    baseline.add_argument('--usb-role', choices=SLOTS, help='только диагностика структуры одного BIN')
    parser.add_argument('--published-code', type=int, help='последний опубликованный versionCode перед новым выпуском')
    args = parser.parse_args()
    kind = args.file.suffix.lower()
    require(kind in ('.zip', '.apk', '.brota', '.bin'), 'Нужен файл ZIP, APK, BIN или .brota.')
    derived = bool(args.prepare or args.check_prepared)
    require(not derived or kind == '.zip', 'Подготовка набора применяется только к полному ZIP.')
    data = read_file(args.file)
    if args.sha256 is not None or kind == '.zip':
        require(args.sha256 and sha(data) == args.sha256.lower(), 'Нет доверенной внешней SHA-256 или она не совпадает.')
    if kind == '.bin':
        require(args.usb_role and args.published_code is None, 'USB BIN не является OTA. Для диагностики укажите --usb-role.')
        form = inspect_usb(data, args.usb_role, args.file.stem)
        print(f'Только структура: USB {args.usb_role} {form}, не OTA. Происхождение и совместимость не проверены.')
        if form.startswith('FULL'):
            print('FULL может стереть настройки и привязки. Не используйте для обычного обновления.')
        return
    if kind == '.brota':
        require(args.installed_sequence is not None and args.published_code is None, 'OTA: укажите --installed-sequence.')
        seq = check_ota(data, args.installed_sequence)
        print(f'Подтверждён отдельный OTA sequence {seq}. Это не проверка каталога, доставки или устройств.')
        return
    floor = inspect_apk(read_file(args.installed_apk), 0)[0] if args.installed_apk else args.installed_code
    require(floor is not None and floor >= 528, 'Укажите versionCode установленного официального BrainRing (528+).')
    if args.published_code is not None:
        require(args.published_code >= 528, 'Неизвестный предыдущий versionCode выпуска.')
        floor = max(floor, args.published_code)
    if kind == '.apk':
        code, version = inspect_apk(data, floor)
        print(f'Официальный APK {version} ({code}), versionCode > {floor}. Это не проверка установки или OTA.')
        return
    selected, summary = verify_release(data, floor, derived)
    if derived:
        result = prepared_bytes(selected)
        if args.prepare:
            write_new(args.prepare, result)
        else:
            require(read_file(args.check_prepared) == result, 'Набор не совпадает с проверенным выпуском.')
        print('Проверен локальный ZIP без FULL и OTA. SHA-256:', sha(result))
    print(summary)
    print('USB: APP и FULL для lamp/button проверены в оригинале. OTA: отсутствует. Устройства не проверялись.')


if __name__ == '__main__':
    try:
        main()
    except Blocked as error:
        print(f'СТОП: {error}', file=sys.stderr)
        sys.exit(2)
    except (ImportError, OSError, ValueError, subprocess.SubprocessError, zipfile.BadZipFile,
            ET.ParseError, zlib.error, struct.error, EOFError, RuntimeError) as error:
        print(f'СТОП: не удалось проверить файлы или окружение ({type(error).__name__}).', file=sys.stderr)
        sys.exit(2)
