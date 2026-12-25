// Готові екрани, медіа та звуки. Гра каже, ЩО показати, вигляд робить scena.css.
// Опис для ШІ: DYZAIN.md. Можна змінювати й доповнювати.
const esc = s => String(s ?? '').replace(/[&<>"']/g, c => '&#' + c.charCodeAt(0) + ';');
const Scena = (() => {
  const $ = id => document.getElementById(id), calm = matchMedia('(prefers-reduced-motion: reduce)').matches;
  let shown = '', last = {}, source = '', player = null, scores = {}, photos = {}, splash = null, ctx = null, music = null, tune = '';
  const start = m => m.play().catch(e => { if (e.name !== 'NotAllowedError') return; m.muted = true; m.play().catch(() => {}); }); // звук ще заборонено: граємо без нього

  // Вбудовані звуки без файлів: press, ok, bad, open, win. Або шлях до файлу.
  const NOTES = { press: [[660, 0], [990, .08]], ok: [[523, 0], [659, .1], [784, .2]], bad: [[196, 0], [147, .18]], open: [[440, 0]], win: [[523, 0], [659, .14], [784, .28], [1047, .42]] };
  function sound(name) {
    if (!name) return;
    if (!NOTES[name]) { const a = new Audio(name); a.play().catch(() => {}); return a; }
    try {
      ctx = ctx || new AudioContext(); if (ctx.state !== 'running') ctx.resume();
      for (const [hz, at] of NOTES[name]) {
        const o = ctx.createOscillator(), g = ctx.createGain(), t = ctx.currentTime + at;
        o.type = name === 'bad' ? 'sawtooth' : 'triangle'; o.frequency.value = hz;
        g.gain.setValueAtTime(.25, t); g.gain.exponentialRampToValueAtTime(.001, t + .35);
        o.connect(g).connect(ctx.destination); o.start(t); o.stop(t + .36);
      }
    } catch (e) { /* немає звукової карти */ }
  }

  // Малюнок позаду всього екрана, приглушений, щоб текст читався.
  const Z = typeof Zahotovky === 'undefined' ? null : Zahotovky, isWorld = n => !!Z && typeof n === 'string' && Object.hasOwn(Z.worlds, n); // готові світи й ефекти, SKILL.md
  function backdrop(path = '') {
    let b = $('back'); if (!path) return b?.remove(); if (b?.dataset.path === path) return;
    b?.remove(); b = document.createElement('div'); b.id = 'back'; b.dataset.path = path; document.body.prepend(b);
    if (isWorld(path)) { b.className = 'svit'; b.append(Z.tlo(path)); } else b.innerHTML = `<img src="${esc(path)}" alt="">`;
  }
  // Світ раунду (back) сильніший за світ гри (theme). Своя тема з tema.css лишає свої кольори.
  function look(o) {
    if (!Z) return; const mine = chosen && isWorld(chosen[0]) ? chosen[0] : '', own = chosen && !mine && chosen[0] !== 'auto', name = isWorld(o.back) ? o.back : mine;
    backdrop(o.back || mine); Z.dress(own ? '' : name); Z.setRukh(o.rukh); Z.setKartky(o.kartky);
    const now = chosen?.[1].season && !(chosen[0] === 'auto' && !name) ? { snow: 'snih', spring: 'peliustky', summer: 'svitliachky', autumn: 'lystia' }[BR.season] : '', fx = o.fx ?? Z.fxOf(name); // сезон легко, поверх світу
    Z.play(fx + (now && !fx.includes(now) ? ` ${now}:.4` : ''));
  }

  // Довгий текст, багато підказок чи велика картинка: екран сам зменшується, щоб нічого не вилізло за край.
  function fit() {
    const s = $('scene').firstElementChild; if (!s || !s.matches('.s:not(.full)')) return;
    const parts = [...s.children].filter(e => !/absolute|fixed/.test(getComputedStyle(e).position)); if (!parts.length) return;
    for (let z = 1; z > .45; z -= .05) {
      s.style.zoom = z; const tall = Math.max(...parts.map(e => e.offsetTop + e.offsetHeight)) - Math.min(...parts.map(e => e.offsetTop));
      if (tall * z <= $('scene').clientHeight + 2) break;
    }
  }
  $('scene').addEventListener('load', fit, true); $('scene').addEventListener('loadedmetadata', fit, true); addEventListener('resize', fit); document.fonts?.ready.then(fit);

  // Вбудована музика без файлів: svyato, tayna, bij. Поводиться як Audio.
  const TUNES = { svyato: [.24, 'triangle', [0, 4, 7, 12, 7, 4, 5, 9, 12, 17, 12, 9, 7, 11, 14, 19, 14, 11, 0, 7, 4, 12, 7, 4]], tayna: [.42, 'sine', [0, 7, 3, 12, 8, 3, -2, 5, 2, 10, 7, 2, -4, 3, 8, 7]], bij: [.19, 'sawtooth', [0, 0, 12, 0, 3, 0, 5, 7, 0, 0, 12, 0, 8, 7, 5, 3]] };
  function melody([pace, type, notes]) {
    let timer = 0, i = 0; const m = { volume: .3, get paused() { return !timer; }, pause() { clearInterval(timer); timer = 0; },
      play() { ctx = ctx || new AudioContext(); ctx.resume(); m.pause(); timer = setInterval(() => {
        const o = ctx.createOscillator(), g = ctx.createGain(), t = ctx.currentTime, low = i % 4 === 0; o.type = type; o.frequency.value = 220 * 2 ** ((notes[i++ % notes.length] - (low ? 12 : 0)) / 12);
        g.gain.setValueAtTime(m.volume * (type === 'sawtooth' ? .12 : .3), t); g.gain.exponentialRampToValueAtTime(.0005, t + pace * (low ? 3 : 1.6)); o.connect(g).connect(ctx.destination); o.start(t); o.stop(t + pace * 3);
      }, pace * 1000); return Promise.resolve(); } };
    return m;
  }

  // Той самий опис двічі не перемальовується, тож відео й відлік не починаються спочатку.
  function show(o, extra = {}) {
    o = o || {}; const say = x => esc(x && typeof x === 'object' ? x.text ?? x.label ?? x.name : x); // рядок або { text }
    const key = JSON.stringify(o); if (key === shown) return; shown = key;
    const size = t => { const n = String(t).length; return n > 160 ? 3.8 : n > 90 ? 5 : n > 45 ? 6.2 : n > 18 ? 8 : 11; };
    const prev = last, reveal = o.image && o.reveal; last = o;
    const order = reveal && [...Array(reveal.of).keys()].sort((a, b) => (a * 7919 + 13) % 101 - (b * 7919 + 13) % 101); // той самий порядок плиток щоразу
    // Бос: малюнок або mark, ім'я та шкала здоров'я. hit: число, що змінюється з кожним ударом.
    const foe = o.boss && `<div class="media boss${o.boss.hit ? ' hit' : ''}${o.boss.hp <= 0 ? ' dead' : ''}">${o.boss.image ? `<img src="${esc(o.boss.image)}" alt="">` : `<b>${esc(o.boss.mark || '👾')}</b>`}<strong>${esc(o.boss.name || 'Бос')}</strong><div class="hp"><i style="width:${100 * Math.max(0, o.boss.hp) / o.boss.max}%"></i></div></div>`;
    const media = foe || reveal ? foe || `<div class="media cover"><img src="${esc(o.image)}" alt=""><div style="--n:${Math.ceil(Math.sqrt(reveal.of * 1.4))}">${order.map((_, i) => { const at = order.indexOf(i); return `<i class="${at < reveal.open ? at === reveal.open - 1 ? 'now' : 'gone' : ''}"></i>`; }).join('')}</div></div>` : o.video ? `<video class="media" src="${esc(o.video)}" playsinline ${o.loop ? 'loop' : ''}></video>` : o.image ? `<img class="media" src="${esc(o.image)}" alt="">` : '';
    const words = (o.kicker ? `<p class="kicker">${esc(o.kicker)}</p>` : '') + (o.title ? `<h1 class="title" style="--size:${o.size || size(o.title) * (media || extra.left ? .8 : 1)}">${esc(o.title)}</h1>` : '') + (o.text ? `<p class="note">${esc(o.text)}</p>` : '') +
      (o.options ? `<div class="options">${o.options.map((x, i) => `<div class="option${o.right === i ? ' right' : ''}">${say(x)}</div>`).join('')}</div>` : '') +
      (o.list ? `<ol class="list">${o.list.map((x, i) => `<li class="${x.open ? prev.list?.[i] && !prev.list[i].open ? 'open now' : 'open' : ''}"><span>${x.open ? esc(x.text) : i + 1}</span><b>${x.open ? esc(x.note) : ''}</b></li>`).join('')}</ol>` : '') +
      (o.podium ? `<div class="podium">${[...o.podium].sort((a, b) => b.score - a.score).slice(0, 8).map((t, i, all) => { const seen = o.shown === undefined || i >= all.length - o.shown; // shown: скільки місць уже відкрито, з останнього
        return `<div class="${o.shown !== undefined && i !== all.length - o.shown ? 'was' : ''}" style="--c:${seen ? t.color : '#8886'};--h:${seen ? 20 + 80 * Math.max(0, t.score) / Math.max(1, all[0].score) : 20}%;--d:${o.shown === undefined ? (all.length - i) * .35 : 0}s"><em>${seen ? t.score : ''}</em><i>${seen ? all.findIndex(x => x.score === t.score) + 1 : '?'}</i><span>${seen ? esc(t.name) : '&nbsp;'}</span></div>`; }).join('')}</div>` : '') +
      (o.path ? `<div class="path" style="--n:${o.path.steps || 12}">${o.path.teams.map(t => `<p style="--c:${t.color};--at:${Math.min(o.path.steps || 12, o.path.at[t.id] || 0)}"><i>${esc(t.mark || String(t.name).trim()[0])}</i></p>`).join('')}<b>${esc(o.path.end || '🏁')}</b></div>` : '') + // шлях: фігурки команд ідуть до фінішу
      (o.people ? `<div class="people">${o.people.map(p => `<figure style="--c:${esc(p.color || 'var(--main)')}">${p.photo ? `<img src="${esc(p.photo)}" alt="">` : `<b>${esc(p.mark || String(p.name).trim().slice(0, 1).toUpperCase())}</b>`}<figcaption>${p.caption ? `<small>${esc(p.caption)}</small>` : ''}${esc(p.name)}</figcaption></figure>`).join('')}</div>` : '') +
      (o.dice ? `<div class="dice">${o.dice.map((n, i) => `<b style="animation-delay:${i * .12}s">${n >= 1 && n <= 6 ? '⚀⚁⚂⚃⚄⚅'[n - 1] : esc(n)}</b>`).join('')}</div>` : '') +
      (o.chips ? `<div class="chips">${o.chips.map(c => `<span class="${c.ok === undefined ? '' : c.ok ? 'ok' : 'no'}" style="--c:${esc(c.color)}">${say(c)}${c.ok === undefined ? '' : c.ok ? ' ✓' : ' ✗'}</span>`).join('')}</div>` : '') +
      (o.answer !== undefined ? `<p class="answer">${esc(o.answer)}</p>` : '') + (o.timer ? `<div class="bar"><i style="animation-duration:${Number(o.timer)}s"></i></div>` : '');
    const rows = o.board && Math.max(...o.board.map(c => c.cells.length)); // коротший стовпчик доповнюють порожні місця
    const board = o.board && `<div class="board${o.cell ? ' pictured' : ''}" style="grid-template-rows:auto repeat(${rows},1fr)">` +
      o.board.map(c => `<b>${esc(c.title)}</b>` + c.cells.map(x => `<button data-id="${esc(x.id)}" class="${x.done ? 'done' : x.locked ? 'locked' : ''}">${o.cell ? `<img src="${esc(o.cell)}" alt="">` : ''}<span>${esc(x.label)}</span></button>`).join('') + '<i></i>'.repeat(rows - c.cells.length)).join('') + '</div>';
    if (Z) look(o); else backdrop(o.back);
    const old = player, same = old && source && source === (o.video || o.audio), was = same && !old.paused;
    $('scene').innerHTML = board || `<div class="s ${prev.title === o.title ? 'still ' : ''}${o.full && media ? 'full' : media || extra.left ? 'has-media' : ''}">${media}<div class="words">${words}</div>${o.html || ''}</div>`;
    if (extra.left) $('scene').firstChild.prepend(extra.left);
    fit();
    source = o.video || o.audio || '';
    if (same) { // той самий файл грає далі, навіть якщо змінився текст чи відлік
      if (o.video) $('scene').querySelector('video')?.replaceWith(old);
      if (was) start(old); return;
    }
    if (old) old.pause();
    player = $('scene').querySelector('video') || (o.audio ? new Audio(o.audio) : null);
    if (player) { if (extra.ended) player.onended = extra.ended; start(player); }
  }
  // Клацання по клітинці поля в пульті: Scena.onpick = id => ...
  $('scene').addEventListener('click', e => { const b = e.target.closest('[data-id]'); if (b && !b.matches('.done, .locked, .paused *') && api.onpick) api.onpick(b.dataset.id); });
  // Клацання по команді: Scena.onteam = id => ...
  $('teams').addEventListener('click', e => { const t = e.target.closest('[data-team]'); if (t && api.onteam) api.onteam(Number(t.dataset.team)); });

  // Рядок команд. hot: id активної, off: масив id, notes: { id: 'підпис' }.
  // Жереб: вогник перебігає командами й стає на ту, що в pick. Видно, що це випадок, а не натискання.
  let lit = 0, hop = 0;
  const light = id => document.querySelectorAll('.team').forEach(t => t.classList.toggle('pick', Number(t.dataset.team) === id));
  function lot(ids, steps = 14) {
    clearTimeout(hop); hop = 0; let n = Math.floor(Math.random() * ids.length); if (ids.length < 2) return;
    const step = () => { if (!lit || !steps--) { hop = 0; light(lit); $('teams').classList.remove('lot'); return; }
      light(ids[++n % ids.length]); hop = setTimeout(step, 70 + (14 - steps) * 9); };
    $('teams').classList.add('lot'); step();
  }
  // Чия черга, випадково, але чесно: спершу ті, хто ще не ходив, і ніхто двічі поспіль. was: об'єкт, що лежить у збереженому стані.
  function turn(ids, was = {}) {
    const n = id => was[id] || 0, rest = ids.length > 1 ? ids.filter(id => id !== was.last) : ids, least = Math.min(...rest.map(n)), pool = rest.filter(id => n(id) === least);
    const id = pool[Math.floor(Math.random() * pool.length)]; was[id] = n(id) + 1; return was.last = id;
  }
  function teams(list, { hot = 0, pick = 0, off = [], notes = {} } = {}) {
    lit = pick; const box = $('teams'); box.style.setProperty('--cols', list.length > 6 ? Math.ceil(list.length / 2) : list.length);
    box.innerHTML = list.map(t => { const d = t.score - (scores[t.id] ?? t.score);
      return `<div class="team${hot === t.id ? ' hot' : ''}${!hop && pick === t.id ? ' pick' : ''}${off.includes(t.id) || !t.active ? ' off' : ''}" data-team="${t.id}" style="--c:${t.color}">${photos[t.id] ? `<img src="${esc(photos[t.id])}" alt="">` : ''}<span>${esc(t.name)}</span><em>${t.score}</em><small>${esc(notes[t.id])}</small>${d ? `<b class="delta">${d > 0 ? '+' : ''}${d}</b>` : ''}</div>`; }).join('');
    for (const t of list) scores[t.id] = t.score;
  }

  // Заставка, коли команда натиснула: photo, video, sound, text, ms.
  function press(team, { photo = photos[team.id], video, mark, sound: noise = 'press', text = 'натиснули першими', ms = 1800 } = {}) {
    hide(); $('count')?.remove(); const box = splash = document.createElement('div'); box.id = 'splash'; box.style.setProperty('--c', team.color);
    box.innerHTML = (video ? `<video src="${esc(video)}" playsinline></video>` : photo ? `<img src="${esc(photo)}" alt="">` : mark ? `<b>${esc(mark)}</b>` : '') + `<strong>${esc(team.name)}</strong><span>${esc(text)}</span>`;
    document.body.append(box); if (player) player.pause();
    const v = box.querySelector('video');
    if (v) { start(v); v.onended = hide; ms = Math.max(ms, 8000); } else sound(noise);
    setTimeout(() => { if (splash === box) hide(); }, ms);
  }
  function hide() { if (!splash) return; const s = splash; splash = null; s.querySelector('video')?.pause(); s.classList.add('bye'); setTimeout(() => s.remove(), 300); }
  // Край екрана спалахує зеленим або червоним.
  function flash(ok) { document.body.dataset.flash = ok ? 'ok' : 'no'; setTimeout(() => delete document.body.dataset.flash, 700); }
  // Великі цифри 3, 2, 1 поверх екрана. Лише вигляд: рішення приймай за BR.timer.
  function countdown(from = 3) {
    $('count')?.remove(); const box = document.createElement('div'); box.id = 'count'; document.body.append(box); let screen; setTimeout(() => { screen = shown; });
    const step = () => { if (!box.isConnected) return; if (screen !== undefined && screen !== shown) return box.remove(); // екран уже інший
      if (!from) return box.remove(); box.innerHTML = `<b>${from--}</b>`; sound('open'); setTimeout(step, 1000); }; step();
  }
  // Колесо: Scena.show(опис, { left: колесо.el }); turn = колесо.to(сектор, turn), 3 секунди.
  function wheel(labels, colors = ['#ffcf3f', '#ff8a5c', '#7fd6c2', '#ffe9b0', '#f07f9a', '#8fc7ff']) {
    const el = document.createElement('div'), a = 360 / labels.length; el.className = 'wheelbox';
    el.innerHTML = `<u></u><div class="wheel" style="background:conic-gradient(from ${-a / 2}deg,${labels.map((_, i) => `${colors[i % colors.length]} ${i * a}deg ${(i + 1) * a}deg`)})">${labels.map((v, i) => `<b style="transform:rotate(${i * a}deg)">${esc(v)}</b>`).join('')}</div>`;
    const set = deg => { el.lastChild.style.transform = `rotate(${deg}deg)`; return deg; };
    return { el, set, to: (i, from = 0) => set(Math.ceil(from / 360) * 360 + 1440 - i * a) };
  }
  // Кольори або емодзі: Scena.confetti(['🍕', '🎉']).
  function confetti(colors = ['#ffd23f', '#ff5a7a', '#4fc3f7', '#7ed957', '#fff']) {
    if (!calm) for (let i = 0; i < 90; i++) { const c = document.createElement('i'); c.className = 'confetti'; const v = colors[i % colors.length], pic = v[0] !== '#'; if (pic) c.textContent = v;
      c.style.cssText = `left:${Math.random() * 100}%;${pic ? 'width:auto;height:auto;font-style:normal;font-size:5vh' : `background:${v}`};--x:${Math.random() * 30 - 15}vw;--r:${Math.random() * 1400 - 700}deg;animation-duration:${2.5 + Math.random() * 2.5}s;animation-delay:${Math.random()}s`;
      c.onanimationend = () => c.remove(); document.body.append(c); }
  }
  // auto: сезонна сцена, яку обрав ведучий. Інша тема: свої кольори й легкі сніжинки, пелюстки чи листя.
  // Ведучий змінив сезон на пульті: та сама тема перемальовується одразу.
  BR.on('season', () => { if (chosen) { theme(...chosen); look(last); } });
  let chosen = null;
  function theme(name = 'auto', { season = true } = {}) {
    chosen = [name, { season }];
    const root = document.documentElement, now = season ? BR.season : '', auto = name === 'auto';
    document.querySelector('.garland')?.remove();
    root.toggleAttribute('data-still', BR.still);
    root.dataset.theme = auto && !now ? 'studiya' : name;
    if (auto && now) root.dataset.season = now; else delete root.dataset.season;
    if (now && BR.newYear) { const g = document.createElement('div'); g.className = 'garland';
      g.innerHTML = Array.from({ length: 24 }, (_, i) => `<i style="--l:${['#ff5a5a', '#ffd23f', '#5ad1ff', '#6be675'][i % 4]};--w:-${i % 5 * .6}s"></i>`).join(''); document.body.append(g); }
  }
  let halted = []; // що грало до паузи, те й продовжується після неї
  BR.on('pause', () => { document.body.classList.add('paused'); halted = [player, music, splash?.querySelector('video')].filter(m => m && !m.paused); halted.forEach(m => m.pause()); });
  BR.on('resume', () => { document.body.classList.remove('paused'); halted.filter(m => m === music || m === player || m.isConnected).forEach(start); halted = []; });

  const api = { show, teams, lot, turn, press, hide, flash, sound, confetti, countdown, wheel, onpick: null, onteam: null,
    theme, fx: names => Z?.play(names || ''),                                 // Scena.fx('konfeti'), Scena.fx('')
    photos: map => { photos = map; },                                         // { 1: 'media/a.jpg' }
    replay: () => { if (player) { player.currentTime = 0; start(player); } }, // відео або звук ще раз
    stop: () => player?.pause(),
    music(path, volume = .3) { if (music && path === tune) { music.volume = volume; return; } tune = path; music?.pause(); music = TUNES[path] ? melody(TUNES[path]) : path ? new Audio(path) : null; if (music) { music.loop = true; music.volume = volume; music.play().catch(() => {}); } } };
  theme(); // сезон працює сам, навіть якщо гра не обрала теми
  return api;
})();
window.Scena = Scena; // основа BrainRing бачить готове шоу й не дублює його написів
