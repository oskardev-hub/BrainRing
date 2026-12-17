#!/usr/bin/env python3
"""The original-game converter keeps producing the committed example package,
its card/category mapping stays the documented one, and the whole road from
Misha's game folder to a loadable .brainring file works:
  synthetic game.html set -> tools/game_package.py -> game.zip
  -> tools/original_to_package.py -> Game.brainring -> lamp engine plays it.
Rules follow docs/development/RULES-DECISIONS.md (the owner's 591 work).
    python3 tests/original_package_test.py [REPO_ROOT]"""
import hashlib, json, os, shutil, subprocess, sys, tempfile, zipfile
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

tools = os.path.join(here, '../tools')
run = lambda *a: subprocess.run([sys.executable, '-I', *a], check=True, capture_output=True, text=True)

def check_media_identity():
    """Matching SHA alone cannot detect two source paths mapped to one output."""
    import importlib.util
    from pathlib import Path
    spec = importlib.util.spec_from_file_location('game_package', os.path.join(tools, 'game_package.py'))
    gp = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(gp)
    # Exercise normal name selection even on CI without FFmpeg. Fake only
    # the codec step, so every file's source remains directly identifiable.
    gp.probe = lambda path: {'streams': [{'codec_type': 'video', 'codec_name': 'h264'}]}
    gp.derive = lambda src, dst, video, audio: shutil.copyfile(src, dst)
    with tempfile.TemporaryDirectory() as tmp:
        folder = Path(tmp) / 'original'
        (folder / 'media').mkdir(parents=True)
        videos = ['clip.mov', 'clip.mkv', 'clip.mp4', 'clip.br.mp4']
        images = ['picture.png', 'media/picture.png', 'Captain.PNG', 'Prize.PNG']
        for name in videos + images:
            (folder / name).write_bytes(name.encode())
        original = {'title': 'Game', 'logo': images[0], 'intro': 'CLIP.MOV',
                    'teams': [{'name': str(i), 'video': v} for i, v in enumerate(videos)],
                    'cats': [{'name': 'Photo', 'qs': [{'q': 'Who?', 'img': images[1]}]}]}
        def pack():
            (folder / 'game.json').write_text(json.dumps(original), encoding='utf-8')
            _, report, _ = gp.build([folder], Path(tmp) / 'game.zip', log=lambda *a: None)
            out = Path(tmp) / 'show.brainring'
            run(os.path.join(tools, 'original_to_package.py'), str(Path(tmp) / 'game.zip'), str(out))
            return out, report
        out, report = pack()
        with zipfile.ZipFile(out) as archive:
            g = json.loads(archive.read('game.json'))
            refs = [t['video'] for t in g['teams']] + [g['logo'], g['blocks'][1]['questions'][0]['media'][0]]
            assert [archive.read(r['src']).decode() for r in refs] == videos + images[:2]
            assert g['intro'] == refs[0] and len(report['derived']) == 2
            assert len(set(r['src'].lower() for r in refs)) == len(refs)
            for ref in refs:
                assert hashlib.sha256(archive.read(ref['src'])).hexdigest() == ref['sha256']
        original['teams'][0]['members'] = ['Other', {'name': 'Captain', 'img': 'captain.png'}]
        original['prizes'] = [{'title': 'Cup', 'img': 'prize.png'}]
        out, _ = pack()
        with zipfile.ZipFile(out) as archive:
            g = json.loads(archive.read('game.json'))
            portrait = g['teams'][0]['members'][1]['photo']
            prize = g['final']['prizes'][0]['image']
            assert archive.read(portrait['src']) == b'Captain.PNG'
            assert archive.read(prize['src']) == b'Prize.PNG'
        for name in videos + images:
            assert (folder / name).read_bytes() == name.encode()
    print('PASS independent team clips, nested question image, member and prize references, same-source reuse')


check_media_identity()

with tempfile.TemporaryDirectory() as tmp:
    j = lambda *p: os.path.join(tmp, *p)
    run(os.path.join(here, 'fixtures/make_synthetic_original.py'), j('set'), '--zip', j('set.zip'))
    run(os.path.join(tools, 'game_package.py'), j('set.zip'), '-o', j('game.zip'), '--no-transcode')
    for profile in ('original', 'tournament'):
        out = j(f'{profile}.brainring')
        run(os.path.join(tools, 'original_to_package.py'), j('game.zip'), out, '--rules', profile)
        with zipfile.ZipFile(out) as z:
            names = z.namelist()
            game = json.loads(z.read('game.json'))
            refs = []
            def walk(node):
                if isinstance(node, dict):
                    if node.get('type') in ('image', 'video', 'audio') and 'src' in node:
                        refs.append(node)
                    for v in node.values(): walk(v)
                elif isinstance(node, list):
                    for v in node: walk(v)
            walk(game)
            # Every reference points into media/ and carries the bytes' hash.
            assert refs and all(r['src'].startswith('media/') and r['src'] in names and
                                hashlib.sha256(z.read(r['src'])).hexdigest() == r['sha256'] for r in refs)
            assert len([n for n in names if n.startswith('media/')]) == 28, 'all 28 media of the set (prizes included)'
            with open(j(f'{profile}.json'), 'wb') as f: f.write(z.read('game.json'))
        qs = [q for b in game['blocks'] for q in b.get('questions', [])]
        cols = {b['id']: b.get('columns') for b in game['blocks']}
        assert len(qs) == 40 and len(game['teams']) == 4
        team = game['teams'][0]
        assert team['captain'] == 'Учасник 11' and team['mentor']['name'] == 'Наставник 1'
        texts = [q.get('text', '') + q.get('answer', '') for q in qs]
        assert not any('<' in t for t in texts), 'no HTML markup reaches the screens'
        who = qs[0]
        assert who['type'] == 'cascade' and [c['price'] for c in who['clues']] == [400, 300, 200, 100]
        assert who['label'] == '?' and who['hidePrice'] and not who['clues'][0]['text'].startswith('400')
        auction = [q for q in qs if q['type'] == 'auction']
        assert len(auction) == 4
        types = {q['type'] for q in qs}
        if profile == 'original':
            # Buttons only; the auction judges each bid, any whole number, pass allowed.
            assert types == {'buzzer', 'cascade', 'auction'}, types
            assert all(q['auction'] == {'stake': 'points', 'win': 'bid', 'blind': True, 'judge': 'each', 'step': 1}
                       for q in auction)
        else:
            # 588 tournament: «ЧИСЛА»/«МАШИНА ЧАСУ» written by name, highest bid in steps of 50.
            assert 'written' in types and all(q['auction'] == {'stake': 'points', 'win': 'bid', 'blind': True, 'step': 50}
                                              for q in auction)
    # A missing picture is refused, never silently dropped.
    shutil.rmtree(j('set')); os.remove(j('set.zip'))
    run(os.path.join(here, 'fixtures/make_synthetic_original.py'), j('set'))
    os.remove(j('set', 'k200.jpg'))
    bad = subprocess.run([sys.executable, '-I', os.path.join(tools, 'original_to_package.py'), j('set'), j('x.brainring')],
                         capture_output=True, text=True)
    assert bad.returncode != 0 and 'k200.jpg' in bad.stderr and not os.path.exists(j('x.brainring')), bad.stderr
    # The lamp engine loads both converted games and plays them to the winners.
    cxx = shutil.which('g++')
    if cxx:
        fw = os.path.normpath(os.path.join(here, '..'))
        exe = j('show')
        subprocess.run([cxx, '-std=c++17', '-O1', '-I' + fw + '/src/runtime', '-I' + fw + '/src', '-I' + fw + '/src/arena',
                        '-I' + fw + '/tests', os.path.join(here, 'scenario_show_test.cpp'), '-o', exe, '-lcrypto'], check=True)
        played = subprocess.run([exe, root, j('original.json'), j('tournament.json')], check=True, capture_output=True, text=True)
        assert played.stdout.count('PASS') == 3, played.stdout
print('PASS game.html set -> game.zip -> .brainring: 28 media with hashes, plain text, captain/mentor, '
      'clue prices, original rules (buttons, per-bid auction) vs tournament, missing file refused, lamp plays both')
