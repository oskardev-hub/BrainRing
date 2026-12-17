#!/usr/bin/env python3
"""Convert an original Bible Arena game («Покоління 12–18», the game.json that
web/original reads from Misha's game.html folder) into a universal BrainRing
game package (format brainring.arena v1, see docs/arena/GAME-PACKAGE.md).

    python3 original_to_package.py SOURCE OUTPUT [--id bible-arena]

SOURCE is the original game.json, a folder or ZIP that holds one (the game ZIP
of tools/game_package.py), or Misha's own set: the game.html folder, its 7z or
ZIP parts (several SOURCE arguments), read through game_package.py. OUTPUT
ending in .brainring (or .zip) is the file a person loads: game.json plus
every named file under media/; any other OUTPUT gets the bare package JSON.
Media references keep their names; whenever the bytes are at hand (folder,
ZIP or --media-root DIR) the SHA-256 of each file is added, so any device can
match the bytes.
This script is the reference mapping; the web importer must produce the same
JSON for the same input (tests/original_package_test.py checks this file).
"""
import argparse, hashlib, html, json, os, re, shutil, sys, tempfile, zipfile

# Original cards, in the order and meaning of the original game page.
CARDS = {
    1: dict(id='shield', effect='block', target='others', questions=1),   # Щит віри
    2: dict(id='guard', effect='block', target='chosen', questions=2),    # Свята варта
    3: dict(id='double', effect='multiplier', value=2),                   # Подвійне благословення
    4: dict(id='second', effect='extraAttempt'),                          # Другий шанс
}
NOT_AUCTION = ['buzzer', 'cascade', 'written', 'numeric', 'manual']
# Rules profiles as decided in docs/development/RULES-DECISIONS.md (owner's
# 591 work): «original» is Misha's game as played, «tournament» is 588.
PROFILES = ('original', 'tournament', 'classic')
CLUE_PRICE = re.compile(r'^\s*(\d{1,4})\s*[:.)]\s*(.*)$', re.S)
NUMBER = re.compile(r'^\s*-?\d+(?:[.,]\d+)?\s*$')
WRITTEN = re.compile(r'числ|цифр|машин.*час|машин.*врем|порядок подій', re.I)


def media(kind, src, root, alt=None, show=None):
    if not src:
        return None
    ref = {'type': kind, 'src': src}
    if show:
        ref['show'] = show
    if alt:
        ref['alt'] = alt[:200]
    data = root(src) if callable(root) else None
    if root and not callable(root):
        path = os.path.join(root, src)
        if os.path.isfile(path):
            with open(path, 'rb') as f:
                data = f.read()
    if data is not None:
        ref['sha256'] = hashlib.sha256(data).hexdigest()
    return ref


def text(value):
    """Plain text: Misha's game.html writes some questions and answers as HTML
    (<br>, coloured <span>, <ul><li>). Screens show text, never markup."""
    if value is None:
        return ''
    s = str(value)
    if '<' in s or '&' in s:
        s = re.sub(r'(?i)<br\s*/?>|</p\s*>|</div\s*>', '\n', s)
        s = re.sub(r'(?i)<li[^>]*>', '\n• ', s)
        s = re.sub(r'<[^>]*>', '', s)
        s = html.unescape(s)
        s = re.sub(r'[ \t]+\n', '\n', s)
        s = re.sub(r'\n{3,}', '\n\n', s)
    return s.strip()


MENTOR_LABEL = re.compile(r'^\W*(?:пастор|наставник)[^:]*:\s*', re.I)


def price(value, fallback):
    try:
        return int(value)
    except (TypeError, ValueError):
        return fallback


def profile_of(game, chosen=None):
    profile = chosen or ((game.get('rules') or {}).get('profile') if isinstance(game.get('rules'), dict) else None)
    if game.get('bibleArena') is True and not profile:
        profile = 'tournament'
    return profile if profile in PROFILES else 'original'


def bounded(items, maximum, label):
    """Never turn an oversized original into an apparently successful partial import."""
    if len(items) > maximum:
        raise ValueError(f'{label}: {len(items)} (дозволено до {maximum}). Розділіть список і спробуйте ще раз.')
    return items


def convert(game, package_id='bible-arena', root=None, profile=None):
    profile = profile_of(game, profile)
    out = {'format': 'brainring.arena', 'version': 1, 'id': package_id,
           'title': text(game.get('title')) or 'Bible Arena', 'language': 'uk'}
    if text(game.get('subtitle')):
        out['subtitle'] = text(game['subtitle'])
    for key, kind in (('logo', 'image'), ('intro', 'video')):
        ref = media(kind, game.get(key), root)
        if ref:
            out[key] = ref
    # Original rules: 30 s to press, 5 s to answer, a false start blocks the
    # team for this question, a wrong answer costs nothing and others may
    # press again; the host may always correct a score by hand.
    out['rules'] = {'captureSeconds': 30, 'answerSeconds': 5, 'attempts': 1, 'queue': True,
                    'correct': 'price', 'wrong': 'none', 'falseStart': 'block', 'chooser': 'lastCorrect'}
    teams = []
    for t in game.get('teams') or []:
        team = {'name': text(t.get('name'))[:40] or 'Команда'}
        if re.fullmatch(r'#[0-9a-fA-F]{6}', text(t.get('color'))):
            team['color'] = t['color']
        for key, src, kind in (('photo', 'img', 'image'), ('video', 'video', 'video')):
            ref = media(kind, t.get(src), root)
            if ref:
                team[key] = ref
        captain = next((text(m.get('name')) for m in t.get('members') or []
                        if isinstance(m, dict) and m.get('captain')), '')
        if captain:
            team['captain'] = captain[:96]
        members = []
        for m in bounded(t.get('members') or [], 16, f"Учасники команди «{team['name']}»"):
            person = {'name': text(m.get('name') if isinstance(m, dict) else m)[:96]}
            ref = media('image', m.get('img') if isinstance(m, dict) else None, root)
            if ref:
                person['photo'] = ref
            if person['name'] or 'photo' in person:
                members.append(person)
        if members:
            team['members'] = members
        if text(t.get('pastor')) or t.get('pastorImg'):
            mentor = {'name': MENTOR_LABEL.sub('', text(t.get('pastor')))[:96]}  # «👨‍🏫 Пастор-наставник: Ім'я»
            ref = media('image', t.get('pastorImg'), root)
            if ref:
                mentor['photo'] = ref
            team['mentor'] = mentor
        teams.append(team)
    if teams:
        out['teams'] = bounded(teams, 32, 'Команди')
    abilities = [{'id': 'mentor', 'title': 'Допомога наставника', 'effect': 'consult', 'value': 30,
                  'grant': 1, 'limit': 1, 'types': NOT_AUCTION,
                  'description': '30 секунд порадитися з наставником, один раз за гру.'}]
    for card in game.get('cards') or []:
        n = card.get('n')
        if n not in CARDS:
            continue
        ability = dict(CARDS[n])
        ability.update({'title': text(card.get('title')) or ability['id'], 'cost': 300, 'limit': 1,
                        'types': NOT_AUCTION})
        if text(card.get('desc')):
            ability['description'] = text(card['desc'])
        if text(card.get('icon')):
            ability['icon'] = text(card['icon'])
        abilities.append(ability)
    out['abilities'] = abilities
    prizes = []
    for i, p in enumerate(bounded(game.get('prizes') or [], 32, 'Призи')):
        src = p.get('img') if isinstance(p, dict) else p
        prize = {'place': i + 1}
        if isinstance(p, dict) and text(p.get('title')):
            prize['title'] = text(p['title'])
        ref = media('image', src, root)
        if ref:
            prize['image'] = ref
        prizes.append(prize)
    out['final'] = {'title': 'Переможці', 'prizes': prizes}

    regular = [c for c in game.get('cats') or [] if not c.get('auction')]
    auctions = [c for c in game.get('cats') or [] if c.get('auction')]
    blocks, used = [], set()

    def qid(prefix):
        n = len(used)
        while f'{prefix}{n}' in used:
            n += 1
        used.add(f'{prefix}{n}')
        return f'{prefix}{n}'

    def question(cat, q, col, row, rows):
        item = {'id': qid('q'), 'col': col, 'row': row}
        value = price(q.get('pts'), rows[row])
        if value != rows[row]:
            item['price'] = value
        clues = q.get('clues')
        # Original: everything is on the buttons unless the editor marked the
        # category written. 588/tournament also guessed it from the name.
        written = cat.get('written')
        if written is None:
            written = profile != 'original' and bool(WRITTEN.search(text(cat.get('name'))))
        if isinstance(clues, list) and len(clues) >= 2:
            item['type'] = 'cascade'
            item['clues'] = []
            for c in bounded(clues, 8, f"Підказки «{text(cat.get('name'))}», питання {row+1}"):
                clue = {'text': text(c.get('text') if isinstance(c, dict) else c)}
                m = CLUE_PRICE.match(clue['text'])
                if isinstance(c, dict) and isinstance(c.get('price'), int):
                    clue['price'] = c['price']
                elif m:  # «400: підказка» -> the price follows the open clue
                    clue['price'], clue['text'] = int(m.group(1)), m.group(2).strip()
                item['clues'].append(clue)
        elif written and NUMBER.match(text(q.get('a'))):
            item['type'] = 'numeric'
            item['target'] = float(text(q['a']).replace(',', '.'))
        elif written:
            item['type'] = 'written'
        else:
            item['type'] = 'buzzer'
        if text(q.get('q')):
            item['text'] = text(q['q'])
        if text(q.get('a')):
            item['answer'] = text(q['a'])
        if cat.get('mystery'):
            item['label'] = '?'
        if cat.get('hidePts'):
            item['hidePrice'] = True
        ref = media('image', q.get('img'), root, show='question')
        if ref:
            item['media'] = [ref]
        return item

    def board(bid, title, cats, requires):
        rows = []
        for cat in cats:
            for i, q in enumerate(cat.get('qs') or []):
                if i >= len(rows):
                    rows.append(price(q.get('pts'), 100 * (i + 1)))
        rows = bounded(rows, 16, 'Рядки: ' + title) or [100]
        block = {'id': bid, 'title': title, 'kind': 'board',
                 'columns': [text(c.get('name'))[:60] or '?' for c in cats], 'rows': rows, 'questions': []}
        if requires:
            block['requires'] = requires
        for col, cat in enumerate(cats):
            for row, q in enumerate(cat.get('qs') or []):
                block['questions'].append(question(cat, q, col, row, rows))
        return block

    blocks.append({'id': 'intro', 'title': 'Знайомство з командами', 'kind': 'info',
                   'text': out.get('subtitle', out['title'])})
    played = 0
    for page in range(0, len(regular), 5):
        cats = regular[page:page + 5]
        blocks.append(board(f'page{page // 5 + 1}', f'Поле {page // 5 + 1}', cats, played))
        played += len(blocks[-1]['questions'])
    for i, cat in enumerate(auctions):
        qs = []
        for q in cat.get('qs') or []:
            # Original: every team bids 0..score or passes, each bid is
            # judged on its own (+bid / -bid). Tournament: highest bid, step 50.
            rules = ({'stake': 'points', 'win': 'bid', 'judge': 'each', 'step': 1} if profile == 'original'
                     else {'stake': 'points', 'win': 'bid', 'step': 50})
            item = {'id': qid('a'), 'type': 'auction', 'price': 0, 'auction': {**rules, 'blind': True}}
            if text(q.get('q')):
                item['text'] = text(q['q'])
            if text(q.get('a')):
                item['answer'] = text(q['a'])
            ref = media('image', q.get('img'), root, show='question')
            if ref:
                item['media'] = [ref]
            qs.append(item)
        blocks.append({'id': f'auction{i + 1}' if i else 'auction', 'title': text(cat.get('name')) or 'Аукціон',
                       'kind': 'sequence', 'requires': played, 'hidden': True, 'questions': qs})
        played += len(qs)
    out['blocks'] = bounded(blocks, 24, 'Раунди разом зі вступом')
    return out


def source(paths, workdir):
    """(game dict, reader) for a game.json, a folder or ZIP with one, or
    Misha's game.html set. reader(name) returns media bytes or None."""
    path = paths[0]
    if len(paths) == 1 and zipfile.is_zipfile(path):
        z = zipfile.ZipFile(path)
        names = set(z.namelist())
        if 'game.json' in names:
            game = json.loads(z.read('game.json').decode('utf-8-sig'))
            return game, lambda n: z.read(n) if n in names else None
    elif len(paths) == 1 and (os.path.isfile(path) or os.path.isfile(os.path.join(path, 'game.json'))):
        folder = path if os.path.isdir(path) else None
        with open(os.path.join(path, 'game.json') if folder else path, encoding='utf-8-sig') as f:
            return json.load(f), folder
    # Misha's set: game.html + media. game_package.py checks every named file
    # (refuses on a missing one) and prepares playable videos.
    import importlib.util
    spec = importlib.util.spec_from_file_location('game_package', os.path.join(os.path.dirname(os.path.abspath(__file__)), 'game_package.py'))
    gp = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(gp)
    out = os.path.join(workdir, 'game.zip')
    try:
        _, report, _ = gp.build(paths, out, None, True, log=lambda *a: None)
    except gp.Refused as e:
        raise SystemExit(f'refused: {e}')
    for d in report.get('derived', []):
        print('compatible video: %(from)s -> %(to)s' % d)
    for n in report.get('notes', []) + [f'other edition {k}: {d}' for k, v in report.get('editions', {}).items() for d in v]:
        print('note:', n)
    return source([out], workdir)


def refs(node):
    if isinstance(node, dict):
        if isinstance(node.get('src'), str) and node.get('type') in ('image', 'audio', 'video', 'text'):
            yield node
        for v in node.values():
            yield from refs(v)
    elif isinstance(node, list):
        for v in node:
            yield from refs(v)


def write_game_file(package, reader, output):
    """game.json + media/<name>; every reference must resolve to bytes."""
    read = reader if callable(reader) else (
        lambda n: open(os.path.join(reader, n), 'rb').read() if reader and os.path.isfile(os.path.join(reader, n)) else None)
    files, missing = {}, []
    for ref in refs(package):
        # References are relative to the original game.json. Keep the
        # entire source path *under* the archive's media/ directory: a
        # picture and a different media/picture must remain two assets.
        name = ref['src']
        if '..' in name.split('/') or name.startswith('/'):
            raise SystemExit(f'unsafe media name: {name}')
        data = files.get(name)
        if data is None:
            data = read(name)
            if data is None:
                missing.append(name)
                continue
            files[name] = data
        ref['src'] = 'media/' + name
        ref['sha256'] = hashlib.sha256(data).hexdigest()
    if missing:
        raise SystemExit('missing media: ' + ', '.join(sorted(set(missing))))
    stamp = (2026, 1, 1, 0, 0, 0)
    part = output + '.part'
    with zipfile.ZipFile(part, 'w') as z:
        z.writestr(zipfile.ZipInfo('game.json', stamp),
                   json.dumps(package, ensure_ascii=False, indent=1) + '\n', zipfile.ZIP_DEFLATED)
        for name in sorted(files):
            info = zipfile.ZipInfo('media/' + name, stamp)
            info.flag_bits |= 0x800
            z.writestr(info, files[name], zipfile.ZIP_STORED)
    os.replace(part, output)
    return len(files)


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument('source', nargs='+', help="game.json, game.zip, or Misha's game.html folder / 7z / ZIP parts")
    ap.add_argument('output', help='*.brainring for the loadable game file, else bare JSON')
    ap.add_argument('--id', default='bible-arena')
    ap.add_argument('--media-root')
    ap.add_argument('--rules', choices=PROFILES, help='rules profile (default: the one saved in the game, else original)')
    args = ap.parse_args()
    workdir = tempfile.mkdtemp(prefix='brainring-')
    try:
        return run(args, workdir)
    finally:
        shutil.rmtree(workdir, ignore_errors=True)


def run(args, workdir):
    game, reader = source(args.source, workdir)
    if args.media_root:
        reader = args.media_root
    try:
        package = convert(game, args.id, reader, args.rules)
    except ValueError as e:
        raise SystemExit(f'Не вдалося перетворити гру: {e}') from None
    extra = ''
    if args.output.lower().endswith(('.brainring', '.zip')):
        extra = f', {write_game_file(package, reader, args.output)} media files'
    else:
        with open(args.output, 'w', encoding='utf-8') as f:
            json.dump(package, f, ensure_ascii=False, indent=1)
            f.write('\n')
    print(f"{args.output}: {sum(len(b.get('questions', [])) for b in package['blocks'])} questions, "
          f"{len(package['blocks'])} blocks, {len(package.get('teams', []))} teams{extra}")


if __name__ == '__main__':
    sys.exit(main())
