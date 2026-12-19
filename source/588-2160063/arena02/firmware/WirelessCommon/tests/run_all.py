#!/usr/bin/env python3
"""Run every button/radio check of this source tree and print one summary.

    python3 run_all.py            # everything (about 3-5 minutes)
    python3 run_all.py --quick    # skip the randomized stress run

Needs g++ (C++17), OpenSSL headers (libssl-dev) and Python 3. No hardware,
no PlatformIO. Passing means the logic is right on a PC model; it is not a
substitute for testing real buttons and a real lamp.

signed_button_runtime_test.py is not run here: it checks a signed release
(manifest.bin + button.bin) and is used by the release tooling.
"""
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path
import os
import subprocess
import sys
import tempfile
import time

HERE = Path(__file__).resolve().parent
COMMON = HERE.parent
RUNTIME = COMMON.parent / 'BrainRing/src/runtime'

CPP = sorted(p for p in HERE.glob('*_test.cpp'))
PY = ['current_receiver_test.py', 'scenario_roster_runtime_test.py', 'full_radio_runtime_test.py', 'effect_profile_handoff_test.py', 'wireless_options_runtime_test.py', 'roster_publication_test.py',
      'rebind_lamp_test.py', 'ordered_input_test.py', 'team_store_test.py', 'wifi_update_test.py']
STRESS = ['radio_stress_test.py']


def run_cpp(path, out):
    exe = out / path.stem
    build = subprocess.run(['g++', '-std=c++17', '-O1', '-w', '-I' + str(COMMON), '-I' + str(RUNTIME),
                            '-I' + str(HERE / 'direct_fakes'), str(path), '-o', str(exe), '-lcrypto'],
                           capture_output=True, text=True)
    if build.returncode:
        return build.stdout + build.stderr
    run = subprocess.run([str(exe)], capture_output=True, text=True, timeout=300)
    return None if run.returncode == 0 else run.stdout + run.stderr


def run_py(name, out):
    run = subprocess.run([sys.executable, str(HERE / name)], capture_output=True, text=True, timeout=1200)
    return None if run.returncode == 0 else (run.stdout + run.stderr)[-4000:]


def main():
    quick = '--quick' in sys.argv
    jobs = [(p.name, run_cpp, p) for p in CPP] + [(n, run_py, n) for n in PY + ([] if quick else STRESS)]
    failed = []
    started = time.monotonic()
    with tempfile.TemporaryDirectory() as d, ThreadPoolExecutor(max_workers=os.cpu_count() or 2) as pool:
        out = Path(d)
        futures = [(name, pool.submit(fn, arg, out)) for name, fn, arg in jobs]
        for name, future in futures:
            try:
                error = future.result()
            except Exception as exc:  # timeout or crash of the runner itself
                error = repr(exc)
            print(('PASS ' if error is None else 'FAIL ') + name, flush=True)
            if error is not None:
                failed.append((name, error))
    for name, error in failed:
        print('\n===== ' + name + '\n' + error.strip())
    print('\n%d of %d radio checks passed in %.0f s' % (len(jobs) - len(failed), len(jobs), time.monotonic() - started))
    return 1 if failed else 0


if __name__ == '__main__':
    sys.exit(main())
