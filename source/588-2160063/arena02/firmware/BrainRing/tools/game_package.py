#!/usr/bin/env python3
"""Turn an original «Покоління 12–18» game (7z, ZIP, several ZIP parts or a
folder) into one verified game ZIP that the BrainRing console imports:
game.json + the media it names + manifest.json with SHA-256 of every file.

    python3 game_package.py INPUT [INPUT ...] -o game.zip [--rules original|tournament|classic]

Runs locally. Nothing is uploaded anywhere. game.html is read as data (the
same object literals and markup the console's own importer reads); its
scripts are never executed. Videos the Android WebView and browsers cannot be
expected to play (HEVC, non-MP4 containers) get a derived H.264/AAC MP4 next
to the original reference (aspect ratio kept, long side at most 1920); the
original files are never changed. Needs ffmpeg/ffprobe for that step; 7z input
needs either the py7zr package or a `7z` program.

Exit code 0 only when every file the game names is in the package and the
written ZIP re-reads with matching checksums.
"""
import argparse, hashlib, html.parser, json, os, re, shutil, stat, subprocess, sys, tempfile, unicodedata, zipfile
from pathlib import Path, PurePosixPath

TOOL = 'brainring-game-package 1'
MAX_FILE, MAX_TOTAL = 512 << 20, 2048 << 20
PALETTE = ['#ffd23f', '#00b4d8', '#ff4d6d', '#f39c12', '#52b788', '#a855ff', '#ff7ab6', '#9fb3c8']
RULES = ('original', 'tournament', 'classic')
VIDEO = re.compile(r'\.(mp4|m4v|mov|webm|mkv|avi)$', re.I)


class Refused(Exception):
    pass


# ------------------------------------------------------------ safe extraction
def _safe_name(name):
    p = PurePosixPath(name.replace('\\', '/'))
    if p.is_absolute() or '..' in p.parts or not str(p).strip('/'):
        raise Refused('Небезпечний шлях в архіві: %s' % name)
    return str(p)


def extract(inputs, dest):
    """Every input lands in one folder; a name seen twice is refused."""
    total = 0
    seen = {}
    def put(rel, read, size):
        nonlocal total
        rel = _safe_name(rel)
        if size > MAX_FILE: raise Refused('Завеликий файл: %s' % rel)
        total += size
        if total > MAX_TOTAL: raise Refused('Набір завеликий')
        key = unicodedata.normalize('NFC', rel).lower()
        if key in seen: raise Refused('Файл трапляється двічі: %s / %s' % (seen[key], rel))
        seen[key] = rel
        out = dest / rel
        out.parent.mkdir(parents=True, exist_ok=True)
        with open(out, 'wb') as f: f.write(read())
    for src in inputs:
        src = Path(src)
        if src.is_dir():
            for f in sorted(src.rglob('*')):
                if f.is_symlink(): raise Refused('Посилання не підтримуються: %s' % f)
                if f.is_file(): put(f.relative_to(src.parent).as_posix(), f.read_bytes, f.stat().st_size)
        elif zipfile.is_zipfile(src):
            with zipfile.ZipFile(src) as z:
                for i in z.infolist():
                    if i.is_dir(): continue
                    if stat.S_ISLNK(i.external_attr >> 16): raise Refused('Посилання в архіві: %s' % i.filename)
                    put(i.filename, lambda i=i: z.read(i), i.file_size)
        elif src.suffix.lower() == '.7z':
            _extract_7z(src, put)
        else:
            raise Refused('Невідомий формат: %s (потрібні .7z, .zip або папка)' % src.name)


def _extract_7z(src, put):
    try:
        import py7zr
    except ImportError:
        py7zr = None
    if py7zr:
        with py7zr.SevenZipFile(src) as z:
            infos = z.list()
            for i in infos:
                _safe_name(i.filename)
                if i.is_symlink: raise Refused('Посилання в архіві: %s' % i.filename)
                if (i.uncompressed or 0) > MAX_FILE: raise Refused('Завеликий файл: %s' % i.filename)
            if sum(i.uncompressed or 0 for i in infos) > MAX_TOTAL: raise Refused('Набір завеликий')
            with tempfile.TemporaryDirectory() as t:
                z.extractall(path=t)
                _put_tree(Path(t), put)
        return
    exe = shutil.which('7z') or shutil.which('7za') or shutil.which('7zz')
    if not exe: raise Refused('Для .7z встановіть 7-Zip або: python3 -m pip install py7zr')
    with tempfile.TemporaryDirectory() as t:
        listing = subprocess.run([exe, 'l', '-slt', str(src)], capture_output=True, text=True, check=True).stdout
        if re.search(r'^Attributes = .*\sl[rwx-]{9}', listing, re.M) or 'Symbolic Link' in listing:
            raise Refused('Посилання в архіві')
        subprocess.run([exe, 'x', '-y', '-o' + t, str(src)], capture_output=True, check=True)
        _put_tree(Path(t), put)


def _put_tree(root, put):
    for f in sorted(root.rglob('*')):
        if f.is_symlink(): raise Refused('Посилання в архіві: %s' % f.name)
        if f.is_file(): put(f.relative_to(root).as_posix(), f.read_bytes, f.stat().st_size)


# ------------------------------------------------------- reading game.html
def parse_literal(s, i):
    """Port of parseLiteral() in web/original/app.js: JS object literals, no eval."""
    n = len(s)
    def ws():
        nonlocal i
        while True:
            while i < n and s[i].isspace(): i += 1
            if s.startswith('//', i):
                while i < n and s[i] != '\n': i += 1
            elif s.startswith('/*', i):
                end = s.find('*/', i + 2)
                if end < 0: raise Refused('Незакритий коментар у game.html')
                i = end + 2
            else:
                return
    def string():
        nonlocal i
        q = s[i]; i += 1; out = []
        while s[i] != q:
            if s[i] == '\\':
                i += 1; c = s[i]
                if c == 'n': out.append('\n')
                elif c == 't': out.append('\t')
                elif c == 'u': out.append(chr(int(s[i + 1:i + 5], 16))); i += 4
                else: out.append(c)
                i += 1
            else:
                out.append(s[i]); i += 1
            if i >= n: raise Refused('Незакритий рядок у game.html')
        i += 1
        return ''.join(out)
    def value(depth=0):
        nonlocal i
        if depth > 64: raise Refused('Занадто вкладені дані у game.html')
        ws(); c = s[i]
        if c == '[':
            i += 1; a = []; ws()
            while s[i] != ']':
                a.append(value(depth + 1)); ws()
                if s[i] == ',': i += 1; ws()
            i += 1; return a
        if c == '{':
            i += 1; o = {}; ws()
            while s[i] != '}':
                if s[i] in '"\'': k = string()
                else:
                    m = re.match(r'[\w$]+', s[i:])
                    if not m: raise Refused('Ключ у game.html, позиція %d' % i)
                    k = m.group(0); i += len(k)
                ws()
                if s[i] != ':': raise Refused('Очікувано «:» у game.html, позиція %d' % i)
                i += 1; o[k] = value(depth + 1); ws()
                if s[i] == ',': i += 1; ws()
            i += 1; return o
        if c in '"\'`': return string()
        m = re.match(r'-?\d+(\.\d+)?|true|false|null', s[i:])
        if not m: raise Refused('Значення у game.html, позиція %d' % i)
        i += len(m.group(0)); return json.loads(m.group(0))
    return value()


def literal(src, name):
    m = re.search(r'(?:const|let|var)\s+' + name + r'\s*=\s*', src)
    return parse_literal(src, m.end()) if m else None


class Node:
    def __init__(self, tag, attrs, parent):
        self.tag, self.attrs, self.parent, self.children = tag, dict(attrs), parent, []
    def iter(self):
        for c in self.children:
            if isinstance(c, Node):
                yield c; yield from c.iter()
    def find(self, pred):
        return next((e for e in self.iter() if pred(e)), None)
    def classes(self):
        return (self.attrs.get('class') or '').split()
    def text(self, br=True):
        out = []
        for c in self.children:
            if isinstance(c, str): out.append(c)
            elif c.tag == 'br' and br: out.append('\n')
            else: out.append(c.text(br))
        return ''.join(out)


class Tree(html.parser.HTMLParser):
    VOID = {'area', 'base', 'br', 'col', 'embed', 'hr', 'img', 'input', 'link', 'meta', 'source', 'track', 'wbr'}
    def __init__(self):
        super().__init__(convert_charrefs=True)
        self.root = Node('#root', [], None); self.cur = self.root; self.skip = 0
    def handle_starttag(self, tag, attrs):
        if tag in ('script', 'style'): self.skip += 1; return
        if self.skip: return
        e = Node(tag, attrs, self.cur); self.cur.children.append(e)
        if tag not in self.VOID: self.cur = e
    def handle_startendtag(self, tag, attrs):
        if self.skip or tag in ('script', 'style'): return
        self.cur.children.append(Node(tag, attrs, self.cur))
    def handle_endtag(self, tag):
        if tag in ('script', 'style'): self.skip = max(0, self.skip - 1); return
        if self.skip: return
        e = self.cur
        while e is not self.root and e.tag != tag: e = e.parent
        if e is not self.root: self.cur = e.parent
    def handle_data(self, data):
        if not self.skip: self.cur.children.append(data)


def strip(text):
    return re.sub(r'[ \t]+', ' ', text).strip()


def read_title(html_text):
    m = re.search(r'<title[^>]*>(.*?)</title>', html_text, re.S | re.I)
    t = Tree(); t.feed(m.group(1) if m else ''); return strip(t.root.text())


def import_html(html_text, files):
    """Same result as importGame() in web/original/app.js (checked by tests)."""
    data = literal(html_text, 'gameData')
    if not isinstance(data, list) or not data: raise Refused('У game.html не знайдено питань')
    names = literal(html_text, 'teamNames') or {}
    cards = literal(html_text, 'arenaCardsInfo') or {}
    pastors = literal(html_text, 'pastorImages') or {}
    videos = literal(html_text, 'teamVideos') or {}
    tree = Tree(); tree.feed(html_text); dom = tree.root
    by_id = lambda i: dom.find(lambda e: e.attrs.get('id') == i)
    title = re.split(r'\s+[-–|]\s+', read_title(html_text) or 'Bible Arena')
    count = max(2, len(names) or 4)
    teams = []
    for t in range(1, count + 1):
        card = by_id('card-team-%d' % t)
        img = card and card.find(lambda e: e.tag == 'img')
        roster = card and card.find(lambda e: 'team-roster' in e.classes())
        pastor = roster and roster.find(lambda e: 'pastor-name' in e.classes())
        members = []
        for li in (e for e in roster.iter() if e.tag == 'li') if roster else []:
            text = strip(li.text())
            members.append({'name': re.sub(r'\s*\(Капітан\)', '', text, flags=re.I),
                            'captain': 'captain' in li.classes() or bool(re.search('капітан', li.text(False), re.I))})
        teams.append({'name': str(names.get(str(t)) or 'Команда %d' % t), 'color': PALETTE[(t - 1) % len(PALETTE)],
                      'img': img.attrs.get('src', '') if img else '', 'members': members,
                      'pastor': strip(pastor.text()) if pastor else '', 'video': videos.get(str(t), ''),
                      'pastorImg': pastors.get(str(t), '')})
    player = by_id('intro-player')
    src = player and (player.find(lambda e: e.tag == 'source' and e.attrs.get('src')) or (player if player.attrs.get('src') else None))
    modal = by_id('prize-modal')
    prizes = []
    if modal:
        for e in modal.iter():
            if e.tag == 'img' and ('prize-img-sharp' in e.classes() or (e.attrs.get('id') or '').startswith('p-img')):
                p = e.attrs.get('src')
                if p and p not in prizes: prizes.append(p)
    full = re.compile('кадр|biblegram|мастершеф', re.I)
    logo = next((k for k in files if re.fullmatch(r'logo\.(jpe?g|png|webp)', k, re.I)), '')
    return {
        'title': title[0] or 'Bible Arena', 'subtitle': ' '.join(title[1:]),
        'logo': logo, 'intro': src.attrs.get('src', '') if src else '', 'prizes': prizes, 'rules': None,
        'cards': [{'n': int(k), 'icon': v.get('icon'), 'title': v.get('title'), 'desc': v.get('desc')}
                  for k, v in sorted(cards.items(), key=lambda kv: int(kv[0]))],
        'teams': teams,
        'cats': [{'name': c['category'], 'auction': bool(c.get('isAuction')), 'mystery': bool(c.get('isQuestionMarks')),
                  'hidePts': bool(c.get('hidePoints')), 'clues': bool(c.get('isProgressive')), 'bigImg': bool(full.search(c['category'])),
                  'qs': [{'pts': q.get('points'), 'q': q.get('q') or '', 'a': q.get('a') or '', 'img': q.get('img') or '',
                          'clues': q.get('clues') or None} for q in c['questions']]} for c in data],
    }


def media_refs(g):
    names = [g.get('logo'), g.get('intro')]
    for t in g['teams']:
        names += [t.get('img'), t.get('video'), t.get('pastorImg')]
        names.extend(m.get('img') for m in t.get('members') or [] if isinstance(m, dict))
    for c in g['cats']:
        names += [q.get('img') for q in c['qs']]
    names += [p.get('img') if isinstance(p, dict) else p for p in g.get('prizes', [])]
    out = []
    for n in names:
        if isinstance(n, str) and n and n not in out: out.append(n)
    return out


def replace_ref(g, old, new):
    if g.get('logo') == old: g['logo'] = new
    if g.get('intro') == old: g['intro'] = new
    for t in g['teams']:
        for k in ('img', 'video', 'pastorImg'):
            if t.get(k) == old: t[k] = new
        for member in t.get('members') or []:
            if isinstance(member, dict) and member.get('img') == old: member['img'] = new
    for c in g['cats']:
        for q in c['qs']:
            if q.get('img') == old: q['img'] = new
    for i, prize in enumerate(g.get('prizes') or []):
        if prize == old: g['prizes'][i] = new
        elif isinstance(prize, dict) and prize.get('img') == old: prize['img'] = new


# ------------------------------------------------------------------- media
def probe(path):
    if not shutil.which('ffprobe'): return None  # no ffmpeg: videos go in unchanged, with a note
    out = subprocess.run(['ffprobe', '-v', 'error', '-show_entries', 'stream=codec_type,codec_name,width,height',
                          '-show_entries', 'format=format_name', '-of', 'json', str(path)], capture_output=True, text=True)
    if out.returncode: return None
    return json.loads(out.stdout)


def playable(info, name):
    streams = info.get('streams', [])
    video = next((s for s in streams if s.get('codec_type') == 'video'), None)
    audio = [s for s in streams if s.get('codec_type') == 'audio']
    ok_video = video and video.get('codec_name') in ('h264',) and name.lower().endswith(('.mp4', '.m4v'))
    ok_audio = all(a.get('codec_name') in ('aac', 'mp3') for a in audio)
    return bool(ok_video and ok_audio), video, audio


def derive(src, dst, video, audio):
    """H.264/AAC MP4; copies streams when only the container is unusual."""
    copy = video and video.get('codec_name') == 'h264' and all(a.get('codec_name') in ('aac', 'mp3') for a in audio)
    cmd = ['ffmpeg', '-v', 'error', '-y', '-i', str(src), '-map', '0:v:0', '-map', '0:a?']
    if copy:
        cmd += ['-c', 'copy']
    else:
        long_side = max(video.get('width') or 0, video.get('height') or 0)
        scale = ["-vf", "scale='if(gte(iw,ih),min(1920,iw),-2)':'if(gte(iw,ih),-2,min(1920,ih))'"] if long_side > 1920 else []
        cmd += scale + ['-c:v', 'libx264', '-preset', 'medium', '-crf', '21', '-pix_fmt', 'yuv420p', '-profile:v', 'high',
                        '-c:a', 'aac', '-b:a', '160k']
    subprocess.run(cmd + ['-movflags', '+faststart', str(dst)], check=True)


def compare_editions(main, other):
    """What differs between two editions of the same game (names, questions, answers)."""
    out = []
    if [t['name'] for t in main['teams']] != [t['name'] for t in other['teams']]:
        out.append('назви команд відрізняються')
    for n, (a, b) in enumerate(zip(main['teams'], other['teams']), 1):
        ma, mb = [m['name'] for m in a['members']], [m['name'] for m in b['members']]
        gone, new = [m for m in ma if m not in mb], [m for m in mb if m not in ma]
        if gone or new:
            out.append('команда %d: у грі %s, в іншій редакції %s' % (n, ', '.join(gone) or '—', ', '.join(new) or '—'))
        dup = sorted({m for m in ma if ma.count(m) > 1})
        if dup: out.append('команда %d: ім\'я двічі — %s' % (n, ', '.join(dup)))
    if len(main['cats']) != len(other['cats']):
        out.append('категорій: %d і %d' % (len(main['cats']), len(other['cats'])))
    for a, b in zip(main['cats'], other['cats']):
        if a['name'] != b['name']: out.append('категорія «%s» ↔ «%s»' % (a['name'], b['name']))
        flat = lambda v: re.sub(r'\s+', ' ', re.sub(r'<[^>]*>', ' ', v or '')).strip()
        qs = sum(1 for x, y in zip(a['qs'], b['qs']) if flat(x['q']) != flat(y['q']))
        an = sum(1 for x, y in zip(a['qs'], b['qs']) if flat(x['a']) != flat(y['a']))
        fmt = sum(1 for x, y in zip(a['qs'], b['qs']) if (x['q'], x['a']) != (y['q'], y['a'])) - max(qs, an)
        if qs or an: out.append('«%s»: інший текст питань %d, відповідей %d' % (a['name'], qs, an))
        elif fmt > 0: out.append('«%s»: різниться лише оформлення (%d)' % (a['name'], fmt))
    return out


# ------------------------------------------------------------------ package
def sha256(path):
    h = hashlib.sha256()
    with open(path, 'rb') as f:
        for chunk in iter(lambda: f.read(1 << 20), b''): h.update(chunk)
    return h.hexdigest()


def build(inputs, output, rules=None, transcode=True, log=print):
    with tempfile.TemporaryDirectory(prefix='br-game-') as tmp:
        tmp = Path(tmp); raw = tmp / 'in'; raw.mkdir()
        extract(inputs, raw)
        files = sorted(p.relative_to(raw).as_posix() for p in raw.rglob('*') if p.is_file())
        files = [f for f in files if not re.search(r'(^|/)(__MACOSX/|\.DS_Store$|Thumbs\.db$)', f)]
        games = [f for f in files if re.search(r'(^|/)game\.(json|html)$', f, re.I)]
        jsons = [f for f in games if f.lower().endswith('.json')]
        htmls = [f for f in games if f.lower().endswith('.html')]
        if len(jsons) > 1 or (not jsons and len(htmls) > 1):
            raise Refused('Знайдено кілька файлів гри: %s. Залиште один.' % ', '.join(games))
        if not games: raise Refused('Немає game.html або game.json')
        main = jsons[0] if jsons else htmls[0]
        root = main.rsplit('/', 1)[0] + '/' if '/' in main else ''
        local = {f[len(root):]: raw / f for f in files if f.startswith(root)}
        lower = {}
        for k in local: lower.setdefault(k.lower(), []).append(k)
        if main.lower().endswith('.json'):
            game = json.loads((raw / main).read_text(encoding='utf-8'))
        else:
            game = import_html((raw / main).read_text(encoding='utf-8'), list(local))
        if rules:
            if rules not in RULES: raise Refused('Невідомі правила: %s' % rules)
            game['rules'] = {'profile': rules, 'v': 1}
        report = {'source': main, 'missing': [], 'ambiguous': [], 'derived': [], 'unused': [], 'notes': [], 'editions': {}}
        if main.lower().endswith('.html'):
            for k in sorted(local):
                if k == main[len(root):] or '/' in k or not re.search(r'\.html?$', k, re.I): continue
                text = local[k].read_text(encoding='utf-8', errors='replace')
                if not re.search(r'(?:const|let|var)\s+gameData\s*=', text): continue
                try:
                    report['editions'][k] = compare_editions(game, import_html(text, list(local))) or ['збігається']
                except (Refused, IndexError, KeyError, ValueError) as e:
                    report['editions'][k] = ['не прочитано: %s' % e]
        chosen = {}
        for ref in media_refs(game):
            if ref in local: chosen[ref] = ref; continue
            cands = lower.get(ref.lower(), [])
            if len(cands) == 1: chosen[ref] = cands[0]; report['notes'].append('%s → %s (інший регістр)' % (ref, cands[0]))
            elif len(cands) > 1: report['ambiguous'].append(ref)
            else: report['missing'].append(ref)
        # Reserve *all* original names and every derived name. Two inputs
        # like clip.mov and clip.mkv must never overwrite one another, even
        # if clip.mp4 and the usual fallback clip.br.mp4 already exist.
        reserved = set(lower)
        converted, out_files = {}, {}
        work = tmp / 'out'; work.mkdir()
        for ref, name in chosen.items():
            if name in converted:
                replace_ref(game, ref, converted[name])
                continue
            if transcode and VIDEO.search(name):
                info = probe(local[name])
                if info is None: report['notes'].append('Не вдалося прочитати відео %s' % name)
                else:
                    ok, video, audio = playable(info, name)
                    if not audio: report['notes'].append('%s: у файлі немає звукової доріжки' % name)
                    if not ok and video:
                        stem = name.rsplit('.', 1)[0]
                        target = stem + '.h264.mp4' if name.lower().endswith('.mp4') else stem + '.mp4'
                        if target.lower() in reserved:
                            target = stem + '.br.mp4'
                            i = 2
                            while target.lower() in reserved:
                                target = f'{stem}.br-{i}.mp4'
                                i += 1
                        reserved.add(target.lower())
                        converted[name] = target
                        dst = work / target; dst.parent.mkdir(parents=True, exist_ok=True)
                        log('Готую сумісне відео: %s → %s' % (name, target))
                        derive(local[name], dst, video, audio)
                        report['derived'].append({'from': name, 'to': target, 'codec': video.get('codec_name'),
                                                  'size': '%sx%s' % (video.get('width'), video.get('height'))})
                        replace_ref(game, ref, target)
                        out_files[target] = dst; continue
            if ref != name: replace_ref(game, ref, name)
            out_files[name] = local[name]
        used = set(chosen.values()) | {main[len(root):]}
        report['unused'] = sorted(k for k in local if k not in used)
        if report['missing'] or report['ambiguous']:
            raise Refused('Бракує файлів: %s%s' % (', '.join(report['missing']) or '—',
                          '; неоднозначні: ' + ', '.join(report['ambiguous']) if report['ambiguous'] else ''))
        game_json = json.dumps(game, ensure_ascii=False, indent=1).encode('utf-8')
        manifest = {'tool': TOOL, 'game': 'game.json', 'rules': (game.get('rules') or {}).get('profile'),
                    'files': {n: {'sha256': sha256(p), 'bytes': p.stat().st_size} for n, p in sorted(out_files.items())},
                    'game_sha256': hashlib.sha256(game_json).hexdigest(),
                    'derived': report['derived']}
        output = Path(output); output.parent.mkdir(parents=True, exist_ok=True)
        part = output.with_suffix(output.suffix + '.part')
        with zipfile.ZipFile(part, 'w') as z:
            z.writestr(zipfile.ZipInfo('game.json', (2026, 1, 1, 0, 0, 0)), game_json, zipfile.ZIP_DEFLATED)
            for n, p in sorted(out_files.items()):
                info = zipfile.ZipInfo(n, (2026, 1, 1, 0, 0, 0)); info.flag_bits |= 0x800
                with open(p, 'rb') as f: z.writestr(info, f.read(), zipfile.ZIP_STORED)
            z.writestr(zipfile.ZipInfo('manifest.json', (2026, 1, 1, 0, 0, 0)),
                       json.dumps(manifest, ensure_ascii=False, indent=1), zipfile.ZIP_DEFLATED)
        verify(part)
        os.replace(part, output)
        return game, report, manifest


def verify(path):
    with zipfile.ZipFile(path) as z:
        if z.testzip() is not None: raise Refused('Записаний архів пошкоджено')
        manifest = json.loads(z.read('manifest.json'))
        game = json.loads(z.read('game.json'))
        if hashlib.sha256(z.read('game.json')).hexdigest() != manifest['game_sha256']: raise Refused('game.json не збігається')
        names = set(z.namelist())
        for n, meta in manifest['files'].items():
            if hashlib.sha256(z.read(n)).hexdigest() != meta['sha256']: raise Refused('Контрольна сума не збігається: %s' % n)
        lost = [r for r in media_refs(game) if r not in names]
        if lost: raise Refused('У пакеті бракує: %s' % ', '.join(lost))
    return manifest


def main(argv=None):
    ap = argparse.ArgumentParser(description=__doc__.split('\n\n')[0])
    ap.add_argument('inputs', nargs='+', help='.7z, .zip (усі частини) або папка гри')
    ap.add_argument('-o', '--output', required=True)
    ap.add_argument('--rules', choices=RULES, help='зберегти підтверджені правила в пакеті')
    ap.add_argument('--no-transcode', action='store_true', help='не готувати сумісні відео')
    ap.add_argument('--report', help='записати звіт JSON')
    a = ap.parse_args(argv)
    try:
        game, report, manifest = build(a.inputs, a.output, a.rules, not a.no_transcode)
    except Refused as e:
        print('ВІДМОВА: %s' % e, file=sys.stderr); return 2
    refs = media_refs(game)
    print('Готово: %s' % a.output)
    print('  гра: %s · %d категорій · %d питань · %d команди · правила: %s' % (
        game['title'], len(game['cats']), sum(len(c['qs']) for c in game['cats']), len(game['teams']),
        (game.get('rules') or {}).get('profile') or 'оберуть під час підготовки'))
    print('  файлів у пакеті: %d (посилань гри: %d)' % (len(manifest['files']), len(refs)))
    for d in report['derived']: print('  сумісне відео: %(from)s (%(codec)s %(size)s) → %(to)s' % d)
    for n in report['notes']: print('  примітка: %s' % n)
    for k, diffs in report['editions'].items():
        print('  інша редакція %s (не використано):' % k)
        for d in diffs: print('    · %s' % d)
    if report['unused']: print('  не увійшли (гра їх не використовує): %s' % ', '.join(report['unused']))
    if a.report:
        Path(a.report).write_text(json.dumps({'report': report, 'manifest': manifest}, ensure_ascii=False, indent=1), encoding='utf-8')
    return 0


if __name__ == '__main__':
    sys.exit(main())
