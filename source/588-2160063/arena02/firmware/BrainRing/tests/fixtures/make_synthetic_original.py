#!/usr/bin/env python3
"""Synthetic stand-in for an original «Покоління 12–18» game folder.

Same structure as the private set (game.html data literals, team cards,
prize images, intro, team videos, mentor pictures, 10 categories x 4
questions, 12 picture questions with empty text, «Хто я?» with four clues
400..100, auction with hidden points). No real names, texts or media: every
picture/video is a tiny placeholder. 28 unique media references.

    make_synthetic_original.py OUT_DIR [--zip OUT.zip] [--drop FILE ...] [--nest NAME]
"""
import argparse, json, zipfile
from pathlib import Path

PNG = bytes.fromhex('89504e470d0a1a0a0000000d4948445200000001000000010806000000'
                    '1f15c4890000000d49444154789c6360000002000154a24f5d0000000049454e44ae426082')
MP4 = b'\x00\x00\x00\x18ftypmp42\x00\x00\x00\x00mp42isom'

TEAMS = ['⚡️Команда Альфа⚡️', 'БЕТА', 'Гама', '4.04']
def cat(name, extra, qs): return dict(category=name, **extra, questions=qs)
def plain(n): return [dict(points=p, q=f'Питання {n} · {p}', a=f'Відповідь {n} · {p}') for p in (100, 200, 300, 400)]
def pics(prefix): return [dict(points=p, q='', img=f'{prefix}{p}.jpg', a=f'Кадр {prefix} {p}') for p in (100, 200, 300, 400)]

def game_data():
    who = [dict(points=p, clues=[f'{v}: підказка {v} до {p}' for v in (400, 300, 200, 100)], a=f'Персонаж {p}') for p in (100, 200, 300, 400)]
    time = [dict(points=400, q="Порядок:<br><span style='color:#ef476f; font-weight:bold;'>A</span> — подія<br>"
                 "<span style='color:#ffd166; font-weight:bold;'>B</span> — подія", a=f'B → A → C → D\n\n(коментар {i})') for i in range(4)]
    return [
        cat('ХТО Я?', dict(isProgressive=True, isQuestionMarks=True, hidePoints=True), who),
        cat('ПАЗЛ', dict(centerText=True), plain(2)),
        cat('ЯЩИК', dict(centerText=True), plain(3)),
        cat('ЧИСЛА', dict(centerText=True), plain(4)),
        cat('ХТО ЦЕ СКАЗАВ', dict(centerText=True), plain(5)),
        cat('МАШИНА ЧАСУ', {}, time),
        cat('ЗАШИФРОВАНИЙ КАДР', {}, pics('k')),
        cat('BIBLEGRAM 📱', {}, pics('g')),
        cat('МАСТЕРШЕФ 👨‍🍳', {}, pics('m')),
        cat('АУКЦІОН', dict(isAuction=True, isQuestionMarks=True, hidePoints=True),
            [dict(points='?', q=f'Назвіть якнайбільше: тема {i}',
                  a='<ul>' + ''.join(f'<li>Відповідь {k}</li>' for k in range(1, 25 if i == 0 else 3)) + '</ul>') for i in range(4)]),
    ]

def html():
    cards = ''.join(f'''<div class="team-detail-card" id="card-team-{i}"><div class="team-detail-left"><img class="team-detail-img" src="team{i}.png" alt=""></div>
<div class="team-roster"><h3>{t}</h3><ul><li>Учасник {i}1 (Капітан)</li>{''.join(f'<li>Учасник {i}{k}</li>' for k in range(2, 6))}</ul>
<div class="pastor-name">👨‍🏫 Пастор-наставник: Наставник {i}</div></div></div>''' for i, t in enumerate(TEAMS, 1))
    js = lambda v: json.dumps(v, ensure_ascii=False)
    return f'''<!DOCTYPE html><html lang="uk"><head><meta charset="utf-8"><title>Bible Arena - Synthetic</title>
<style>body{{background:url('logo.jpg')}}</style></head><body>
<div class="modal" id="intro-video-modal"><video id="intro-player"><source src="intro.mp4" type="video/mp4"></video></div>
<div id="prize-modal"><img class="prize-img-blurred" src="prize1.png"><img class="prize-img-sharp" id="p-img-1" src="prize1.png">
<img class="prize-img-blurred" src="prize2.png"><img class="prize-img-sharp" id="p-img-2" src="prize2.png"></div>
<div class="teams">{cards}</div>
<button onclick="alert(1)">x</button>
<script>
const gameData = {js(game_data())};
const pastorImages = {{1: "mentor1.png", 2: "mentor2.png", 3: "mentor3.png", 4: "mentor4.png"}};
const teamVideos = {{1: "v1.MP4", 2: "v2.MOV", 3: "v3.MP4", 4: "v4.mp4"}};
const arenaCardsInfo = {{1: {{num: "КАРТА №1", icon: "🛡️", title: "Щит", desc: "Опис 1"}}, 2: {{num: "КАРТА №2", icon: "⛔", title: "Варта", desc: "Опис 2"}},
  3: {{num: "КАРТА №3", icon: "⚡", title: "Подвійне", desc: "Опис 3"}}, 4: {{num: "КАРТА №4", icon: "🔄", title: "Шанс", desc: "Опис 4"}}}};
const teamNames = {js({str(i): t for i, t in enumerate(TEAMS, 1)})};
document.title = 'executed';
</script></body></html>'''

def media():
    names = ['logo.jpg', 'intro.mp4', 'prize1.png', 'prize2.png']
    names += [f'team{i}.png' for i in range(1, 5)] + [f'mentor{i}.png' for i in range(1, 5)]
    names += ['v1.MP4', 'v2.MOV', 'v3.MP4', 'v4.mp4']
    names += [f'{p}{v}.jpg' for p in 'kgm' for v in (100, 200, 300, 400)]
    return names

def main():
    ap = argparse.ArgumentParser(); ap.add_argument('out'); ap.add_argument('--zip'); ap.add_argument('--drop', nargs='*', default=[]); ap.add_argument('--nest', default='')
    a = ap.parse_args()
    root = Path(a.out) / a.nest if a.nest else Path(a.out); root.mkdir(parents=True, exist_ok=True)
    (root / 'game.html').write_text(html(), encoding='utf-8')
    for n in media():
        if n in a.drop: continue
        (root / n).write_bytes(MP4 if n.lower().endswith(('.mp4', '.mov')) else PNG)
    if a.zip:
        with zipfile.ZipFile(a.zip, 'w') as z:
            for f in sorted(Path(a.out).rglob('*')):
                if f.is_file(): z.write(f, f.relative_to(a.out).as_posix())
    assert len(set(media())) == 28
    print(root)

if __name__ == '__main__': main()
