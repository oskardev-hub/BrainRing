#!/usr/bin/env python3
"""BrainRing regression gate for the shipped source tree (see scripts/brtree.py).

Groups (default: everything that needs no Android SDK and no browser):
  lamp     native C++/Python tests of the lamp firmware (firmware/BrainRing/tests)
  web      embedded web pages: generation, determinism, Node unit tests
  radio    buttons and radio (firmware/WirelessCommon/tests/run_all.py)
  shared   signed OTA, checkpoint migrations, native radio bridge (tests/ in the repo root)
  browser  lamp simulator + Chromium end-to-end scenarios (needs Playwright)
  android  Android JVM model tests (needs an APK build: android/build/arena/gen/R.java)
  android-ui  Robolectric UI tests, default selection, SDK 35 (needs the APK build and
           BR_TEST_DEPS); judged per test method against known-failing.txt

Known failures live in scripts/known-failing.txt. They still run: a failure there is
reported as XFAIL and does not break the gate; if one starts passing the gate fails
(XPASS) so the line gets removed. Anything else that fails breaks the gate.

Passing here means the code behaves in host tests and simulators. It is not a test on
real lamps, buttons or phones.
"""
from concurrent.futures import ThreadPoolExecutor, as_completed
from pathlib import Path
import argparse
import json
import os
import shutil
import subprocess
import sys
import tempfile
import time

sys.path.insert(0, str(Path(__file__).resolve().parent))
from brtree import ROOT, TREE, FW, COMMON, BUTTONS, ANDROID  # noqa: E402

GROUPS = ('lamp', 'web', 'radio', 'shared', 'browser', 'android', 'android-ui')
DEFAULT = ('lamp', 'web', 'radio', 'shared')

parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
parser.add_argument('groups', nargs='*', help='groups to run (default: %s; "all" = every group)' % ' '.join(DEFAULT))
parser.add_argument('--jobs', type=int, default=os.cpu_count() or 2)
parser.add_argument('--port-base', type=int, default=18900,
                    help='simulator port base; use a different range for another concurrent run')
parser.add_argument('--shard', default='1/1', metavar='K/N',
                    help='run every N-th check starting with K: lets independent parts run at the same time '
                         '(give each its own --port-base and --output)')
parser.add_argument('--output', type=Path, default=ROOT / 'reports/checks')
parser.add_argument('--list', action='store_true', help='print the checks and exit')
args = parser.parse_args()
groups = DEFAULT if not args.groups else GROUPS if args.groups == ['all'] else tuple(args.groups)
unknown = set(groups) - set(GROUPS)
if unknown:
    parser.error('unknown group: ' + ', '.join(sorted(unknown)))
out = args.output.resolve()
if not args.list:
    # Preserve unrelated files when --output names an existing directory.
    out.mkdir(parents=True, exist_ok=True)
bins = Path(tempfile.mkdtemp(prefix='brainring-checks-'))


def known_failing():
    known = {}
    for line in (ROOT / 'scripts/known-failing.txt').read_text(encoding='utf-8').splitlines():
        line = line.split('#', 1)[0].strip()
        if line:
            name, owner, reason = (part.strip() for part in line.split('|', 2))
            known[name] = (owner, reason)
    return known


def py(path, *extra):
    return [sys.executable, str(path), *map(str, extra)]


def node(path, *extra):
    return ['node', str(path), *map(str, extra)]


checks = []  # (group, name, kind, payload, serial)

if 'lamp' in groups:
    for p in sorted((FW / 'tests').glob('*.cpp')):
        checks.append(('lamp', p.stem, 'cpp', p, False))
    for p in sorted((FW / 'tests').glob('*.py')):
        checks.append(('lamp', p.stem, 'cmd', py(p), False))

if 'web' in groups:
    # Generation itself is done once before the checks (see prepare_web); here only parity.
    checks.append(('web', 'operator-pages-up-to-date', 'cmd', py(FW / 'tools/operator_web_build.py', '--check'), False))
    checks.append(('web', 'arena-assets-up-to-date', 'cmd', py(FW / 'tools/arena_web_build.py', '--check'), False))
    sim = FW / 'tools/lamp-sim'
    for name in ('operator_keyboard_test.cjs', 'operator_preflight_test.cjs', 'scenario_client_test.cjs', 'public_sync_test.cjs',
                 'original_import_test.cjs', 'auction_entry_render_test.cjs'):
        checks.append(('web', Path(name).stem, 'cmd', node(sim / name), False))
    checks.append(('web', 'stage_popup.test', 'cmd', ['node', '--test', str(sim / 'stage_popup.test.cjs')], False))
    checks.append(('web', 'package_integrity', 'cmd', node(ROOT / 'scripts/journey/package_integrity.cjs', FW), False))

if 'radio' in groups:
    runner = COMMON / 'tests/run_all.py'
    if runner.is_file():
        checks.append(('radio', 'radio-suite', 'cmd', py(runner), False))
    else:
        print('NOTE radio: %s is not in this tree yet; radio group skipped' % runner.relative_to(ROOT))

if 'shared' in groups:
    for test in ('diagnostic_replay_test', 'catalog_local_test', 'release_full_bundle_test', 'verify_update_test', 'build_dist_test', 'local_output_test',
                 'android_build_identity_test'):
        checks.append(('shared', test, 'cmd', py(ROOT / 'tests' / (test + '.py')), False))
    checks.append(('shared', 'signed-ota-checkpoint', 'cmd', py(ROOT / 'tests/run_native.py'), False))
    checks.append(('shared', 'release-gate', 'cmd', py(ROOT / 'tests/release_gate_test.py'), False))
    checks.append(('shared', 'latest-assets', 'cmd', py(ROOT / 'tests/latest_assets_test.py'), False))
    if (COMMON / 'tests').is_dir():  # both reuse the radio test fixtures
        checks.append(('shared', 'checkpoint-migrations', 'cmd', py(ROOT / 'tests/managed_checkpoint_migration_test.py'), False))
        checks.append(('shared', 'native-ui-bridge', 'cmd', py(ROOT / 'tests/native_ui_bridge_test.py'), False))
    else:
        print('NOTE shared: checkpoint-migrations and native-ui-bridge need firmware/WirelessCommon/tests; skipped')

if 'browser' in groups:
    sim = FW / 'tools/lamp-sim'
    simulator = bins / 'lamp-sim'
    operator = FW / 'web/operator'
    for name in ('classic_flow_e2e.cjs', 'operator_533_regressions.cjs', 'operator_confirmation_scope.cjs',
                 'operator_poll_race.cjs', 'operator_media_test.cjs', 'network_e2e.cjs'):
        checks.append(('browser', Path(name).stem, 'cmd', node(sim / name, simulator, operator), True))
    # The one web app (web/arena): laptop console, hall screen, editor.
    for name in ('web_shelf_e2e.cjs', 'web_relay_e2e.cjs', 'web_quick_e2e.cjs', 'web_bible_e2e.cjs', 'web_editor_e2e.cjs', 'web_team_video_e2e.cjs', 'web_buttons_e2e.cjs',
                 'web_ai_game_e2e.cjs', 'web_each_auction_e2e.cjs', 'web_live_e2e.cjs', 'web_director_e2e.cjs', 'web_show_e2e.cjs', 'web_resume_e2e.cjs',
                 'web_handoff_focus_e2e.cjs', 'web_team_settings_e2e.cjs', 'scenario_board_e2e.cjs', 'scenario_e2e.cjs'):
        checks.append(('browser', Path(name).stem, 'cmd', node(sim / name, simulator, FW, out / 'screens' / Path(name).stem), True))
    checks.append(('browser', 'ai_kit_test', 'cmd', node(sim / 'ai_kit_test.cjs', FW, out / 'screens/ai_kit_test'), False))
    checks.append(('browser', 'web_final_interrupt_e2e', 'cmd', node(sim / 'web_final_interrupt_e2e.cjs', simulator, FW), True))
    checks.append(('browser', 'web_closed_final_e2e', 'cmd', node(sim / 'web_closed_final_e2e.cjs', simulator,
                                                                 FW, out / 'screens/web_closed_final_e2e'), True))
    checks.append(('browser', 'web_sealed_auction_e2e', 'cmd', node(sim / 'web_sealed_auction_e2e.cjs', simulator,
                                                                    FW, out / 'screens/web_sealed_auction_e2e'), True))
    # The lamp's real login (request -> phone approves -> claim, BrowserAccess.h) end to end,
    # and the main games again under that login instead of the 4-digit code (audit: both modes).
    checks.append(('browser', 'web_login_e2e', 'cmd', node(sim / 'web_login_e2e.cjs', simulator, FW, out / 'screens/web_login_e2e'), True))
    checks.append(('browser', 'web_timer_correction_e2e', 'cmd', node(sim / 'web_timer_correction_e2e.cjs', simulator,
                                                                      FW, out / 'screens/web_timer_correction_e2e'), True))
    # Long game: pult + hall + phone, lamp restart mid-question, no lost or doubled points, latency.
    checks.append(('browser', 'web_long_run', 'cmd', node(sim / 'web_long_run.cjs', simulator, FW, 60), True))
    checks.append(('browser', 'verdict_recovery', 'cmd', node(ROOT / 'tests/verdict_recovery.cjs', simulator, FW), True))
    checks.append(('browser', 'source_recovery', 'cmd', node(ROOT / 'scripts/journey/source_recovery.cjs', simulator,
                                                            FW, out / 'screens/source_recovery'), True))
    checks.append(('browser', 'host_hall_recovery', 'cmd', node(ROOT / 'scripts/journey/host_hall_recovery.cjs', simulator,
                                                               FW, out / 'screens/host_hall_recovery'), True))
    # Synthetic only. The private original_live.cjs replay is always opt-in.
    for name in ('board_handoff', 'show_media', 'projector_intro', 'projector_cue', 'projector_frames',
                 'approval_storage', 'numeric_scoring', 'written_verdict', 'entry_drafts', 'editor_roundtrip'):
        checks.append(('browser', name, 'cmd', node(ROOT / ('scripts/journey/' + name + '.cjs'),
                                                    simulator, FW, out / 'screens' / name), True))
    for name in ('web_quick_e2e.cjs', 'web_bible_e2e.cjs'):
        checks.append(('browser', Path(name).stem + '@phone-login', 'cmd',
                       ['env', 'BR_WEB_LOGIN=browser', *node(sim / name, simulator, FW)], True))
    checks.append(('browser', 'usb_owner_page', 'cmd', node(sim / 'usb_owner_page.test.cjs', ANDROID / 'assets/owner.html'), True))

if 'android' in groups:
    checks.append(('android', 'android-jvm-model', 'cmd', ['bash', str(ANDROID / 'run-jvm-model-tests.sh')], False))

if 'android-ui' in groups:
    checks.append(('android-ui', 'robolectric', 'junit', [sys.executable, str(ANDROID / 'run-ui-checks.py'), '--sdks', '35'], False))

try:
    shard, shards = map(int, args.shard.split('/'))
except ValueError:
    shard = shards = 0
if not 1 <= shard <= shards:
    parser.error('--shard must be K/N with 1 <= K <= N')
checks = checks[shard - 1::shards]

if args.list:
    for group, name, *_ in checks:
        print(group, name)
    raise SystemExit(0)


def prepare_web():
    """Generate the embedded pages from web/ sources: the firmware and the APK both consume them."""
    for tool in ('operator_web_build.py', 'arena_web_build.py'):
        subprocess.run([sys.executable, str(FW / 'tools' / tool)], cwd=FW, check=True,
                       stdout=subprocess.DEVNULL)


def prepare_browser():
    subprocess.run([os.environ.get('CXX', 'g++'), '-std=c++17', '-O1', '-I' + str(FW / 'src/runtime'),
                    str(FW / 'tools/lamp-sim/lamp_sim.cpp'), '-lcrypto', '-o', str(bins / 'lamp-sim')], check=True)


# A browser test may consume a second port for its retry.
if 'browser' in groups and not 1024 <= args.port_base <= 65535 - 2 * sum(c[4] for c in checks):
    parser.error('--port-base leaves no room for all browser scenarios and retries')
port = [args.port_base]


def junit_results(group, log, start, process_ok):
    """One result per failed JUnit method, plus one for the methods that passed."""
    import re
    seconds = round(time.monotonic() - start, 1)
    total = re.search(r'Tests run: (\d+),\s+Failures: (\d+)', log) or re.search(r'OK \((\d+) tests?\)', log)
    if not total:
        return [{'group': group, 'test': 'robolectric', 'passed': False, 'seconds': seconds, 'log': log}]
    failed = sorted(set('%s.%s' % (m[2], m[1]) for m in re.finditer(
        r'^\d+\) (\w+)\(com\.quizbuzzer\.kolyademo\.(\w+)\)', log, re.M)))
    ran = int(total[1])
    # A crashed runner or an unparsed failure must never count as a green run.
    reported = int(total[2]) if total.lastindex == 2 else 0
    if not ran or reported != len(failed) or process_ok != (reported == 0):
        return [dict(group=group, test='robolectric-runner', passed=False, seconds=seconds, log=log)]
    def reason(name):
        cls, method = name.split('.')
        found = re.search(r'^\d+\) %s\(com\.quizbuzzer\.kolyademo\.%s\)\n((?:.*\n){1,14})' % (method, cls), log, re.M)
        return found[0] if found else log  # the assertion itself, not the tail of a long run
    results = [{'group': group, 'test': name, 'passed': False, 'seconds': 0, 'log': reason(name)} for name in failed]
    # Known failures that no longer fail show up as passes (XPASS) when their class ran.
    manifest = ANDROID / 'build/ui-checks-manifest.json'
    classes = set(json.loads(manifest.read_text())['classes']) if manifest.is_file() else set()
    for key in known:
        g, _, name = key.partition('/')
        if g == group and name not in failed and name.split('.')[0] in classes:
            results.append({'group': group, 'test': name, 'passed': True, 'seconds': 0, 'log': ''})
    results.append({'group': group, 'test': 'robolectric (%d of %d methods)' % (ran - len(failed), ran),
                    'passed': True, 'seconds': seconds, 'log': log})
    return results



def run(check):
    group, name, kind, payload, serial = check
    start = time.monotonic()
    log = ''
    env = dict(os.environ)
    if not any('UTF-8' in env.get(k, '').upper() for k in ('LC_ALL', 'LC_CTYPE', 'LANG')):
        env['LC_ALL'] = 'C.UTF-8'  # Chromium drops Cyrillic download names under a POSIX locale
    try:
        if kind == 'cpp':
            binary = bins / name
            compile_ = [os.environ.get('CXX', 'g++'), '-std=gnu++17', '-O1', '-w',
                        '-I' + str(FW / 'src/runtime'), '-I' + str(FW / 'src'), '-I' + str(FW / 'src/arena'),
                        '-I' + str(COMMON), '-I' + str(BUTTONS / 'src'), '-I' + str(FW / 'tests'),
                        str(payload), '-o', str(binary), '-lcrypto', '-lpthread']
            build = subprocess.run(compile_, cwd=FW, text=True, capture_output=True, timeout=300)
            log = build.stdout + build.stderr
            if build.returncode:
                raise RuntimeError('compilation failed')
            command = [str(binary)] + ([str(ROOT)] if name == 'scenario_package_store_test' else [])
            cwd = FW
        elif kind == 'junit':
            command, cwd = payload, ANDROID
            env.setdefault('BR_RESOURCE_APK', str(ANDROID / 'build/arena/base.apk'))
        else:
            command, cwd = payload, FW
        if serial:
            port[0] += 1
            env['BR_OG_TEST_PORT'] = env['BR_SIM_PORT'] = str(port[0])
        result = subprocess.run(command, cwd=cwd, env=env, text=True, capture_output=True,
                                stdin=subprocess.DEVNULL, timeout=900)
        log += result.stdout + result.stderr
        passed = result.returncode == 0
        if not passed:
            log += '\nEXIT %d' % result.returncode
    except (OSError, RuntimeError, subprocess.TimeoutExpired) as error:
        passed = False
        log += '\n' + str(error)
    (out / (group + '.' + name + '.log')).write_text(log, encoding='utf-8')
    if kind == 'junit':
        return junit_results(group, log, start, passed)
    return {'group': group, 'test': name, 'passed': passed, 'seconds': round(time.monotonic() - start, 1), 'log': log}


if any(g in groups for g in ('web', 'browser', 'lamp')):
    prepare_web()
if 'browser' in groups:
    prepare_browser()

known = known_failing()
results = []
parallel = [c for c in checks if not c[4]]
serial = [c for c in checks if c[4]]
with ThreadPoolExecutor(max_workers=max(1, min(args.jobs, 8))) as pool:
    futures = [pool.submit(run, c) for c in parallel]
    for future in as_completed(futures):
        result = future.result()
        results.extend(result if isinstance(result, list) else [result])
for c in serial:
    result = run(c)
    if not result['passed']:
        # Browser scenarios run against real timers; one retry separates a flaky race
        # from a real failure. A pass on retry is reported as FLAKY, never as PASS.
        retry = run(c)
        combined = result['log'] + '\n--- retry ---\n' + retry['log']
        # run() writes the per-test file for each attempt. Keep both reasons
        # for later diagnosis even when the second attempt passes.
        (out / (result['group'] + '.' + result['test'] + '.log')).write_text(combined, encoding='utf-8')
        if retry['passed']:
            retry['flaky'] = True
            result = retry
        result['log'] = combined
    results.append(result)

broken = []
for r in sorted(results, key=lambda r: (r['group'], r['test'])):
    key = r['group'] + '/' + r['test']
    if key in known:
        r['status'] = 'XPASS' if r['passed'] else 'XFAIL'
    else:
        r['status'] = ('FLAKY' if r.get('flaky') else 'PASS') if r['passed'] else 'FAIL'
    if r['status'] in ('FAIL', 'XPASS'):
        broken.append(key)
    note = ''
    if r['status'] == 'XFAIL':
        note = '  (known: %s, owner %s)' % (known[key][1], known[key][0])
    elif r['status'] == 'FLAKY':
        note = '  (failed once, passed on retry: a timing race to fix)'
    elif r['status'] == 'XPASS':
        note = '  (now passes: remove it from scripts/known-failing.txt)'
    print('%-5s %s%s' % (r['status'], key, note), flush=True)
    if r['status'] == 'FAIL':
        tail = [l for l in r['log'].strip().splitlines() if l.strip()][-12:]
        print('      ' + '\n      '.join(tail))

summary = {s: sum(1 for r in results if r['status'] == s) for s in ('PASS', 'FLAKY', 'FAIL', 'XFAIL', 'XPASS')}
(out / 'results.json').write_text(json.dumps(
    {'tree': str(TREE.relative_to(ROOT)), 'groups': list(groups), 'summary': summary,
     'results': [{k: v for k, v in r.items() if k != 'log'} for r in results]},
    indent=2, ensure_ascii=False) + '\n', encoding='utf-8')
shutil.rmtree(bins, ignore_errors=True)
print('\n%d passed, %d flaky, %d failed, %d known failures, %d unexpectedly passed. Tree: %s. Logs: %s' % (
    summary['PASS'], summary['FLAKY'], summary['FAIL'], summary['XFAIL'], summary['XPASS'], TREE.relative_to(ROOT), out))
print('Host tests and simulators only: not a test on real lamps, buttons or phones.')
if broken:
    print('Broken:', ', '.join(broken))
    sys.exit(1)
