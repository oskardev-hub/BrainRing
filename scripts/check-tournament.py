#!/usr/bin/env python3
"""Portable tournament regression gate; hardware acceptance remains separate."""
from pathlib import Path
from concurrent.futures import ThreadPoolExecutor, as_completed
import argparse
import json
import os
import subprocess
import sys
import time

ROOT = Path(__file__).resolve().parents[1]
FW = ROOT / 'source/arena02/firmware/BrainRing'
parser = argparse.ArgumentParser()
parser.add_argument('--group', choices=('all', 'host', 'web', 'radio', 'native', 'browser'), default='all')
parser.add_argument('--jobs', type=int, default=4)
parser.add_argument('--output', type=Path, default=ROOT / 'reports/tournament')
args = parser.parse_args()
args.output = args.output.resolve()
args.output.mkdir(parents=True, exist_ok=True)
checks = []
if args.group in ('all', 'host'):
    for p in sorted((FW / 'tests').glob('*')):
        if p.suffix in ('.cpp', '.py'):
            checks.append((p.stem, p))
if args.group in ('all', 'web'):
    checks.append(('embedded-web-parity', [sys.executable, str(FW / 'tools/operator_web_build.py'), '--check']))
    checks.append(('scenario-embedded-parity', [sys.executable, str(FW / 'tools/arena_web_build.py'), '--check']))
    for name in ('operator_keyboard_test.cjs', 'operator_preflight_test.cjs', 'scenario_client_test.cjs', 'public_sync_test.cjs'):
        checks.append((Path(name).stem, ['node', str(FW / 'tools/lamp-sim' / name)]))
    for name in ('season.test.cjs', 'stage_popup.test.cjs'):
        checks.append((Path(name).stem, ['node', '--test', str(FW / 'tools/lamp-sim' / name)]))
    checks.append(('desktop-protocols', ['node', '--test', str(ROOT / 'source/arena02/desktop/classic-link.test.mjs')]))
    checks.append(('public-adapter', ['bash', str(ROOT / 'scripts/check-web-public.sh')]))
if args.group == 'browser':
    sim = os.environ.get('BR_LAMP_SIM')
    if not sim:
        parser.error('--group browser requires BR_LAMP_SIM; Playwright and a compatible browser must be installed')
    sim = Path(sim).expanduser().resolve()
    if not sim.is_file() or not os.access(sim, os.X_OK):
        parser.error('BR_LAMP_SIM must name an executable built from the current lamp_sim.cpp')
    chrome = os.environ.get('BR_CHROMIUM')
    if chrome and (not Path(chrome).is_file() or not os.access(chrome, os.X_OK)):
        parser.error('BR_CHROMIUM must name an installed executable compatible with this host')
    # Exercise canonical minified bytes, identical to firmware/Android exports.
    sys.path.insert(0, str(FW / 'tools'))
    from operator_web_build import read_page
    from arena_web_build import export as export_scenarios
    pages = args.output / 'browser-pages'
    pages.mkdir(exist_ok=True)
    for name in ('console.html', 'public.html'):
        (pages / name).write_text(read_page(name), encoding='utf-8')
    export_scenarios(str(pages))
    for name in ('operator_keyboard.e2e.cjs', 'operator_media_test.cjs',
                 'operator_confirmation_scope.cjs', 'operator_poll_race.cjs',
                 'operator_setup_options.e2e.cjs', 'classic_flow_e2e.cjs', 'network_e2e.cjs',
                 'operator_533_regressions.cjs', 'scenario_e2e.cjs', 'scenario_board_e2e.cjs'):
        checks.append((Path(name).stem, ['node', str(FW / 'tools/lamp-sim' / name), str(sim), str(pages)]))
    checks.append(('arena_e2e', ['node', str(FW / 'tools/lamp-sim/arena_e2e.cjs'), str(sim), str(pages), str(args.output / 'arena-screens')]))
    checks.append(('original_smoke', ['node', str(FW / 'tools/lamp-sim/original_smoke.cjs'), str(sim), str(FW)]))
    helper = os.environ.get('BR_LOCAL_HELPER')
    if not helper or not Path(helper).is_file() or not os.access(helper, os.X_OK):
        parser.error('--group browser requires BR_LOCAL_HELPER built from current desktop/local sources')
    checks.append(('stage_e2e', ['node', str(FW / 'tools/lamp-sim/stage_e2e.cjs'), str(sim), str(pages), str(Path(helper).resolve()), str(args.output / 'stage-screens')]))
if args.group in ('all', 'radio'):
    checks.append(('full-radio-runtime', [sys.executable, str(ROOT / 'source/arena02/firmware/WirelessCommon/tests/full_radio_runtime_test.py')]))
    checks.append(('wireless-options-runtime', [sys.executable, str(ROOT / 'source/arena02/firmware/WirelessCommon/tests/wireless_options_runtime_test.py')]))
    checks.append(('native-ui-bridge', [sys.executable, str(ROOT / 'tests/native_ui_bridge_test.py')]))
if args.group in ('all', 'native'):
    checks.append(('signed-ota-checkpoint', [sys.executable, str(ROOT / 'tests/run_native.py')]))
    checks.append(('checkpoint-migrations', [sys.executable, str(ROOT / 'tests/managed_checkpoint_migration_test.py')]))
    checks.append(('release-version-policy', [sys.executable, str(ROOT / 'tests/release_version_policy_test.py')]))
    checks.append(('bootstrap-consistency', [sys.executable, str(ROOT / 'tests/bootstrap_consistency_test.py')]))

def run(item):
    name, source = item
    start = time.monotonic()
    log = ''
    try:
        if isinstance(source, Path) and source.suffix == '.cpp':
            binary = args.output / name
            command = [os.environ.get('CXX', 'g++'), '-std=c++17', '-O2', '-I' + str(FW / 'src/runtime'), str(source), '-o', str(binary)]
            if name == 'browser_access_test':
                command.append('-lcrypto')
            build = subprocess.run(command, cwd=ROOT, text=True, capture_output=True, stdin=subprocess.DEVNULL, timeout=180)
            log = build.stdout + build.stderr
            if build.returncode:
                raise RuntimeError('compilation failed')
            command = [str(binary)]
        elif isinstance(source, Path):
            command = [sys.executable, str(source)]
        else:
            command = source
        result = subprocess.run(command, cwd=ROOT, text=True, capture_output=True, stdin=subprocess.DEVNULL, timeout=600)
        log += result.stdout + result.stderr
        passed = result.returncode == 0
        if not passed:
            log += '\nEXIT ' + str(result.returncode)
    except (OSError, RuntimeError, subprocess.TimeoutExpired) as error:
        passed = False
        log += '\n' + str(error)
    (args.output / (name + '.log')).write_text(log)
    return {'test': name, 'status': 'PASS' if passed else 'FAIL', 'seconds': round(time.monotonic() - start, 2)}

results = []
workers = 1 if args.group == 'browser' else max(1, min(args.jobs, 8))
with ThreadPoolExecutor(max_workers=workers) as pool:
    for future in as_completed([pool.submit(run, check) for check in checks]):
        item = future.result()
        results.append(item)
        print(item['status'], item['test'], flush=True)
results.sort(key=lambda r: r['test'])
(args.output / 'results.json').write_text(json.dumps(results, indent=2) + '\n')
failed = [r['test'] for r in results if r['status'] != 'PASS']
print(f'{len(results) - len(failed)}/{len(results)} checks passed. Logs: {args.output}')
if args.group == 'all':
    print('Separate required environment gates: Android SDK/JVM/UI, real browser (--group browser), device builds and physical tournament rehearsal.')
if failed:
    print('Failed:', ', '.join(failed))
    sys.exit(1)
