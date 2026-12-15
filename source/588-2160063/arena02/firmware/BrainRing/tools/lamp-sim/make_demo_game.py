#!/usr/bin/env python3
"""Synthetic demo game for browser tests and screenshots: 10 categories × 4
questions, 4 teams, an auction category, team photos and a logo (generated
PNGs). No original game content is needed or included.
    python3 make_demo_game.py OUT.zip
"""
import json, struct, sys, zlib, zipfile

def png(w, h, rgb):
    raw = b''.join(b'\x00' + bytes(rgb) * w for _ in range(h))
    chunk = lambda t, d: struct.pack('>I', len(d)) + t + d + struct.pack('>I', zlib.crc32(t + d) & 0xffffffff)
    return b'\x89PNG\r\n\x1a\n' + chunk(b'IHDR', struct.pack('>IIBBBBB', w, h, 8, 2, 0, 0, 0)) + chunk(b'IDAT', zlib.compress(raw, 9)) + chunk(b'IEND', b'')

cats = ['Міста', 'Пророки', 'Притчі', 'Імена', 'Події', 'Числа', 'Чудеса', 'Псалми', 'Подорожі', 'Аукціон']
teams = [('Аврора', '#2ec4b6', (46, 196, 182)), ('Оріон', '#ffbe0b', (255, 190, 11)), ('Альфа', '#9b5de5', (155, 93, 229)), ('Вектор', '#ff595e', (255, 89, 94))]
game = {
    'title': 'Bible Arena', 'subtitle': 'Демо-турнір', 'logo': 'logo.png', 'intro': '',
    'cards': [
        {'n': 1, 'icon': '🛡️', 'title': 'Щит Віри', 'desc': 'Блокуються всі супротивники на 1 питання.'},
        {'n': 2, 'icon': '⛔', 'title': 'Свята Варта', 'desc': 'Блокує 1 супротивника на 2 ходи.'},
        {'n': 3, 'icon': '⚡', 'title': 'Подвійне Благословення', 'desc': 'Х2 за правильну відповідь.'},
        {'n': 4, 'icon': '🔄', 'title': 'Другий Шанс', 'desc': 'Можна відповідати, навіть якщо відповів неправильно.'}],
    'prizes': [],
    'teams': [{'name': n, 'color': c, 'img': f'team{i + 1}.png', 'members': [{'name': f'Учасник {j + 1}'} for j in range(4)], 'pastor': 'Наставник', 'video': '', 'pastorImg': ''} for i, (n, c, _) in enumerate(teams)],
    'cats': [{'name': c, 'auction': c == 'Аукціон', 'mystery': c == 'Аукціон', 'hidePts': c == 'Аукціон', 'clues': False, 'bigImg': False,
              'qs': [{'pts': p, 'q': f'{c}: питання за {p} балів?', 'a': f'Відповідь {ci + 1}.{qi + 1}', 'img': '', 'clues': None} for qi, p in enumerate([100, 200, 300, 400])]}
             for ci, c in enumerate(cats)],
}
with zipfile.ZipFile(sys.argv[1], 'w', zipfile.ZIP_DEFLATED) as z:
    z.writestr('game.json', json.dumps(game, ensure_ascii=False))
    z.writestr('logo.png', png(64, 64, (255, 196, 86)))
    for i, (_, _, rgb) in enumerate(teams):
        z.writestr(f'team{i + 1}.png', png(96, 96, rgb))
print(sys.argv[1])
