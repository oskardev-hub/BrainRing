#!/usr/bin/env python3
"""Convert an original Bible Arena game («Покоління 12–18», the game.json that
web/original reads from Misha's game.html folder) into a universal BrainRing
game package (format brainring.arena v1, see docs/arena/GAME-PACKAGE.md).

    python3 original_to_package.py game.json out.json [--id bible-arena]

Media files keep their relative names in `src`; with --media-root DIR the
SHA-256 of every existing file is added, so any device can match the bytes.
This script is the reference mapping; the web importer must produce the same
JSON for the same input (tests/original_package_test.py checks this file).
"""
import argparse, hashlib, json, os, re, sys

# Original cards, in the order and meaning of the original game page.
CARDS = {
    1: dict(id='shield', effect='block', target='others', questions=1),   # Щит віри
    2: dict(id='guard', effect='block', target='chosen', questions=2),    # Свята варта
    3: dict(id='double', effect='multiplier', value=2),                   # Подвійне благословення
    4: dict(id='second', effect='extraAttempt'),                          # Другий шанс
}
NOT_AUCTION = ['buzzer', 'cascade', 'written', 'numeric', 'manual']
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
    if root:
        path = os.path.join(root, src)
        if os.path.isfile(path):
            with open(path, 'rb') as f:
                ref['sha256'] = hashlib.sha256(f.read()).hexdigest()
    return ref


def text(value):
    return '' if value is None else str(value).strip()


def price(value, fallback):
    try:
        return int(value)
    except (TypeError, ValueError):
        return fallback


def convert(game, package_id='bible-arena', root=None):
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
        members = []
        for m in (t.get('members') or [])[:16]:
            person = {'name': text(m.get('name') if isinstance(m, dict) else m)[:96]}
            ref = media('image', m.get('img') if isinstance(m, dict) else None, root)
            if ref:
                person['photo'] = ref
            if person['name'] or 'photo' in person:
                members.append(person)
        if members:
            team['members'] = members
        if text(t.get('pastor')) or t.get('pastorImg'):
            mentor = {'name': text(t.get('pastor'))[:96]}
            ref = media('image', t.get('pastorImg'), root)
            if ref:
                mentor['photo'] = ref
            team['mentor'] = mentor
        teams.append(team)
    if teams:
        out['teams'] = teams[:32]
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
    for i, p in enumerate((game.get('prizes') or [])[:32]):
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
        written = cat.get('written') if cat.get('written') is not None else bool(WRITTEN.search(text(cat.get('name'))))
        if isinstance(clues, list) and len(clues) >= 2:
            item['type'] = 'cascade'
            item['clues'] = [{'text': text(c.get('text') if isinstance(c, dict) else c)} for c in clues[:8]]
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
        rows = rows[:16] or [100]
        block = {'id': bid, 'title': title, 'kind': 'board',
                 'columns': [text(c.get('name'))[:60] or '?' for c in cats], 'rows': rows, 'questions': []}
        if requires:
            block['requires'] = requires
        for col, cat in enumerate(cats):
            for row, q in enumerate((cat.get('qs') or [])[:len(rows)]):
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
            item = {'id': qid('a'), 'type': 'auction', 'price': 0,
                    'auction': {'stake': 'points', 'win': 'bid', 'step': 50}}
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
    out['blocks'] = blocks[:24]
    return out


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument('source')
    ap.add_argument('output')
    ap.add_argument('--id', default='bible-arena')
    ap.add_argument('--media-root')
    args = ap.parse_args()
    with open(args.source, encoding='utf-8-sig') as f:
        game = json.load(f)
    package = convert(game, args.id, args.media_root)
    with open(args.output, 'w', encoding='utf-8') as f:
        json.dump(package, f, ensure_ascii=False, indent=1)
        f.write('\n')
    print(f"{args.output}: {sum(len(b.get('questions', [])) for b in package['blocks'])} questions, "
          f"{len(package['blocks'])} blocks, {len(package.get('teams', []))} teams")


if __name__ == '__main__':
    sys.exit(main())
