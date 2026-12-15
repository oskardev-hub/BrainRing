#!/usr/bin/env python3
"""The original-game converter keeps producing the committed example package,
and its card/category mapping stays the documented one.
    python3 tests/original_package_test.py [REPO_ROOT]"""
import json, os, subprocess, sys, tempfile
here = os.path.dirname(os.path.abspath(__file__))
root = sys.argv[1] if len(sys.argv) > 1 else os.path.normpath(os.path.join(here, '../../../../../..'))
examples = os.path.join(root, 'docs/arena/examples')
with tempfile.TemporaryDirectory() as tmp:
    out = os.path.join(tmp, 'p.json')
    subprocess.run([sys.executable, '-I', os.path.join(here, '../tools/original_to_package.py'),
                    os.path.join(examples, 'bible-arena.original.json'), out], check=True, stdout=subprocess.DEVNULL)
    got = json.load(open(out, encoding='utf-8'))
want = json.load(open(os.path.join(examples, 'bible-arena.json'), encoding='utf-8'))
assert got == want, 'converter output differs from docs/arena/examples/bible-arena.json'
cards = {a['id']: a for a in got['abilities']}
assert cards['shield']['effect'] == 'block' and cards['shield']['target'] == 'others' and cards['shield']['questions'] == 1
assert cards['guard']['target'] == 'chosen' and cards['guard']['questions'] == 2
assert cards['double']['effect'] == 'multiplier' and 'auction' not in cards['double']['types']
assert cards['mentor']['effect'] == 'consult' and cards['mentor']['limit'] == 1
blocks = {b['id']: b for b in got['blocks']}
assert blocks['page2']['requires'] == 20 and blocks['auction']['requires'] == 36 and blocks['auction']['hidden']
types = [q['type'] for q in blocks['page1']['questions']]
assert types[8:12] == ['cascade'] * 4 and types[12:16] == ['numeric'] * 4
print('PASS original game converter reproduces the Bible Arena example package')
