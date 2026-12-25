#!/usr/bin/env python3
"""Перевіряє гру і збирає ZIP: python3 zibraty.py gra [назва.zip] [--prosto]
--prosto: людина сама просила коротку або просту гру, якість не перевіряти."""
import json, re, shutil, subprocess, sys, zipfile
from pathlib import Path

ASSET = r'''["'`]((?:[\w-]+/)+[\w.-]+\.(?:png|jpe?g|webp|gif|svg|mp3|wav|ogg|m4a|mp4|webm|json|woff2?|ttf))["'`]'''

# Усе, що справді є в BR і Scena. Вигадана назва зламала б гру вже в залі.
KNOWN = {'BR': 'teams season newYear still team ready on buttons timer right wrong score active host keys save finish file',
         'BR.buttons': 'open close', 'BR.timer': 'start stop add'}
SCENA = 'show teams lot turn press hide flash sound confetti countdown wheel onpick onteam theme photos replay stop music'
EVENTS = 'press falseStart closed time action pause resume score key tap season'.split()

def names(code, files, bad):
    known = {k: v.split() for k, v in KNOWN.items()}
    scena = files.get('scena.js') and files['scena.js'].read_text('utf-8', 'ignore')
    if scena: known['Scena'] = SCENA.split() + [x for x in set(re.findall(r'(?<![\w.$])Scena\.(\w+)', code)) if re.search(r'(?<![\w.])' + x + r'\s*[(:,]', scena)]
    for owner, have in known.items():
        for x in sorted(set(re.findall(r'(?<![\w.$])' + re.escape(owner) + r'\??\.(\w+)', code)) - set(have)):
            bad.append(f'{owner}.{x} не існує. Є: ' + ', '.join(have if owner != 'Scena' else SCENA.split()))
    heard = set(re.findall(r'''BR\.on\(\s*["'`](\w+)''', code))
    for x in sorted(heard - set(EVENTS)): bad.append(f'події «{x}» не існує. Є: ' + ', '.join(EVENTS))
    if 'BR.on(' in code and not re.search(r'''BR\.on\(\s*[^"'`\s]''', code):
        if 'BR.buttons.open' in code and 'press' not in heard: bad.append('кнопки відкриваються, але немає BR.on(\'press\'): гра не побачить, хто натиснув')
        if 'BR.host' in code and 'action' not in heard: bad.append('немає BR.on(\'action\'): кнопки ведучого нічого не роблять')
        if re.search(r'BR\.buttons\.open\([^)]*seconds', code) and 'closed' not in heard: bad.append('немає BR.on(\'closed\'): якщо ніхто не натисне, гра зависне')
        if 'BR.timer.start' in code and 'time' not in heard: bad.append('немає BR.on(\'time\'): відлік скінчиться, а гра не помітить')

def ready(files, code=''):
    """Назви готових заготовок: світи, ефекти, картки, рухи."""
    p = files.get('zahotovky.js'); text = p.read_text('utf-8', 'ignore') if p else ''
    have = {}
    for k in ('worlds', 'fx'):  # у наборі файл стиснуто: список може зватись a, а назовні йде worlds:a
        names = {k, *re.findall(r'\b' + k + r'\s*:\s*([\w$]+)', text)}
        lists = [set(re.findall(r"""([\w$]+)\s*:\s*['"`][^'"`]*\|""", x)) for n in names for x in re.findall(r'(?<![\w$])' + re.escape(n) + r'\s*=\s*\{(.*?)\}', text, re.S)]
        have[k] = max(lists, key=len, default=set()) | set(re.findall(r'Zahotovky\.' + k + r'\.(\w+)\s*=', code))
    have['kartky'] = set('sklo papir neon ekran zoloto kamin derevo metal lid komiks doshka'.split()); have['rukh'] = set('zoom slide flip drop swing blur rise'.split())
    return have

def check(root):
    bad, warn = [], []
    files = {p.relative_to(root).as_posix(): p for p in sorted(root.rglob('*')) if p.is_file()
             and not any(x.startswith('.') or x == '__pycache__' for x in p.relative_to(root).parts)}
    # Готовий дизайн один на всі ігри: якщо сторінка його бере, а файлів немає, додаємо з gra/.
    pages = ''.join(p.read_text('utf-8', 'ignore') for n, p in files.items() if n.endswith('.html'))
    kit = Path(__file__).resolve().parent
    for name, *places in (('scena.css', 'gra/scena.css'), ('scena.js', 'gra/scena.js'), ('zahotovky.js', 'gra/zahotovky.js'), ('pravyla.js', 'gra/pravyla.js'), ('sezon.js', 'gra/sezon.js', '../arena/scenery.js')):
        shared = next((kit / x for x in places if (kit / x).is_file()), None)
        if name in pages and name not in files and shared: files[name] = shared
    if 'game.json' not in files: return files, {}, ['немає game.json'], warn
    try: meta = json.loads(files['game.json'].read_text('utf-8-sig'))
    except ValueError as e: return files, {}, [f'game.json не читається: {e}'], warn
    if not isinstance(meta, dict) or meta.get('format') != 'brainring.html' or meta.get('version') != 1:
        return files, {}, ['game.json: потрібні "format": "brainring.html" і "version": 1'], warn
    if not re.fullmatch(r'[a-z0-9-]{1,40}', str(meta.get('id', ''))): bad.append('game.json: id лише з a-z, 0-9 та дефіса')
    if not meta.get('title'): bad.append('game.json: немає title')
    teams = meta.get('teams')
    if not isinstance(teams, list) or not 1 <= len(teams) <= 32: bad.append('game.json: потрібно від 1 до 32 команд')
    else:
        for i, t in enumerate(teams, 1):
            if not isinstance(t, dict) or not t.get('name') or len(str(t['name'])) > 40: bad.append(f'game.json: назва команди {i} від 1 до 40 символів')
            elif not re.fullmatch(r'#[0-9a-fA-F]{6}', str(t.get('color', ''))): bad.append(f'game.json: колір команди {i} має бути #rrggbb')
    entry = meta.get('entry', 'index.html')
    if entry not in files: bad.append(f'немає сторінки {entry}')
    if len(files) > 5000: bad.append('понад 5000 файлів')
    if sum(p.stat().st_size for p in files.values()) > 512 * 1024 ** 2: bad.append('понад 512 МБ')
    code = ''
    for name, p in files.items():
        kind = p.suffix.lower()
        if kind not in ('.html', '.js', '.mjs', '.css'): continue
        try: text = p.read_text('utf-8-sig')
        except UnicodeDecodeError: bad.append(f'{name}: збережіть у UTF-8'); continue
        code += text
        for a, b in re.findall(r'''(?:src|href)\s*=\s*["'](https?://[^"']+)|url\(\s*["']?(https?://[^"')]+)''', text): bad.append(f'{name}: файл з інтернету {a or b}')
        if re.search(r'(?<![\w.])(alert|confirm|prompt)\s*\(', text): bad.append(f'{name}: alert, confirm і prompt не працюють, питай ведучого через BR.host')
        text = re.sub(r'(^|\s)//.*', '', text)  # приклади в коментарях не рахуються
        refs = re.findall(ASSET, text) if kind != '.css' else []
        if kind == '.html': refs += re.findall(r'''<(?:img|script|link|audio|video|source)\b[^>]*?\s(?:src|href)\s*=\s*["']([^"'$]+)["']''', text)
        for u in refs:
            if not re.match(r'[a-z]+:|#', u) and re.sub(r'^(\./|/)+|[?#].*$', '', u) not in files: bad.append(f'{name}: немає файлу {u}')
    if shutil.which('node'):  # синтаксис звичайних скриптів
        for name, p in files.items():
            if name.endswith('.js') and not re.search(r'^\s*(import|export)\b', p.read_text('utf-8', 'ignore'), re.M):
                r = subprocess.run(['node', '--check', str(p)], capture_output=True, text=True)
                if r.returncode: bad.append(f'{name}: ' + ' '.join(r.stderr.split('\n')[:5]))
    if 'BR.ready' not in code: bad.append('гра не викликає BR.ready')
    if 'BR.host' not in code: bad.append('гра не дає дій ведучому через BR.host')
    own = ''.join(p.read_text('utf-8', 'ignore') for n, p in files.items() if n.endswith(('.js', '.mjs', '.html')) and p.name not in ('scena.js', 'sezon.js', 'zahotovky.js'))
    names(re.sub(r'(^|\s)//.*', '', own), files, bad)
    have = ready(files, own); quiet = re.sub(r'(^|\s)//.*', '', own)
    if have['worlds']:
        for field, kind in (('back', 'worlds'), ('fx', 'fx'), ('kartky', 'kartky'), ('rukh', 'rukh')):
            for v in dict.fromkeys(re.findall(r'''(?<![\w.])''' + field + r'''\s*:\s*["'`]([a-zA-Z][\w :.]*)["'`]''', quiet)):
                for x in v.split():
                    if x.split(':')[0] not in have[kind]: bad.append(f'{field}: заготовки «{x}» немає. Є: ' + ', '.join(sorted(have[kind])))
    for t in meta.get('teams') or []:
        if len(str(t.get('name'))) > 15: warn.append(f"назва команди «{t['name']}» задовга для екрана: якщо її не давала людина, скороти до 12 літер")
    if meta.get('id') == 'gra-osnova': warn.append('зміни id і title у game.json: зараз там назва заготовки')
    if re.search(r'Scena\.show\([^;]*board\s*:', own) and not re.search(r'Scena\.onpick\s*=', own): bad.append('поле є, а натиснути клітинку не можна: додай Scena.onpick і BR.host({ board })')
    if re.search(r'Scena\.show\([^;]*board\s*:', own) and not re.search(r'BR\.host\([^;]*board\s*:', own): warn.append('дай поле й на пульті: BR.host({ board }), а не список')
    if 'BR.save' not in code: warn.append('без BR.save гра почнеться спочатку після перезапуску')
    if 'BR.finish' not in code: warn.append('гра ніколи не викликає BR.finish')
    return files, meta, list(dict.fromkeys(bad)), warn

def quality(files, meta):
    """Чи гра готова для залу, а не лише запускається. Повертає, що доробити."""
    todo = []; own = {n: p for n, p in files.items() if p.name not in ('scena.js', 'scena.css', 'sezon.js', 'pravyla.js', 'zahotovky.js')}
    text = '\n'.join(p.read_text('utf-8', 'ignore') for n, p in own.items() if p.suffix in ('.js', '.mjs', '.html', '.json'))
    css = '\n'.join(p.read_text('utf-8', 'ignore') for n, p in own.items() if p.suffix in ('.css', '.html'))
    if meta.get('id') == 'gra-osnova' or 'Поле запитань' == meta.get('title'): todo.append('game.json: придумай грі свої id і title')
    if any(re.fullmatch(r'Команда \d+', str(t.get('name'))) for t in meta['teams']) and 'mark' not in text: todo.append('команди без обличчя: дай кожній mark і motto (SHOW.teams)')
    asked = re.findall(r'''\btext\s*:\s*(["'`])((?:\\.|(?!\1).)*)\1\s*,\s*answer\s*:\s*(["'`])((?:\\.|(?!\3).)*)\3''', text)
    old = {'Скільки ніг у павука?', 'Скільки граней у куба?', 'Яка планета на малюнку?', 'Скільки буде 15 у квадраті?', 'Скільки струн у скрипки?'}
    left = [q for _, q, _, _ in asked if q in old]
    if len(left) > 1: todo.append('лишилися питання із заготовки: ' + '; '.join(left))
    total = len(re.findall(r'\b(?:answer\s*:\s*["\'`\d]|list\s*:\s*\[\s*\[)', text))
    if total < 25: todo.append(f'питань лише {total}, на вечір треба щонайменше 25')
    seen = [q for _, q, _, _ in asked]
    for q in sorted({q for q in seen if len(q) > 25 and seen.count(q) > 1}): todo.append(f'питання повторюється: {q}')
    for _, q, _, a in asked:
        if len(a) > 3 and a.lower() in q.lower(): todo.append(f'відповідь видно в самому питанні: {q}')
    for block, a in re.findall(r'''options\s*:\s*\[([^\]]*)\][^{}]*?answer\s*:\s*["'`]([^"'`]*)''', text) + [(b, a) for a, b in re.findall(r'''answer\s*:\s*["'`]([^"'`]*)["'`][^{}]*?options\s*:\s*\[([^\]]*)\]''', text)]:
        if "\\'" not in block and a not in [x[1] for x in re.findall(r'''(["'`])(.*?)\1''', block)] and not re.fullmatch(r'\d+', a): todo.append(f'answer «{a}» немає серед options')
    art = {n: p for n, p in own.items() if p.suffix.lower() in ('.svg', '.png', '.jpg', '.jpeg', '.webp', '.gif', '.mp4', '.webm') and p.name != 'planeta.svg'}
    worlds = ready(files, text)['worlds']; quiet = re.sub(r'(^|\s)//.*', '', text)
    looks = set(re.findall(r'''\b(?:back|theme)\s*:\s*["'`]([^"'`]+)''', quiet)); need = 3 if looks & worlds else 5
    if len(art) < need: todo.append(f'своїх малюнків лише {len(art)}: намалюй героїв, предмети й малюнки до питань, щонайменше {need}' + ('' if need == 3 else ' разом із тлом; або візьми готове тло зі SKILL.md'))
    for n, p in art.items():
        if p.suffix.lower() == '.svg':
            shapes = len(re.findall(r'<(?:path|circle|ellipse|rect|polygon|polyline|line|use|text)\b', p.read_text('utf-8', 'ignore')))
            if shapes < 10: todo.append(f'{n}: малюнок із {shapes} фігур виглядає бідно; додай тло, тіні, деталі, світло (від 10 фігур)')
        if p.suffix.lower() == '.svg' and re.search(r'<(?:text|tspan)[^>]*>[^<]*[^\W\d_]{3}', p.read_text('utf-8', 'ignore')): todo.append(f'{n}: слова на малюнку перекриються з текстом гри або видадуть відповідь; прибери напис')
        if p.name not in text + css: todo.append(f'{n}: файл є, але гра його не показує')
    backs = set(re.findall(r'''\bback\s*:\s*["'`]([^"'`]+)''', quiet))
    if len(backs) < 3: todo.append(f'різних малюнків тла лише {len(backs)}: дай кожному раунду свій back: назву світу зі SKILL.md або свій малюнок')
    if not re.search(r'''\btheme\s*:\s*["'`](?:''' + '|'.join(worlds or ['-']) + r''')["'`]''', quiet) and not re.search(r'data-theme=["\']?(?!studiya|teatr|neon|svitla)\w', re.sub(r'/\*.*?\*/', '', css, flags=re.S)): todo.append('немає теми: theme у vmist.js, готовий світ зі SKILL.md або свої кольори й шрифт у tema.css')
    kinds = set(re.findall(r'''\bkind\s*:\s*["'`](\w+)''', text))
    if len(kinds) < 3: todo.append('раунди одноманітні: візьми щонайменше 3 різні kind')
    if not re.search(r'''music\s*:\s*["'`]\w|Scena\.music\(\s*["'`]\w''', text): todo.append('немає музики: music у vmist.js')
    return list(dict.fromkeys(todo))

def pack(files, out):
    with zipfile.ZipFile(out, 'w', zipfile.ZIP_DEFLATED, compresslevel=9) as z:
        for name, p in sorted(files.items()):
            info = zipfile.ZipInfo(name, (2026, 1, 1, 0, 0, 0)); info.compress_type = zipfile.ZIP_DEFLATED; info.external_attr = 0o644 << 16
            z.writestr(info, p if isinstance(p, bytes) else p.read_bytes(), compresslevel=9)

def main():
    argv = [a for a in sys.argv[1:] if a != '--prosto']; simple = '--prosto' in sys.argv
    if not argv: sys.exit(__doc__)
    root = Path(argv[0])
    if not root.is_dir(): sys.exit(f'Немає теки {root}')
    files, meta, bad, warn = check(root)
    for w in warn: print('Порада:', w)
    for b in bad: print('ПОМИЛКА:', b)
    if bad: sys.exit(1)
    if not simple:
        todo = quality(files, meta)
        for t in todo: print('ЯКІСТЬ:', t)
        if todo: sys.exit('ZIP ще не зібрано: доробити ' + str(len(todo)) + '. Виправ і запусти знову. Лише якщо людина сама просила коротку чи просту гру: додай --prosto')
    out = Path(argv[1] if len(argv) > 1 else meta['id'] + '.zip')
    pack(files, out)
    print(f'Готово: {out} ({out.stat().st_size // 1024 + 1} КБ, файлів: {len(files)})')

if __name__ == '__main__': main()
