#!/usr/bin/env python3
"""Перевіряє гру і збирає ZIP: python3 zibraty.py gra [назва.zip]"""
import json, re, shutil, subprocess, sys, zipfile
from pathlib import Path

ASSET = r'''["'`]((?:[\w-]+/)+[\w.-]+\.(?:png|jpe?g|webp|gif|svg|mp3|wav|ogg|m4a|mp4|webm|json|woff2?|ttf))["'`]'''

def check(root):
    bad, warn = [], []
    files = {p.relative_to(root).as_posix(): p for p in sorted(root.rglob('*')) if p.is_file()
             and not any(x.startswith('.') or x == '__pycache__' for x in p.relative_to(root).parts)}
    # Готовий дизайн один на всі ігри: якщо сторінка його бере, а файлів немає, додаємо з gra/.
    pages = ''.join(p.read_text('utf-8', 'ignore') for n, p in files.items() if n.endswith('.html'))
    kit = Path(__file__).resolve().parent
    for name, *places in (('scena.css', 'gra/scena.css'), ('scena.js', 'gra/scena.js'), ('pravyla.js', 'gra/pravyla.js'), ('sezon.js', 'gra/sezon.js', '../arena/scenery.js')):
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
    own = ''.join(p.read_text('utf-8', 'ignore') for n, p in files.items() if n.endswith(('.js', '.mjs', '.html')) and p.name not in ('scena.js', 'sezon.js'))
    if re.search(r'Scena\.show\([^;]*board\s*:', own) and not re.search(r'Scena\.onpick\s*=', own): bad.append('поле є, а натиснути клітинку не можна: додай Scena.onpick і BR.host({ board })')
    if re.search(r'Scena\.show\([^;]*board\s*:', own) and not re.search(r'BR\.host\([^;]*board\s*:', own): warn.append('дай поле й на пульті: BR.host({ board }), а не список')
    if 'BR.save' not in code: warn.append('без BR.save гра почнеться спочатку після перезапуску')
    if 'BR.finish' not in code: warn.append('гра ніколи не викликає BR.finish')
    return files, meta, list(dict.fromkeys(bad)), warn

def pack(files, out):
    with zipfile.ZipFile(out, 'w', zipfile.ZIP_DEFLATED, compresslevel=9) as z:
        for name, p in sorted(files.items()):
            info = zipfile.ZipInfo(name, (2026, 1, 1, 0, 0, 0)); info.compress_type = zipfile.ZIP_DEFLATED; info.external_attr = 0o644 << 16
            z.writestr(info, p if isinstance(p, bytes) else p.read_bytes(), compresslevel=9)

def main():
    if len(sys.argv) < 2: sys.exit(__doc__)
    root = Path(sys.argv[1])
    if not root.is_dir(): sys.exit(f'Немає теки {root}')
    files, meta, bad, warn = check(root)
    for w in warn: print('Порада:', w)
    for b in bad: print('ПОМИЛКА:', b)
    if bad: sys.exit(1)
    out = Path(sys.argv[2] if len(sys.argv) > 2 else meta['id'] + '.zip')
    pack(files, out)
    print(f'Готово: {out} ({out.stat().st_size // 1024 + 1} КБ, файлів: {len(files)})')

if __name__ == '__main__': main()
