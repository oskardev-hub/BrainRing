#!/usr/bin/env python3
"""Audit 588->593 risk 3: a Latest release must need every required check.

Reads .github/workflows/ci.yml and simulates the release job's `if` for every
combination of job results. Publishing is allowed only when host checks,
browser scenarios, Android (APK + JVM + UI tests), firmware and the bundle all
succeeded; any failure, skip or cancellation blocks it. Also checks that the
Android test dependencies are cached and fetched with bounded retries.
"""
import itertools
import re
import sys
from pathlib import Path

import yaml

ROOT = Path(__file__).resolve().parents[1]
flow = yaml.safe_load((ROOT / '.github/workflows/ci.yml').read_text(encoding='utf-8'))
jobs = flow['jobs']
release = jobs['release']
required = ['checks', 'browser', 'android', 'firmware', 'bundle']
assert set(required) <= set(release['needs']), release['needs']
condition = release['if'].strip()
assert condition.startswith('${{') and condition.endswith('}}')
expr = condition[3:-2]


def evaluate(results, publish=True, event='workflow_dispatch', ref='refs/heads/main'):
    py = expr
    py = py.replace('!cancelled()', 'True').replace('&&', ' and ').replace('||', ' or ')
    py = re.sub(r"needs\.(\w+)\.result", lambda m: repr(results[m[1]]), py)
    py = py.replace('github.event_name', repr(event)).replace('inputs.publish', repr(publish)).replace('github.ref', repr(ref))
    py = py.replace('!=', ' != ').replace('==', ' == ')
    return eval(py, {'__builtins__': {}}, {})  # noqa: S307 - our own workflow expression


states = ['success', 'failure', 'skipped', 'cancelled']
allowed = 0
for combo in itertools.product(states, repeat=len(required)):
    results = dict(zip(required, combo))
    ok = evaluate(results)
    want = all(r == 'success' for r in combo)
    assert ok == want, (results, ok)
    allowed += ok
assert allowed == 1
all_ok = dict.fromkeys(required, 'success')
assert not evaluate(all_ok, publish=False), 'publish input is required'
assert not evaluate(all_ok, event='push'), 'only a manual run publishes'
assert not evaluate(all_ok, ref='refs/heads/claude/x'), 'only main publishes'

android = jobs['android']['steps']
text = yaml.safe_dump(android, allow_unicode=True)
assert '~/.m2/repository' in text, 'Maven cache'
assert 'for attempt in 1 2 3 4' in text and '--retry 5' in text, 'bounded retries'
names = [s.get('name', '') for s in android]
deps = next(i for i, n in enumerate(names) if n.startswith('Test dependencies'))
assert any('JVM model tests' in n for n in names[deps:]) and any('Robolectric' in n for n in names[deps:])
print('PASS release gate: %d result combinations, only all-success publishes; manual main run only; Maven cache and bounded retries'
      % len(states) ** len(required))
