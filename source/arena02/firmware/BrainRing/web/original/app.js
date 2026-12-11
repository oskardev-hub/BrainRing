// Bible Arena on BrainRing: operator console (/arena/og) and hall screen (/arena/og/hall).
//
// The game follows the structure of the original "Покоління 12–18" (board of
// categories, questions with clues and pictures, answers, Arena cards, pastor
// help, auction stakes, results, dice, finale, prizes) with its own interface.
// The lamp (src/runtime/OriginalShow.h) runs the buttons and keeps the score
// and this page's state; the hall screen draws only what the lamp reports.
(() => {
  'use strict';
  const ANDROID = !!window.BRArenaLocal;
  const HALL = /\/hall\/?$/.test(location.pathname);
  const $ = (s, r = document) => r.querySelector(s);
  const esc = t => String(t == null ? '' : t).replace(/[&<>"']/g, c => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c]));
  const strip = h => String(h || '').replace(/<br\s*\/?>/gi, '\n').replace(/<[^>]*>/g, '').replace(/[ \t]+/g, ' ').trim();
  // Question and answer texts come from the game folder the operator chose.
  // Only simple formatting is kept: line breaks, bold, coloured spans.
  function rich(h) {
    const doc = new DOMParser().parseFromString('<div>' + String(h || '') + '</div>', 'text/html');
    const wrapper = doc.body.firstChild;
    if (!wrapper || wrapper.nodeType !== 1) return esc(h);
    const walk = n => {
      for (const c of [...n.childNodes]) {
        if (c.nodeType === 1) {
          const tag = c.tagName.toLowerCase();
          if (!['br', 'b', 'strong', 'i', 'em', 'span', 'u'].includes(tag)) { c.replaceWith(doc.createTextNode(c.textContent)); continue; }
          const color = c.style && c.style.color;
          for (const a of [...c.attributes]) c.removeAttribute(a.name);
          if (color && tag === 'span') c.style.color = color;
          walk(c);
        }
      }
    };
    walk(wrapper);
    return wrapper.innerHTML.replace(/\n/g, '<br>');
  }
  const app = $('#app');

  // ---- reading the original game.html: data literals and team cards ----
  // A small parser for the JavaScript object literals of the page (no eval).
  function parseLiteral(s, i) {
    const ws = () => { for (;;) { while (/\s/.test(s[i])) i++; if (s.startsWith('//', i)) { while (i < s.length && s[i] !== '\n') i++; } else if (s.startsWith('/*', i)) { i = s.indexOf('*/', i) + 2; } else break; } };
    const value = () => {
      ws(); const c = s[i];
      if (c === '[') { i++; const a = []; ws(); while (s[i] !== ']') { a.push(value()); ws(); if (s[i] === ',') { i++; ws(); } } i++; return a; }
      if (c === '{') {
        i++; const o = {}; ws();
        while (s[i] !== '}') {
          let k; if (s[i] === '"' || s[i] === "'") k = str(); else { const m = /^[\w$]+/.exec(s.slice(i)); if (!m) throw Error('key at ' + i); k = m[0]; i += k.length; }
          ws(); if (s[i] !== ':') throw Error(': at ' + i); i++; o[k] = value(); ws(); if (s[i] === ',') { i++; ws(); }
        }
        i++; return o;
      }
      if (c === '"' || c === "'" || c === '`') return str();
      const m = /^(-?\d+(\.\d+)?|true|false|null)/.exec(s.slice(i));
      if (!m) throw Error('value at ' + i);
      i += m[0].length; return JSON.parse(m[0]);
    };
    const str = () => {
      const q = s[i++]; let out = '';
      while (s[i] !== q) {
        if (s[i] === '\\') { const n = s[++i]; out += n === 'n' ? '\n' : n === 't' ? '\t' : n === 'u' ? String.fromCharCode(parseInt(s.substr(i + 1, 4), 16)) : n; if (n === 'u') i += 4; i++; }
        else out += s[i++];
        if (i >= s.length) throw Error('string');
      }
      i++; return out;
    };
    return value();
  }
  function literal(src, name) {
    const m = new RegExp('(?:const|let|var)\\s+' + name + '\\s*=\\s*').exec(src);
    return m ? parseLiteral(src, m.index + m[0].length) : null;
  }
  const PALETTE = ['#ffd23f', '#00b4d8', '#ff4d6d', '#f39c12', '#52b788', '#a855ff', '#ff7ab6', '#9fb3c8'];
  async function importGame(pack) {
    const key = [...pack.keys()].find(k => /(^|\/)game\.html$/i.test(k));
    if (!key) throw Error('У папці немає game.html');
    const html = await pack.get(key).text();
    const data = literal(html, 'gameData');
    if (!Array.isArray(data) || !data.length) throw Error('У game.html не знайдено питань');
    const names = literal(html, 'teamNames') || {};
    const cards = literal(html, 'arenaCardsInfo') || {};
    const pastors = literal(html, 'pastorImages') || {};
    const videos = literal(html, 'teamVideos') || {};
    // Markup only: scripts and inline handlers are removed before parsing.
    const dom = new DOMParser().parseFromString(html.replace(/<script[\s\S]*?<\/script>/gi, '').replace(/\son[a-z]+\s*=\s*("[^"]*"|'[^']*')/gi, ''), 'text/html');
    const title = (dom.title || 'Bible Arena').split(/\s+[-–|]\s+/);
    const n = Math.max(2, Object.keys(names).length || 4);
    const teams = [];
    for (let t = 1; t <= n; t++) {
      const card = dom.getElementById('card-team-' + t);
      const img = card && card.querySelector('img');
      const roster = card && card.querySelector('.team-roster');
      let pastor = roster && roster.querySelector('.pastor-name'); pastor = pastor ? strip(pastor.innerHTML) : '';
      const members = roster ? [...roster.querySelectorAll('li')].map(li => ({ name: strip(li.innerHTML).replace(/\s*\(Капітан\)/i, ''), captain: li.classList.contains('captain') || /капітан/i.test(li.textContent) })) : [];
      teams.push({ name: String(names[t] || 'Команда ' + t), color: PALETTE[(t - 1) % PALETTE.length], img: img ? img.getAttribute('src') : '', members, pastor, video: videos[t] || '', pastorImg: pastors[t] || '' });
    }
    const intro = dom.querySelector('#intro-player source, #intro-player');
    const prizes = [...dom.querySelectorAll('#prize-modal img.prize-img-sharp, #prize-modal img[id^="p-img"]')].map(e => e.getAttribute('src'));
    const fullImg = /кадр|biblegram|мастершеф/i;
    return {
      title: title[0] || 'Bible Arena', subtitle: title.slice(1).join(' ') || '',
      logo: [...pack.keys()].find(k => /^logo\.(jpe?g|png|webp)$/i.test(k)) || '',
      intro: intro ? intro.getAttribute('src') || '' : '',
      prizes: [...new Set(prizes)].filter(Boolean),
      cards: Object.keys(cards).map(k => ({ n: +k, icon: cards[k].icon, title: cards[k].title, desc: cards[k].desc })),
      teams,
      cats: data.map(c => ({
        name: c.category, auction: !!c.isAuction, mystery: !!c.isQuestionMarks, hidePts: !!c.hidePoints, clues: !!c.isProgressive,
        bigImg: fullImg.test(c.category),
        qs: c.questions.map(q => ({ pts: q.points, q: q.q || '', a: q.a || '', img: q.img || '', clues: q.clues || null }))
      }))
    };
  }
  function validateGame(g) {
    if (!g || !Array.isArray(g.teams) || g.teams.length < 2 || g.teams.length > 8 ||
        !Array.isArray(g.cats) || !g.cats.length || g.cats.length > 300 || g.teams.some(t => !t || typeof t.name !== 'string') ||
        g.cats.some(c => !c || typeof c.name !== 'string' || !Array.isArray(c.qs) || c.qs.length > 4 ||
          c.qs.some(q => !q || (q.clues && (!Array.isArray(q.clues) || q.clues.some(c => typeof c !== 'string')))))) {
      throw Error('Потрібні 2–8 команд і до чотирьох питань у кожній категорії');
    }
    for (const [i,t] of g.teams.entries()) {
      if (!/^#[a-f0-9]{6}$/i.test(t.color)) t.color = PALETTE[i];
      t.members = Array.isArray(t.members) ? t.members.filter(member => member && typeof member.name === 'string') : [];
    }
    g.cards = Array.isArray(g.cards) ? g.cards.filter(card => card && Number.isInteger(card.n) && card.n >= 1 && card.n <= 4) : [];
    if (!Array.isArray(g.prizes)) g.prizes = [];
    return g;
  }
  let pack = new Map(), urls = new Map(), G = null;
  function media(name) {
    if (!name) return '';
    if (urls.has(name)) return urls.get(name);
    const path = String(name).toLowerCase();
    const keys = [...pack.keys()];
    const leaf = path.split('/').pop();
    const matching = ANDROID ? keys.filter(x => x.toLowerCase().split('/').pop() === leaf) : [];
    const k = keys.find(x => x === name || x.toLowerCase() === path) || (matching.length === 1 ? matching[0] : '');
    const u = k ? URL.createObjectURL(pack.get(k)) : '';
    urls.set(name, u); return u;
  }

  // ================================================== game library (IndexedDB)
  // games: {id, name, updated, game}; media: Blob under "<game id>/<file name>".
  // The single-folder store of earlier builds ("files") is imported once.
  const DB = 'brainring-original';
  let dbp = null;
  function db() {
    if (!dbp) dbp = new Promise((ok, no) => {
      const r = indexedDB.open(DB, 2);
      r.onupgradeneeded = () => {
        const d = r.result;
        if (!d.objectStoreNames.contains('files')) d.createObjectStore('files');
        if (!d.objectStoreNames.contains('games')) d.createObjectStore('games', { keyPath: 'id' });
        if (!d.objectStoreNames.contains('media')) d.createObjectStore('media');
      };
      r.onsuccess = () => { r.result.onversionchange = () => r.result.close(); ok(r.result); };
      r.onerror = () => { dbp = null; no(r.error); };
      r.onblocked = () => { dbp = null; no(Error('Закрийте інші вкладки BrainRing і повторіть')); };
    });
    return dbp;
  }
  async function tx(store, mode, fn) {
    const d = await db();
    return new Promise((ok, no) => { const t = d.transaction(store, mode); let out; const s = t.objectStore(store); out = fn(s); t.oncomplete = () => ok(out && 'result' in out ? out.result : out); t.onerror = () => no(t.error); });
  }
  const listGames = () => tx('games', 'readonly', s => s.getAll()).then(a => (a || []).sort((x, y) => y.updated - x.updated));
  const getGame = id => tx('games', 'readonly', s => s.get(id));
  const putGame = rec => tx('games', 'readwrite', s => s.put(rec));
  async function storeGame(rec, files) {
    const d = await db();
    await new Promise((ok, no) => {
      const t = d.transaction(['games', 'media'], 'readwrite');
      const mediaStore = t.objectStore('media');
      t.objectStore('games').put(rec);
      for (const [name, file] of files) mediaStore.put(file, rec.id + '/' + name);
      t.oncomplete = ok;
      t.onabort = () => no(t.error);
    });
  }
  const mediaRange = id => IDBKeyRange.bound(id + '/', id + '/\uffff');
  async function deleteGame(id) {
    const d = await db();
    await new Promise((ok, no) => {
      const t = d.transaction(['games', 'media'], 'readwrite');
      t.objectStore('games').delete(id);
      t.objectStore('media').delete(mediaRange(id));
      t.oncomplete = ok;
      t.onabort = () => no(t.error);
    });
  }
  const putMedia = (gid, name, blob) => tx('media', 'readwrite', s => s.put(blob, gid + '/' + name));
  async function loadMedia(gid) {
    const d = await db();
    return new Promise((ok, no) => {
      const out = new Map(), c = d.transaction('media').objectStore('media').openCursor(mediaRange(gid));
      c.onsuccess = () => { const cur = c.result; if (cur) { out.set(cur.key.slice(gid.length + 1), cur.value); cur.continue(); } else ok(out); };
      c.onerror = () => no(c.error);
    });
  }
  const newId = () => 'g' + Date.now().toString(36) + Math.random().toString(36).slice(2, 6);
  // A folder of the original game (game.html + pictures + videos) becomes a library game.
  function packageId(game) {
    if (/^g[a-z0-9]{1,31}$/.test(game.libraryId || '')) return game.libraryId;
    // Same unedited package can be imported on a separate hall computer.
    const text = JSON.stringify(game);
    let a = 2166136261, b = 5381;
    for (let i = 0; i < text.length; i++) {
      a = Math.imul(a ^ text.charCodeAt(i), 16777619);
      b = Math.imul(b, 33) ^ text.charCodeAt(i);
    }
    return 'g' + (a >>> 0).toString(16).padStart(8, '0') + (b >>> 0).toString(16).padStart(8, '0');
  }
  async function importPackage(map, legacy = false) {
    const json = [...map.keys()].find(k => /(^|\/)game\.json$/i.test(k));
    const game = validateGame(json ? JSON.parse(await map.get(json).text()) : await importGame(map));
    const id = packageId(game);
    const existing = await getGame(id);
    const assets = [...map].filter(([name]) => !/\.(html?|json|pdf)$/i.test(name));
    if (existing) {
      if (assets.length) await storeGame(existing, assets);
      return id;
    }
    game.libraryId = id;
    await storeGame({ id, name: game.title + (game.subtitle ? ' · ' + game.subtitle : ''), updated: Date.now(), game, legacy }, assets);
    return id;
  }
  async function importFolder(files) {
    const map = new Map();
    for (const f of files) {
      const parts = (f.webkitRelativePath || f.name).split('/');
      map.set(parts.length > 1 ? parts.slice(1).join('/') : f.name, f);
    }
    return importPackage(map);
  }
  async function migrateLegacy() {
    await tx('files', 'readonly', s => s.count()).then(async count => {
      if (!count) return;
      const keys = await tx('files', 'readonly', s => s.getAllKeys());
      const map = new Map(await Promise.all(keys.map(async k => [k, await tx('files', 'readonly', s => s.get(k))])));
      await importPackage(map, true);
      await tx('files', 'readwrite', s => s.clear());
    });
  }
  function blankGame() {
    const cards = [
      { n: 1, icon: '🛡️', title: 'Щит Віри', desc: 'Блокуються всі супротивники на 1 питання.' },
      { n: 2, icon: '⛔', title: 'Свята Варта', desc: 'Блокує 1 супротивника на 2 ходи.' },
      { n: 3, icon: '⚡', title: 'Подвійне Благословення', desc: 'Х2 за правильну відповідь.' },
      { n: 4, icon: '🔄', title: 'Другий Шанс', desc: 'Можна відповідати, навіть якщо відповів неправильно.' }];
    const cat = (name, extra) => Object.assign({ name, auction: false, mystery: false, hidePts: false, clues: false, bigImg: false, qs: [100, 200, 300, 400].map(p => ({ pts: p, q: '', a: '', img: '', clues: null })) }, extra || {});
    return {
      title: 'Нова гра', subtitle: '', logo: '', intro: '', prizes: [], cards,
      teams: [1, 2, 3, 4].map(i => ({ name: 'Команда ' + i, color: PALETTE[i - 1], img: '', members: [], pastor: '', video: '', pastorImg: '' })),
      cats: ['Категорія 1', 'Категорія 2', 'Категорія 3', 'Категорія 4', 'Категорія 5', 'Категорія 6', 'Категорія 7', 'Категорія 8', 'Категорія 9'].map(n => cat(n)).concat([cat('Аукціон', { auction: true, mystery: true, hidePts: true })])
    };
  }
  let GID = '';
  async function openGame(id) {
    const rec = await getGame(id);
    if (!rec) return false;
    const assets = await loadMedia(id);
    for (const u of urls.values()) if (u) URL.revokeObjectURL(u);
    GID = id; G = validateGame(rec.game); pack = assets; urls = new Map();
    return true;
  }
  async function saveGame() {
    const id = GID;
    const game = structuredClone({ ...G, libraryId: id });
    const rec = (await getGame(id)) || { id };
    rec.game = game; rec.name = game.title + (game.subtitle ? ' · ' + game.subtitle : ''); rec.updated = Date.now();
    await putGame(rec);
  }

  // ================================================================ lamp I/O
  let lamp = null, rev = 0, online = false, scoring = false;
  async function call(method, route, body, type) {
    const r = await fetch('/arena/og/api/' + route, { method, body, cache: 'no-store', credentials: 'same-origin', headers: { 'X-BrainRing': '1', 'Content-Type': type || 'application/x-www-form-urlencoded' } });
    if (r.status === 401) throw Object.assign(Error('auth'), { auth: true });
    return r.json();
  }
  const form = o => Object.entries(o).map(([k, v]) => k + '=' + encodeURIComponent(v)).join('&');
  async function cmd(op, args) {
    try {
      requestEpoch++;
      const r = await call('POST', 'cmd', form(Object.assign({ op }, args || {})));
      requestEpoch++;
      if (r?.state) await takeLamp(r.state);
      if (!r || r.res !== 'ok') toast('Лампа не прийняла дію');
      return r && r.res === 'ok';
    } catch (e) { if (e.auth) location.reload(); toast('Немає зв’язку з лампою'); return false; }
  }

  // ================================================================== state
  const fresh = () => ({
    v: 2, screen: 'title', page: 0, used: [], hist: {}, q: null, over: null, revealed: [],
    fx: { shield: 0, guard: null, double: [], second: [] }, cards: { vp: [], pastor: [], shop: [] },
    bets: {}, res: {}, award: {}, scores: false, present: null, dice: null, finale: null, prize: false, video: null, last: null, seq: 1, game: GID
  });
  let S = fresh();
  let saving = false, dirty = false, saveTimer = 0;
  let saveSettled = Promise.resolve(), scoreAwaitingState = false;
  function commit() { S.seq++; dirty = true; renderOp(); save(); }
  async function save() {
    clearTimeout(saveTimer);
    if (HALL || saving || !dirty || !lamp?.active) return;
    saving = true; dirty = false;
    let settled;
    saveSettled = new Promise(done => { settled = done; });
    const body = JSON.stringify(S), expected = rev;
    let retry = false;
    try {
      const r = await call('POST', 'doc?rev=' + expected, body, 'application/json');
      if (r.res === 'ok') {
        await takeLamp(r.state, true);
      } else if (r.res === 'stale' && r.state) {
        // The lamp's newer revision wins. Do not replay a stale document on it.
        dirty = false;
        S = r.state.doc?.v === 2 ? r.state.doc : fresh();
        rev = r.state.rev;
        await takeLamp(r.state, true);
        if (S.game && S.game !== GID) await showOperator(r.state);
        toast('Стан змінився на іншому пульті. Показано стан лампи.');
      } else {
        dirty = false;
        toast('Лампа не зберегла стан');
      }
    } catch (e) {
      if (e.auth) { location.reload(); return; }
      dirty = true; retry = true;
    } finally {
      saving = false;
      settled();
      if (dirty) saveTimer = setTimeout(save, retry ? 1500 : 0);
    }
  }

  async function scoredUpdate(deltas, apply) {
    if (scoring || scoreAwaitingState) return;
    scoring = true;
    try {
      if (!lamp?.scoreDoc) {
        // Older lamps have no combined write. Keep their existing protocol.
        if (Object.keys(deltas).length && !await cmd('score', deltas)) return;
        if (apply) { apply(S); commit(); }
        return;
      }
      const original = S;
      await saveSettled;
      if (dirty) await save();
      if (saving || dirty || S !== original || !online) {
        toast('Зачекайте, доки пульт звірить стан лампи');
        return;
      }
      const next = structuredClone(S);
      if (apply) apply(next);
      next.seq++;
      const query = form({ rev, score: 1, ...deltas });
      requestEpoch++;
      try {
        const r = await call('POST', 'doc?' + query, JSON.stringify(next), 'application/json');
        if (!r?.state) throw Error('missing score state');
        if (r.res === 'ok' || r.res === 'stale') {
          S = r.state.doc?.v === 2 ? r.state.doc : fresh();
          if (S.game && S.game !== GID) {
            await takeLamp(r.state, true);
            await showOperator(r.state);
          } else await takeLamp(r.state, true);
          if (r.res === 'stale') toast('Стан змінився. Показано стан лампи.');
        } else toast('Лампа не прийняла нарахування');
      } catch (error) {
        // The lamp may have applied it. Reconcile by reading its document
        // after reconnecting. Never resubmit an unconfirmed score change.
        scoreAwaitingState = true;
        online = false;
        toast('Звіряємо нарахування після відновлення зв’язку');
      } finally { requestEpoch++; }
    } finally { scoring = false; renderOp(); }
  }

  const T = i => G?.teams[i - 1];
  const teamIds = () => G.teams.map((_, i) => i + 1);
  const color = t => (lamp && lamp.teams[t - 1] && lamp.teams[t - 1].color) || T(t)?.color || PALETTE[0];
  const score = t => (lamp && lamp.teams[t - 1]) ? lamp.teams[t - 1].score : 0;
  const cellId = (c, i) => c * 4 + i;
  const pages = () => Math.ceil(G.cats.length / 5);
  const pageCats = p => G.cats.map((c, i) => i).slice(p * 5, p * 5 + 5);
  const curQ = () => S.q ? G.cats[S.q.c]?.qs[S.q.i] : null;
  const curCat = () => S.q ? G.cats[S.q.c] : null;
  const pts = q => q.pts === '?' || isNaN(Number(q.pts)) ? 100 : Number(q.pts);
  const cardInfo = n => G.cards.find(c => c.n === n) || { n, icon: '🃏', title: 'Карта ' + n, desc: '' };
  const isPh = (...p) => lamp && p.includes(lamp.phase);
  const questionIsCurrent = () => !!(S.q && lamp?.qid === S.q.id);
  const answering = () => questionIsCurrent() && isPh(3, 6) && T(lamp.team) ? lamp.team : 0;
  const clock = { until: 0, left: 0 };
  let lastTimedOut = 0;
  function syncClock(state, previous) {
    if (state.phase === 4 && previous?.phase === 2 && previous.qid === state.qid && clock.until <= performance.now() + 350) lastTimedOut = state.qid;
    if (state.phase === 2) lastTimedOut = 0;
    if (state.phase !== 2) { clock.left = 0; return; }
    const left = Math.max(0, state.left);
    const now = performance.now();
    const same = previous?.phase === 2 && state.qid === previous.qid && left <= previous.left + 250;
    clock.left = same ? Math.min(clock.left, left) : left;
    clock.until = now + clock.left;
  }
  function paintClock() {
    if (!online || !questionIsCurrent() || !isPh(2) || S.q.reveal) return;
    clock.left = Math.max(0, clock.until - performance.now());
    const seconds = Math.ceil(clock.left / 1000);
    if (HALL) {
      const ring = $('#qfoot .ring');
      if (!ring) return;
      ring.querySelector('.num').textContent = seconds;
      ring.querySelector('.bar').setAttribute('stroke-dashoffset', 2 * Math.PI * 63 * (1 - Math.min(1, clock.left / ((lamp.window || 30) * 1000))));
      ring.classList.toggle('low', seconds <= 5);
    } else if (view === 'game' && $('#lampsec')) $('#lampsec').textContent = seconds;
  }
  setInterval(paintClock, 55);
  function blockedMask() {
    let m = 0;
    if (S.fx.shield) teamIds().forEach(t => { if (t !== S.fx.shield) m |= 1 << (t - 1); });
    if (S.fx.guard && S.fx.guard.left > 0) m |= 1 << (S.fx.guard.t - 1);
    return m;
  }
  const freshId = () => (Date.now() % 2000000000) || 1;

  // ================================================================ actions
  let startingQuestion = false, closingQuestion = false;
  const A = {
    screen(s) { S.screen = s; S.over = null; if (s !== 'finale') S.finale = null; commit(); },
    page(p) { S.page = p; if (S.screen !== 'board') S.screen = 'board'; commit(); },
    cell(c, i) {
      const cat = G.cats[c], id = cellId(c, i);
      if (S.used.includes(id)) { menu('used', { c, i }); return; }
      if (cat.auction && !S.revealed.includes(c)) { S.revealed.push(c); S.over = { k: 'auction' }; S.screen = 'board'; commit(); return; }
      if (startingQuestion) return;
      const previous = S.q, oldAwards = S.award, oldResults = S.res;
      S.used.push(id);
      S.q = { c, i, clue: 0, reveal: false, id: freshId() };
      S.award = {}; S.res = {};
      if (cat.auction) { S.bets = {}; S.screen = 'stakes'; S.over = null; commit(); return; }
      const attempted = S.q.id;
      A.startQuestion().then(ok => {
        if (ok || S.q?.id !== attempted) return;
        S.used = S.used.filter(value => value !== id);
        S.q = previous; S.award = oldAwards; S.res = oldResults;
        renderOp();
      });
    },
    async startQuestion() {
      if (startingQuestion || !S.q) return;
      startingQuestion = true;
      const id = S.q.id;
      try {
        if (!await cmd('question', { q: id, blocked: blockedMask() }) || S.q?.id !== id) return false;
        A.showQuestion();
        return true;
      } finally { startingQuestion = false; }
    },
    showQuestion() {
      // The lamp accepted the question; consume the applied cards once.
      S.fx.shield = 0;
      if (S.fx.guard && S.fx.guard.left > 0) { S.fx.guard.left--; if (!S.fx.guard.left) S.fx.guard = null; }
      S.screen = 'question'; S.over = null;
      commit();
    },
    reopen(c, i) { S.used = S.used.filter(x => x !== cellId(c, i)); delete S.hist[cellId(c, i)]; closeMenu(); A.cell(c, i); },
    clue() { const q = curQ(); if (q && q.clues && S.q.clue < q.clues.length - 1) { S.q.clue++; commit(); } },
    arm() { cmd('arm', { s: 30 }); },
    async wrong() {
      if (!answering() || !online || closingQuestion) return;
      closingQuestion = true;
      try { await cmd('wrong', Number.isInteger(lamp.generation) ? { g: lamp.generation } : undefined); }
      finally { closingQuestion = false; }
    },
    again(t) { S.fx.second = S.fx.second.filter(x => x !== t); cmd('again', { t }); commit(); },
    async reveal() {
      if (!curQ() || S.q.reveal || closingQuestion) return;
      closingQuestion = true;
      const q = S.q;
      try {
        if (!await cmd('stop') || S.q !== q) return;
        const t = questionIsCurrent() && T(lamp.team) && isPh(3, 6, 4) ? lamp.team : 0;
        S.q.reveal = true;
        if (t && !curCat().auction && !S.award[t]) S.award[t] = pts(curQ());
        commit();
      } finally { closingQuestion = false; }
    },
    award(t, v) { S.award[t] = S.award[t] === v ? 0 : v; commit(); },
    res(t, v) { S.res[t] = S.res[t] === v ? 0 : v; commit(); },
    bet(t, v) { S.bets[t] = Math.max(0, parseInt(v, 10) || 0); dirty = true; S.seq++; save(); },
    score() {
      if (!curQ() || !S.q.reveal) return;
      const auction = curCat().auction, deltas = {}, shown = {}, doubled = [];
      for (const t of teamIds()) {
        let v = auction ? (S.res[t] === 1 ? S.bets[t] || 0 : S.res[t] === -1 ? -(S.bets[t] || 0) : 0) : (S.award[t] || 0);
        if (v > 0 && S.fx.double.includes(t)) { v *= 2; doubled.push(t); }
        if (v) { deltas['d' + t] = v; shown[t] = v; }
      }
      const cell = cellId(S.q.c, S.q.i);
      return scoredUpdate(deltas, next => {
        next.fx.double = next.fx.double.filter(t => !doubled.includes(t));
        next.hist[cell] = shown;
        next.last = { s: Date.now(), d: shown };
        next.q = null; next.screen = 'board'; next.award = {}; next.res = {};
      });
    },
    async back() {
      if (closingQuestion || scoring) return;
      closingQuestion = true;
      const q = S.q;
      try {
        if (await cmd('stop') && S.q === q) {
          S.q = null; S.screen = 'board'; S.over = null; commit();
        }
      } finally { closingQuestion = false; }
    },
    card(t, n, target) {
      if (!S.cards.vp.includes(t)) S.cards.vp.push(t);
      if (n === 1) S.fx.shield = t;
      if (n === 2 && target) S.fx.guard = { t: target, left: 2, by: t };
      if (n === 3 && !S.fx.double.includes(t)) S.fx.double.push(t);
      if (n === 4 && !S.fx.second.includes(t)) S.fx.second.push(t);
      S.over = { k: 'card', n, t, target: target || 0, s: Date.now() };
      // A card played while the question is still being read applies to it now.
      if (S.q && S.screen === 'question' && isPh(0) && (n === 1 || n === 2)) {
        const blocked = blockedMask(); if (n === 1) S.fx.shield = 0; if (n === 2) S.fx.guard.left--;
        S.q.id = freshId(); cmd('question', { q: S.q.id, blocked });
      }
      closeMenu(); commit();
    },
    pastor(t) { if (!S.cards.pastor.includes(t)) S.cards.pastor.push(t); S.over = { k: 'pastor', t }; commit(); },
    shop(t) {
      if (S.cards.shop.includes(t)) return;
      return scoredUpdate({ ['d' + t]: -300 }, next => {
        next.cards.shop.push(t);
        next.last = { s: Date.now(), d: { [t]: -300 } };
      });
    },
    adjust(t, d) { return scoredUpdate({ ['d' + t]: d }); },
    over(k) { S.over = S.over && S.over.k === k ? null : { k }; commit(); },
    close() { S.over = null; commit(); },
    dice() { S.over = { k: 'dice', a: 1 + Math.floor(Math.random() * 6), b: 1 + Math.floor(Math.random() * 6), s: Date.now() }; commit(); },
    present(t) { const tm = T(t); S.screen = 'present'; S.over = null; S.present = { t, video: !!(tm.video && media(tm.video)), s: Date.now() }; commit(); },
    presentCard() { if (S.present) { S.present.video = false; commit(); } },
    presentAll() { S.screen = 'present'; S.present = { all: true, s: Date.now() }; commit(); },
    intro() { S.screen = 'video'; S.video = { src: G.intro, s: Date.now() }; commit(); },
    scores() { S.screen = S.screen === 'chart' ? (S.q ? 'question' : 'board') : 'chart'; S.over = null; commit(); },
    finale() { S.screen = 'finale'; S.over = null; S.finale = { stage: 'ask' }; commit(); },
    finaleRun() { S.finale = { stage: 'run', s: Date.now() }; commit(); },
    prize() { S.screen = 'prize'; S.prize = false; commit(); },
    prizeOpen() { S.prize = true; commit(); },
    toggleScores() { S.scores = !S.scores; commit(); },
    async newGame() {
      if (saving || dirty || !confirm('Скинути рахунок і відкрити нову гру?')) return;
      closeMenu();
      if (await cmd('reset') && await cmd('teams', teamArgs())) { S = fresh(); commit(); }
    },
    async exitMode() {
      if (saving || dirty || !online) { toast('Зачекайте, доки лампа збереже стан'); return; }
      if (!confirm('Вийти з режиму «Покоління 12–18»?')) return;
      try {
        const r = await call('POST', 'cmd', form({op:'exit'}));
        if (r.res === 'ok' && !r.state?.active) { location.reload(); return; }
        if (r.res !== 'pending') { toast('Лампа не вийшла з режиму'); return; }
        for (let i = 0; i < 16; ++i) {
          await new Promise(done => setTimeout(done, 500));
          const current = await call('GET', 'state');
          if (current.state && !current.state.active) { location.reload(); return; }
        }
        toast('Вихід ще не підтверджено. Перевірте стан лампи.');
      } catch (e) { toast('Не вдалося перевірити вихід із режиму'); }
    }
  };
  function teamArgs() { const a = { n: G.teams.length }; G.teams.forEach((t, i) => a['n' + (i + 1)] = t.name.replace(/[^\p{L}\p{N}\s.,!?'"«»()-]/gu, '').trim().slice(0, 60) || 'Команда ' + (i + 1)); return a; }

  // ============================================================ HALL SCREEN
  let H = {};
  function hallShell() {
    app.innerHTML = `<div class="hall"><div class="stage" id="stage">
      <div class="bgimg" id="bg"></div><div class="hall-team-ambient" aria-hidden="true"></div>
      <section class="layer title" id="L-title"></section>
      <section class="layer board" id="L-board"><div class="brand" id="brand"></div><div class="grid" id="grid"></div><div class="teams" id="strip-b"></div></section>
      <section class="layer question" id="L-question"><div class="qhead" id="qhead"></div><div class="qbody" id="qbody"></div><div class="qfoot" id="qfoot"></div><div class="teams" id="strip-q"></div><div class="answer" id="answer"></div></section>
      <section class="layer" id="L-stakes" style="align-items:center;justify-content:center"></section>
      <section class="layer" id="L-chart" style="align-items:center;justify-content:center"></section>
      <section class="layer" id="L-finale" style="align-items:center;justify-content:center"></section>
      <section class="layer" id="L-prize" style="align-items:center;justify-content:center"></section>
      <section class="layer" id="L-present" style="align-items:center;justify-content:center"></section>
      <section class="layer" id="L-video" style="padding:0"></section>
      <div class="over" id="over"></div>
      <div class="flash" id="flash"></div>
    </div></div>`;
    const fit = () => { const stage = $('#stage'); if (!stage) return; const s = Math.min(innerWidth / 1920, innerHeight / 1080); stage.style.transform = `translate(-50%,-50%) scale(${s})`; };
    window.onresize = fit; fit();
    if (G.logo) $('#bg').style.backgroundImage = `url("${media(G.logo)}")`;
    // video sound needs one click/keypress on the hall window in most browsers
    const unlock = () => { for (const v of document.querySelectorAll('video')) { v.muted = false; v.play().catch(() => { }); } };
    app.onclick = unlock; window.onkeydown = unlock;
  }
  function once(key, name, fn) { if (H[name] !== key) { H[name] = key; fn(); } }
  function layer(name) { for (const e of document.querySelectorAll('.layer')) e.classList.toggle('on', e.id === 'L-' + name); }

  function stripHTML() {
    return teamIds().map(t => {
      const fx = [];
      if (S.fx.double.includes(t)) fx.push('<span>⚡ ×2</span>');
      if (S.fx.second.includes(t)) fx.push('<span>🔄 шанс</span>');
      if (S.fx.shield === t) fx.push('<span>🛡 щит</span>');
      if (S.fx.guard && S.fx.guard.t === t) fx.push(`<span class="block">⛔ варта ${S.fx.guard.left}</span>`);
      const fs = questionIsCurrent() && S.screen === 'question' && (lamp.falseStarts & (1 << (t - 1)));
      const out = questionIsCurrent() && S.screen === 'question' && (lamp.blocked & (1 << (t - 1)));
      const sc = S.scores ? score(t) : '?';
      return `<div class="team" ${out ? 'data-out' : ''} style="--c:${color(t)}">
        ${fs ? '<div class="tag">фальстарт</div>' : out ? '<div class="tag">заблоковано</div>' : ''}
        <div style="flex:1"><div class="nm">${esc(T(t).name)}</div>${fx.length ? `<div class="fx" style="margin-top:8px">${fx.join('')}</div>` : ''}</div>
        <div class="sc ${S.scores ? '' : 'secret'}">${sc}</div></div>`;
    }).join('');
  }
  function paintStrip(el, live = 0) {
    el.style.gridTemplateColumns = 'repeat(' + G.teams.length + ',1fr)';
    const html = stripHTML();
    if (el.dataset.h !== html) { el.innerHTML = html; el.dataset.h = html; }
    [...el.children].forEach((card, index) => {
      const current = index + 1 === live;
      card.classList.toggle('live', current);
      card.classList.toggle('out', card.hasAttribute('data-out') && !current);
    });
  }
  function renderHall() {
    if (!G) return;
    const scr = S.screen === 'question' && !curQ() ? 'board' : S.screen;
    const L = { title: 'title', board: 'board', question: 'question', stakes: 'stakes', chart: 'chart', finale: 'finale', prize: 'prize', present: 'present', video: 'video' }[scr] || 'title';
    layer(L);
    const answeringInHall = online && L === 'question' && S.q && !S.q.reveal ? answering() : 0;
    const stage = $('#stage');
    stage.classList.toggle('many-teams', G.teams.length > 5);
    if (answeringInHall && T(answeringInHall)) stage.style.setProperty('--hall-team-color', color(answeringInHall));
    stage.classList.toggle('has-live-answer', !!(answeringInHall && T(answeringInHall)));
    once(G.title + G.subtitle, 'title', () => {
      $('#L-title').innerHTML = `${G.logo ? `<div class="logo" style="background-image:url('${media(G.logo)}')"></div>` : ''}<h1>${esc(G.title)}</h1>${G.subtitle ? `<h2>${esc(G.subtitle)}</h2>` : ''}`;
    });
    // ----- board
    if (L === 'board') {
      const cats = pageCats(S.page);
      once(JSON.stringify([S.page, S.used, S.hist, S.revealed, lamp && lamp.teams.map(t => t.color), S.q && S.q.c]), 'board', () => {
        $('#brand').innerHTML = `<div class="t">${esc(G.title)}</div>${G.subtitle ? `<div class="s">${esc(G.subtitle)}</div>` : ''}<div class="round">РАУНД ${S.page + 1}</div>`;
        const grid = $('#grid');
        grid.style.gridTemplateColumns = `repeat(${cats.length},1fr)`;
        grid.style.gridTemplateRows = '110px repeat(4,1fr)';
        let h = cats.map(c => { const cat = G.cats[c]; const hide = cat.auction && !S.revealed.includes(c); return `<div class="cat ${hide ? 'mystery' : ''}">${hide ? '?' : esc(cat.name)}</div>`; }).join('');
        for (let r = 0; r < 4; r++) h += cats.map(c => {
          const cat = G.cats[c], q = cat.qs[r]; if (!q) return '<div></div>';
          const id = cellId(c, r), used = S.used.includes(id), hist = S.hist[id] || {};
          const dots = Object.keys(hist).filter(t => hist[t] > 0).map(t => `<i style="background:${color(+t)}"></i>`).join('');
          return `<div class="tile ${used ? 'used' : ''}">${used ? '' : cat.mystery || q.pts === '?' ? '?' : esc(q.pts)}${dots ? `<div class="dots">${dots}</div>` : ''}</div>`;
        }).join('');
        grid.innerHTML = h;
      });
      paintStrip($('#strip-b'));
      deltas('#strip-b');
    }
    // ----- question
    if (L === 'question' && S.q) {
      const cat = curCat(), q = curQ();
      once(JSON.stringify([S.q.c, S.q.i, S.q.id]), 'qhead', () => {
        const points = Number(q.pts);
        const visible = !cat.hidePts && !cat.auction && q.pts !== '' && q.pts !== null && Number.isFinite(points);
        const n = Math.abs(points), tail = n % 100, one = n % 10;
        const unit = !Number.isInteger(n) || (tail >= 11 && tail <= 14) ? 'балів' : one === 1 ? 'бал' : one >= 2 && one <= 4 ? 'бали' : 'балів';
        const label = visible ? cat.name + ' · ' + q.pts + ' ' + unit : cat.name;
        $('#qhead').innerHTML = `<span class="question-meta">${esc(label)}</span><span class="question-caption">Поточне питання</span>`;
      });
      once(JSON.stringify([S.q.c, S.q.i, S.q.clue]), 'qbody', () => {
        let h = '';
        if (q.clues) h = `<div class="clues">${q.clues.slice(0, S.q.clue + 1).map((c, k) => { const m = /^(\d+)\s*:\s*/.exec(c); return `<div class="clue ${k < S.q.clue ? 'dim' : ''}">${m ? `<b>${m[1]}</b>` : ''}<span>${rich(m ? c.slice(m[0].length) : c)}</span></div>`; }).join('')}</div>`;
        else if (q.img) h = `<div class="qmedia"><img class="qimg" src="${media(q.img)}" alt=""></div>${strip(q.q) ? `<div class="qtext small" style="max-width:700px">${rich(q.q)}</div>` : ''}`;
        else h = `<div class="qtext ${strip(q.q).length > 140 ? 'small' : ''}">${rich(q.q)}</div>`;
        $('#qbody').innerHTML = h;
      });
      // timer ring / who answers
      const live = S.q.reveal || !online ? 0 : answering();
      const answeringTeam = live && T(live);
      $('#L-question').classList.toggle('team-answering', !!answeringTeam);
      $('#L-question').classList.toggle('compact-question', !q.clues && !q.img && strip(q.q).length <= 62 && (!answeringTeam || answeringTeam.name.length <= 20) && !/<br|\n/i.test(q.q || ''));
      let foot;
      if (answeringTeam) foot = `<div class="hall-answering" style="--team-color:${color(live)}"><span class="hall-answering-label">Відповідає:</span><strong class="hall-answering-name">${esc(answeringTeam.name)}</strong></div>`;
      else {
        const ready = questionIsCurrent();
        const open = ready && isPh(2);
        const ended = ready && isPh(4);
        if (!online) foot = '<div class="status">Немає зв’язку з лампою</div>';
        else if (open) {
          const C = 2 * Math.PI * 63;
          foot = `<div class="ring"><svg viewBox="0 0 150 150" aria-hidden="true"><circle class="track" cx="75" cy="75" r="63"/><circle class="bar" cx="75" cy="75" r="63" stroke-dasharray="${C}"/></svg><div class="num"></div></div><div class="status go">Тисніть кнопки!</div>`;
        } else foot = `<div class="status">${ended ? (lastTimedOut === S.q.id ? 'Час вийшов' : 'Кнопки закриті') : 'Слухайте питання'}</div>`;
      }
      const qf = $('#qfoot');
      if (qf.dataset.h !== foot) { qf.innerHTML = foot; qf.dataset.h = foot; }
      paintClock();
      paintStrip($('#strip-q'), live);
      const an = $('#answer');
      once(String(S.q.reveal) + S.q.id, 'ans', () => { an.innerHTML = S.q.reveal ? `<div class="lbl">Правильна відповідь</div><div class="txt">${rich(q.a)}</div>` : ''; an.classList.toggle('on', !!S.q.reveal); $('#L-question').classList.toggle('revealed', !!S.q.reveal); });
    }
    // ----- auction stakes
    if (L === 'stakes') {
      const html = `<div class="bigtitle">Ставки</div><div class="stakesbox" style="--n:${G.teams.length}">${teamIds().map(t => `<div class="stake ${S.bets[t] > 0 ? 'ok' : ''}" style="--c:${color(t)}"><div class="nm" style="color:${color(t)}">${esc(T(t).name)}</div><div class="st">${S.bets[t] > 0 ? '✓ ставку прийнято' : 'очікуємо ставку…'}</div></div>`).join('')}</div>`;
      once(html, 'stakes', () => $('#L-stakes').innerHTML = html);
    }
    if (L === 'chart') once('c' + S.seq + JSON.stringify(lamp && lamp.teams.map(t => t.score)), 'chart', () => bars('#L-chart', false));
    if (L === 'finale') once(JSON.stringify(S.finale), 'finale', finaleHall);
    else if (H.finale) {
      finaleTimers.forEach(clearTimeout); finaleTimers = []; H.finale = '';
      $('#stage').querySelectorAll('.conf').forEach(particle => particle.remove());
    }
    if (L === 'prize') once('p' + S.prize, 'prize', () => {
      const cur = $('#L-prize .prizes');
      if (cur && S.prize) { cur.querySelectorAll('.prize').forEach(p => p.classList.add('open')); return; }
      $('#L-prize').innerHTML = `<div class="bigtitle">Приз</div><div class="prizes">${(G.prizes.length ? G.prizes : ['']).map(p => `<div class="prize ${S.prize ? 'open' : ''}">${p ? `<img src="${media(p)}" alt="">` : ''}<div class="q">?</div></div>`).join('')}</div>`;
    });
    if (L === 'present') once(JSON.stringify(S.present), 'present', presentHall);
    if (L === 'video') once(JSON.stringify(S.video), 'video', () => {
      $('#L-video').innerHTML = S.video && S.video.src && media(S.video.src) ? `<video class="full" src="${media(S.video.src)}" autoplay playsinline></video>` : '';
      const v = $('#L-video video'); if (v) v.play().catch(() => { v.muted = true; v.play().catch(() => { }); });
    });
    if (L !== 'video') { const v = $('#L-video video'); if (v) { v.pause(); $('#L-video').innerHTML = ''; H.video = ''; } }
    if (L !== 'present') { const v = $('#L-present video'); if (v) { v.pause(); $('#L-present').innerHTML = ''; H.present = ''; } }
    overHall();
    flashHall();
  }
  function deltas(sel) {
    if (!S.last || H.last === S.last.s) return;
    H.last = S.last.s;
    if (Date.now() - S.last.s > 8000 || !S.scores) return;
    const boxes = document.querySelectorAll(sel + ' .team');
    for (const t in S.last.d) { const b = boxes[t - 1]; if (!b) continue; const v = S.last.d[t]; const e = document.createElement('div'); e.className = 'delta ' + (v > 0 ? 'p' : 'm'); e.textContent = (v > 0 ? '+' : '') + v; b.appendChild(e); setTimeout(() => e.remove(), 2700); }
  }
  function bars(sel, finale) {
    const sc = teamIds().map(score), max = Math.max(500, ...sc);
    $(sel).innerHTML = `${finale ? '<div class="winner" id="winner"></div>' : '<div class="bigtitle" style="margin-bottom:30px">Рахунок</div>'}
      <div class="chart">${teamIds().map(t => `<div class="bar" style="--c:${color(t)}"><div class="v">${finale ? '?' : score(t)}</div><div class="tube"><div class="fill"></div></div><div class="n">${esc(T(t).name)}</div></div>`).join('')}</div>`;
    if (!finale) requestAnimationFrame(() => setTimeout(() => document.querySelectorAll(sel + ' .fill').forEach((f, i) => f.style.height = Math.max(4, sc[i] / max * 100) + '%'), 60));
  }
  let finaleTimers = [];
  function finaleHall() {
    finaleTimers.forEach(clearTimeout); finaleTimers = [];
    const box = $('#L-finale');
    if (!S.finale || S.finale.stage === 'ask') {
      box.innerHTML = `<div class="bigtitle" style="font-size:130px;margin:0">Хто переможець?</div>`; return;
    }
    bars('#L-finale', true);
    const sc = teamIds().map(score), max = Math.max(500, ...sc), best = Math.max(...sc);
    const fills = [...box.querySelectorAll('.fill')], vals = [...box.querySelectorAll('.v')];
    const el = Date.now() - S.finale.s;
    const at = (ms, f) => finaleTimers.push(setTimeout(f, Math.max(0, ms - el)));
    // suspense: every tube rises to the same height, then the real result
    at(100, () => fills.forEach(f => { f.style.transition = 'height 9s linear'; f.style.height = '70%'; }));
    at(9500, () => fills.forEach((f, i) => { f.style.transition = 'height 3s ease-in-out'; f.style.height = Math.max(4, sc[i] / max * 100) + '%'; vals[i].textContent = sc[i]; }));
    at(12800, () => {
      const winners = teamIds().filter(t => score(t) === best);
      box.querySelectorAll('.bar').forEach((b, i) => b.classList.toggle('win', sc[i] === best));
      const w = $('#winner'); w.textContent = '🏆 ' + winners.map(t => T(t).name).join(' та ') + ' 🏆'; w.classList.add('on');
      for (let k = 0; k < 14; k++) at(12800 + k * 700, confetti);
    });
  }
  function confetti() {
    const st = $('#stage');
    if (!st || S.screen !== 'finale' || matchMedia('(prefers-reduced-motion: reduce)').matches) return;
    const cs = ['#ffb703', '#fb8500', '#3ccfe0', '#2ec27e', '#e63946', '#a855ff', '#fff'];
    for (let i = 0; i < 70; i++) { const c = document.createElement('i'); c.className = 'conf'; c.style.left = Math.random() * 1920 + 'px'; c.style.background = cs[i % cs.length]; c.style.animationDuration = 2.5 + Math.random() * 3 + 's'; c.style.animationDelay = Math.random() * 1.2 + 's'; st.appendChild(c); setTimeout(() => c.remove(), 7000); }
  }
  function presentHall() {
    const box = $('#L-present'), p = S.present;
    if (!p) { box.innerHTML = ''; return; }
    if (p.all) {
      box.innerHTML = `<div class="bigtitle" style="font-size:70px;margin-bottom:40px">Усі команди вітають вас!</div><div class="allteams">${teamIds().map(t => { const tm = T(t), cap = tm.members.find(m => m.captain); return `<div class="m" style="--c:${color(t)}">${tm.img ? `<img src="${media(tm.img)}" alt="">` : ''}<div><b>${esc(tm.name)}</b>${cap ? `<span>Капітан: ${esc(cap.name)}</span><br>` : ''}${tm.pastor ? `<span>${esc(tm.pastor)}</span>` : ''}</div></div>`; }).join('')}</div>`;
      return;
    }
    const tm = T(p.t);
    if (!tm) { box.innerHTML = ''; return; }
    const card = () => {
      box.innerHTML = `<div class="present" style="--c:${color(p.t)}">${tm.img ? `<img src="${media(tm.img)}" alt="">` : '<div></div>'}<div class="roster"><h3>${esc(tm.name)}</h3><ul>${tm.members.map(m => `<li class="${m.captain ? 'captain' : ''}">${esc(m.name)}${m.captain ? ' · капітан' : ''}</li>`).join('')}</ul>${tm.pastor ? `<p>${esc(tm.pastor)}</p>` : ''}</div></div>`;
    };
    if (p.video && media(tm.video)) {
      box.style.padding = '0';
      box.innerHTML = `<video class="full" src="${media(tm.video)}" autoplay playsinline></video>`;
      const v = box.querySelector('video'); v.play().catch(() => { v.muted = true; v.play().catch(() => { }); });
      v.onended = () => { if (v.isConnected) { box.style.padding = ''; card(); } };
    } else { box.style.padding = ''; card(); }
  }
  function overHall() {
    const o = S.over, box = $('#over');
    const key = JSON.stringify(o);
    if (H.over === key) return; H.over = key;
    box.classList.toggle('on', !!o);
    if (!o) { setTimeout(() => { if (!S.over) box.innerHTML = ''; }, 400); return; }
    if (o.k === 'card') {
      const c = cardInfo(o.n);
      box.innerHTML = `<div class="acard"><div class="who">${o.t ? esc(T(o.t)?.name) : ''}</div><div class="no">КАРТА №${o.n}</div><div class="ic">${esc(c.icon)}</div><div class="ttl">${esc(c.title)}</div><div class="ds">${esc(c.desc)}</div>${o.target ? `<div class="tg">⛔ ${esc(T(o.target)?.name)}</div>` : ''}</div>`;
    } else if (o.k === 'pastor') {
      const img = T(o.t)?.pastorImg;
      box.innerHTML = `<div class="pastor">${img && media(img) ? `<img src="${media(img)}" alt="">` : `<div class="acard"><div class="ic">🙏</div><div class="ttl">Підказка наставника</div><div class="ds">${esc(T(o.t)?.name)}</div></div>`}</div>`;
    } else if (o.k === 'dice') {
      const face = n => { const pos = { 1: [4], 2: [0, 8], 3: [0, 4, 8], 4: [0, 2, 6, 8], 5: [0, 2, 4, 6, 8], 6: [0, 2, 3, 5, 6, 8] }[n]; let h = ''; for (let k = 0; k < 9; k++) h += pos.includes(k) ? `<i class="${n === 1 ? 'r' : ''}"></i>` : '<span></span>'; return `<div class="face f${n}">${h}</div>`; };
      const die = () => `<div class="die">${[1, 2, 3, 4, 5, 6].map(face).join('')}</div>`;
      box.innerHTML = `<div class="dice">${die()}${die()}</div>`;
      const rot = { 1: [0, 0], 2: [-90, 0], 3: [0, -90], 4: [0, 90], 5: [90, 0], 6: [180, 0] };
      const ds = box.querySelectorAll('.die');
      requestAnimationFrame(() => setTimeout(() => [o.a, o.b].forEach((v, i) => { ds[i].style.transform = `rotateX(${1440 + rot[v][0]}deg) rotateY(${1440 + rot[v][1]}deg)`; }), 50));
    } else if (o.k === 'shop') {
      box.innerHTML = `<div style="text-align:center"><div class="bigtitle" style="font-size:80px;margin-bottom:40px">Arena Cards · 300</div><div style="display:flex;gap:30px">${G.cards.map(c => `<div class="acard" style="width:400px;padding:36px 26px;animation-delay:${c.n * 0.08}s"><div class="no">КАРТА №${c.n}</div><div class="ic" style="font-size:100px">${esc(c.icon)}</div><div class="ttl" style="font-size:36px">${esc(c.title)}</div><div class="ds" style="font-size:24px">${esc(c.desc)}</div></div>`).join('')}</div></div>`;
    } else if (o.k === 'auction') {
      box.innerHTML = `<div class="acard" style="width:900px"><div class="ic">🏛️</div><div class="ttl" style="font-size:90px">Аукціон</div><div class="ds">Кожна команда робить ставку зі своїх балів</div></div>`;
    }
  }
  let lastFalseStart = '', flashTimer = 0;
  function flashHall() {
    const f = $('#flash');
    if (S.screen !== 'question' || !S.q || S.q.reveal || answering()) {
      clearTimeout(flashTimer);
      f.classList.remove('on');
      return;
    }
    const cue = online && questionIsCurrent() && lamp.cue;
    const team = cue && T(cue);
    if (!team) return;
    const key = 'f' + cue + '_' + lamp.qid + '_' + lamp.falseStarts;
    if (key === lastFalseStart) return;
    lastFalseStart = key;
    f.innerHTML = 'Фальстарт<br><span style="font-size:90px">' + esc(team.name) + '</span>';
    f.style.textShadow = '0 0 50px #e63946,0 0 120px #e63946';
    f.style.background = 'radial-gradient(circle,#e6394655,transparent 65%)';
    f.classList.add('on'); clearTimeout(flashTimer); flashTimer = setTimeout(() => f.classList.remove('on'), 1400);
  }

  // =========================================================== OPERATOR
  let opKey = '', menuState = null, opBound = false;
  function opShell() {
    app.innerHTML = `<div class="op">
      <div class="top"><span class="dot" id="dot"></span><span class="t">${esc(G.title)}</span><span class="s">${esc(G.subtitle)}</span><span class="sp"></span>
        <span class="onair" id="onair"></span>
        <button class="btn sm teal" data-a="hallwin">🖥 Відкрити екран залу</button>
        <button class="btn sm" data-a="editor">✏ Редагувати</button>
        <button class="btn sm" data-a="home">☰ Мої ігри</button></div>
      <div class="main"><div class="col" id="c1"></div><div class="col" id="c2"></div><div class="col" id="c3"></div></div>
      <div id="menu"></div><div class="toast" id="toast"></div></div>`;
    if (opBound) return; opBound = true;
    app.addEventListener('click', onClick);
    app.addEventListener('change', e => { const t = e.target; if (t.dataset.bet) A.bet(+t.dataset.bet, t.value); });
    app.addEventListener('input', e => { const t = e.target; if (t.dataset.bet) A.bet(+t.dataset.bet, t.value); });
    addEventListener('keydown', onKey);
  }
  function renderOp() {
    if (HALL || !G || !$('#c1')) return;
    const key = JSON.stringify([S, menuState, lamp && lamp.teams.map(t => [t.score, t.color]), lamp && [lamp.phase, lamp.team, lamp.blocked, lamp.mask, lamp.falseStarts]]);
    if (key === opKey) { lampLine(); return; }
    if (document.activeElement && document.activeElement.dataset && document.activeElement.dataset.bet) { lampLine(); return; }
    opKey = key;
    $('#c1').innerHTML = boardOp();
    $('#c2').innerHTML = centerOp();
    $('#c3').innerHTML = teamsOp();
    $('#menu').innerHTML = menuState ? menuHTML() : '';
    $('#onair').innerHTML = 'В залі: <b>' + onAir() + '</b>';
    lampLine();
  }
  function onAir() {
    const s = { title: 'Титул', board: 'Поле', question: 'Питання', stakes: 'Ставки', chart: 'Рахунок', finale: 'Фінал', prize: 'Приз', present: 'Команди', video: 'Інтро' }[S.screen] || S.screen;
    const o = S.over ? ' + ' + ({ card: 'карта', pastor: 'пастор', dice: 'кубики', shop: 'магазин', auction: 'аукціон' }[S.over.k] || '') : '';
    return s + o;
  }
  function boardOp() {
    const cats = pageCats(S.page);
    let g = cats.map(c => { const cat = G.cats[c]; return `<div class="mcat">${cat.auction && !S.revealed.includes(c) ? '? ' : ''}${esc(cat.name)}</div>`; }).join('');
    for (let r = 0; r < 4; r++) g += cats.map(c => {
      const q = G.cats[c].qs[r]; if (!q) return '<div></div>';
      const id = cellId(c, r), used = S.used.includes(id), h = S.hist[id] || {};
      const dots = Object.keys(h).map(t => `<i style="background:${h[t] > 0 ? color(+t) : '#555'}"></i>`).join('');
      const cur = S.q && S.q.c === c && S.q.i === r;
      return `<button class="mcell ${used ? 'used' : ''} ${cur ? 'cur' : ''}" data-a="cell" data-c="${c}" data-i="${r}" title="${esc(strip(q.q || (q.clues || [])[0]))}">${esc(q.pts)}${dots ? `<small>${dots}</small>` : ''}</button>`;
    }).join('');
    const tabs = Array.from({ length: pages() }, (_, p) => `<button class="btn sm ${S.page === p ? 'on' : ''}" data-a="page" data-p="${p}">Раунд ${p + 1}</button>`).join('');
    return `<div class="box"><h4>Поле<span class="sp"></span><span class="tabs">${tabs}</span></h4>
      <div class="mgrid" style="grid-template-columns:repeat(${cats.length},1fr)">${g}</div>
      <div class="hint">Натисніть клітинку — питання одразу з’явиться в залі. Кольорові точки — хто отримав бали.</div></div>
      <div class="box"><h4>Показ у залі</h4><div class="row">
        <button class="btn sm ${S.screen === 'title' ? 'on' : ''}" data-a="screen" data-s="title">Титул</button>
        <button class="btn sm" data-a="intro" ${G.intro && media(G.intro) ? '' : 'disabled'}>🎬 Інтро</button>
        <button class="btn sm ${S.screen === 'present' ? 'on' : ''}" data-a="menu-present">👥 Команди</button>
        <button class="btn sm ${S.screen === 'board' ? 'on' : ''}" data-a="screen" data-s="board">▦ Поле</button>
        <button class="btn sm ${S.screen === 'chart' ? 'on' : ''}" data-a="scores">📊 Рахунок</button>
        <button class="btn sm ${S.over && S.over.k === 'dice' ? 'on' : ''}" data-a="dice">🎲 Кубики</button>
        <button class="btn sm ${S.over && S.over.k === 'shop' ? 'on' : ''}" data-a="over" data-k="shop">🃏 Магазин</button>
        <button class="btn sm ${S.screen === 'finale' ? 'on' : ''}" data-a="finale">🏆 Фінал</button>
        <button class="btn sm ${S.screen === 'prize' ? 'on' : ''}" data-a="prize">🎁 Приз</button>
      </div>
      <div class="row" style="margin-top:8px">
        <button class="btn sm ${S.scores ? 'on' : ''}" data-a="toggleScores">${S.scores ? '👁 Рахунок видно в залі' : '🙈 Рахунок схований у залі'}</button>
        ${S.over ? '<button class="btn sm red" data-a="close">✕ Прибрати з екрана <kbd>Esc</kbd></button>' : ''}
      </div></div>`;
  }
  function centerOp() {
    const s = S.screen;
    if (s === 'finale') return `<div class="box"><h4>Фінал</h4>${!S.finale || S.finale.stage === 'ask' ? `<div class="qq">У залі: «Хто переможець?»</div><button class="btn gold" data-a="finaleRun">Дізнатися результат</button>` : `<div class="qq">Інтрига ~13 с, потім переможець і конфеті.</div><button class="btn gold" data-a="prize">🎁 Далі: приз</button>`} <button class="btn" data-a="screen" data-s="board">До поля</button></div>`;
    if (s === 'prize') return `<div class="box"><h4>Приз</h4>${S.prize ? '<div class="qq">Приз відкривається…</div>' : '<button class="btn gold" data-a="prizeOpen">Показати приз</button>'} <button class="btn" data-a="screen" data-s="board">До поля</button></div>`;
    if (s === 'present') return `<div class="box"><h4>Представлення команд</h4><div class="row">${teamIds().map(t => `<button class="btn ${S.present && S.present.t === t ? 'on' : ''}" data-a="present" data-t="${t}" style="border-left:5px solid ${color(t)}">${esc(T(t).name)}${T(t).video ? ' 🎬' : ''}</button>`).join('')}</div>
      <div class="row" style="margin-top:10px">${S.present && S.present.video ? '<button class="btn" data-a="presentCard">Пропустити відео → картка</button>' : ''}<button class="btn teal" data-a="presentAll">Усі команди разом</button><button class="btn gold" data-a="screen" data-s="board">Почати гру ▶</button></div></div>`;
    if (s === 'stakes' && S.q) {
      return `<div class="box"><h4>Аукціон · ставки</h4><div class="award">${teamIds().map(t => `<div class="arow"><span class="nm"><i style="background:${color(t)}"></i>${esc(T(t).name)} <small style="color:var(--mute)">(${score(t)})</small></span>
        <input class="stakein" type="number" min="0" step="50" inputmode="numeric" data-bet="${t}" value="${S.bets[t] || ''}" placeholder="0"></div>`).join('')}</div>
        <div class="hint">У залі видно лише, що ставку прийнято. Суми — після відповіді.</div>
        <div class="row" style="margin-top:12px"><button class="btn gold" data-a="startQuestion">Показати питання ▶</button><button class="btn" data-a="back">Скасувати</button></div></div>`;
    }
    if (s === 'question' && S.q) return questionOp();
    return `<div class="box"><h4>Ведення гри</h4><div class="empty">Оберіть клітинку на полі зліва.<br><span style="font-size:12px">Пробіл — відкрити кнопки · Enter — відповідь/зарахувати · W — невірно · Esc — закрити</span></div></div>`;
  }
  function questionOp() {
    const cat = curCat(), q = curQ(), auction = cat.auction;
    let body = '';
    if (q.clues) body = q.clues.map((c, k) => `<div class="qq" style="font-size:17px;opacity:${k <= S.q.clue ? 1 : .35}">${k <= S.q.clue ? '👁 ' : ''}${rich(c)}</div>`).join('');
    else body = `${q.img ? `<img class="qimgop" src="${media(q.img)}" alt="">` : ''}<div class="qq">${rich(q.q)}</div>`;
    const clueBtn = q.clues && S.q.clue < q.clues.length - 1 ? `<button class="btn teal" data-a="clue">Наступна підказка (${S.q.clue + 2}/${q.clues.length})</button>` : '';
    const live = answering();
    const again = S.fx.second.filter(t => lamp && !(lamp.mask & (1 << (t - 1))) && t !== live);
    let ctrl = `<div class="row">`;
    if (isPh(0, 4) && !S.q.reveal) ctrl += `<button class="btn green" data-a="arm">⏱ Відкрити кнопки <kbd>Пробіл</kbd></button>`;
    if (live) ctrl += `<button class="btn red" data-a="wrong">✖ Невірно — далі інші <kbd>W</kbd></button>`;
    again.forEach(t => ctrl += `<button class="btn" data-a="again" data-t="${t}" style="border-color:#7b2cbf">🔄 Другий шанс: ${esc(T(t).name)}</button>`);
    ctrl += `</div>`;
    let award = '';
    if (S.q.reveal) {
      award = `<div class="box" style="margin-top:12px"><h4>${auction ? 'Результати аукціону' : 'Нарахування'}</h4><div class="award">` + teamIds().map(t => {
        const x2 = S.fx.double.includes(t) ? '<span class="x2">×2</span>' : '';
        const first = questionIsCurrent() && lamp.team === t && isPh(3, 4, 6);
        const chips = auction
          ? `<span style="color:var(--mute);font-weight:800;margin-right:6px">${S.bets[t] || 0}</span><button class="chip ok ${S.res[t] === 1 ? 'on' : ''}" data-a="res" data-t="${t}" data-v="1">✓</button><button class="chip no ${S.res[t] === -1 ? 'on' : ''}" data-a="res" data-t="${t}" data-v="-1">✗</button>`
          : [...new Set([pts(q), 100, 200, 300, 400])].sort((a, b) => a - b).map(v => `<button class="chip ${S.award[t] === v ? 'on' : ''}" data-a="award" data-t="${t}" data-v="${v}">${v}</button>`).join('');
        return `<div class="arow ${first ? 'first' : ''}"><span class="nm"><i style="background:${color(t)}"></i>${esc(T(t).name)} ${x2}</span><span class="chips">${chips}</span></div>`;
      }).join('') + `</div><div class="row" style="margin-top:12px"><button class="btn gold" data-a="score">Зарахувати <kbd>Enter</kbd></button><button class="btn" data-a="back">Без балів</button></div></div>`;
    }
    return `<div class="box"><h4><span class="qcat">${esc(cat.name)}</span><span class="sp"></span>${cat.hidePts || auction ? '' : `<b style="color:var(--gold)">${esc(q.pts)}</b>`}</h4>
      ${body}${clueBtn}
      <div class="lampline"><div class="lamp" id="lampdot"></div><div class="txt" id="lamptxt"></div><div class="sec" id="lampsec"></div></div>
      ${ctrl}
      <div class="qa" style="margin-top:12px">${rich(q.a)}</div>
      ${S.q.reveal ? '' : `<div class="row" style="margin-top:12px"><button class="btn gold" data-a="reveal">Показати відповідь залу <kbd>Enter</kbd></button><button class="btn" data-a="back">Назад до поля</button></div>`}
      </div>${award}`;
  }
  function teamsOp() {
    return `<div class="box"><h4>Команди</h4><div style="display:grid;gap:8px">${teamIds().map(t => {
      const fx = [];
      if (S.fx.double.includes(t)) fx.push('⚡ ×2'); if (S.fx.second.includes(t)) fx.push('🔄 шанс'); if (S.fx.shield === t) fx.push('🛡 щит на наступне');
      if (S.fx.guard && S.fx.guard.t === t) fx.push('⛔ заблоковано ' + S.fx.guard.left);
      return `<div class="tcard ${answering() === t ? 'live' : ''}" style="--c:${color(t)}"><div class="h"><b>${esc(T(t).name)}</b><span class="sc">${score(t)}</span></div>
        <div class="r"><button class="btn sm" data-a="menu-card" data-t="${t}">🃏 Карта${S.cards.vp.includes(t) ? ' ✓' : ''}</button>
        <button class="btn sm" data-a="pastor" data-t="${t}" ${S.cards.pastor.includes(t) ? 'disabled' : ''}>🙏 Пастор</button>
        <button class="btn sm" data-a="shop" data-t="${t}" ${S.cards.shop.includes(t) ? 'disabled' : ''}>🛒 −300</button></div>
        <div class="r"><button class="btn sm red" data-a="adjust" data-t="${t}" data-v="-100">−100</button><button class="btn sm red" data-a="adjust" data-t="${t}" data-v="-50">−50</button><button class="btn sm green" data-a="adjust" data-t="${t}" data-v="50">+50</button><button class="btn sm green" data-a="adjust" data-t="${t}" data-v="100">+100</button></div>
        <div class="fx">${fx.join(' · ')}</div></div>`;
    }).join('')}</div></div>`;
  }
  function menuHTML() {
    const m = menuState;
    if (m.k === 'card') return `<div class="menu" data-a="closeMenu"><div class="box" data-stop="1"><h4>Карта команди «${esc(T(m.t).name)}»<span class="sp"></span><button class="btn sm" data-a="closeMenu">✕</button></h4>
      ${m.n === 2 ? `<div class="qq" style="font-size:16px">Кого блокує «${esc(cardInfo(2).title)}» на 2 питання?</div><div class="row">${teamIds().filter(t => t !== m.t).map(t => `<button class="btn" data-a="card" data-t="${m.t}" data-n="2" data-target="${t}" style="border-left:5px solid ${color(t)}">${esc(T(t).name)}</button>`).join('')}</div>`
        : `<div class="cardopts">${G.cards.map(c => `<button class="cardopt" data-a="${c.n === 2 ? 'pickTarget' : 'card'}" data-t="${m.t}" data-n="${c.n}"><div class="i">${esc(c.icon)}</div><b>${esc(c.title)}</b><span>${esc(c.desc)}</span></button>`).join('')}</div>`}
      <div class="hint">Карта одразу з’явиться в залі, а лампа застосує її до кнопок.</div></div></div>`;
    if (m.k === 'present') { A.screen('present'); menuState = null; return ''; }
    if (m.k === 'game') return `<div class="menu" data-a="closeMenu"><div class="box" data-stop="1"><h4>Гра<span class="sp"></span><button class="btn sm" data-a="closeMenu">✕</button></h4>
      <div class="qq" style="font-size:15px">Папка гри: ${esc(G.title)} ${esc(G.subtitle)} · ${G.cats.length} категорій · ${G.teams.length} команди</div>
      <div class="row"><button class="btn red" data-a="newGame">Нова гра (скинути рахунок і поле)</button><button class="btn" data-a="changeFolder">Мої ігри</button><button class="btn" data-a="exitMode">Вийти з режиму</button></div></div></div>`;
    if (m.k === 'used') { const q = G.cats[m.c].qs[m.i]; return `<div class="menu" data-a="closeMenu"><div class="box" data-stop="1"><h4>Питання вже зігране</h4><div class="qq" style="font-size:16px">${esc(G.cats[m.c].name)} · ${esc(q.pts)}</div><div class="hint">Повторний запуск прибере старі бали з історії клітинки (рахунок не змінюється — виправте вручну, якщо треба).</div><div class="row" style="margin-top:10px"><button class="btn gold" data-a="reopen" data-c="${m.c}" data-i="${m.i}">Зіграти ще раз</button><button class="btn" data-a="closeMenu">Скасувати</button></div></div></div>`; }
    return '';
  }
  function menu(k, extra) { menuState = Object.assign({ k }, extra || {}); opKey = ''; renderOp(); }
  function closeMenu() { menuState = null; opKey = ''; }
  function lampLine() {
    const d = $('#lampdot'), tx = $('#lamptxt'), sc = $('#lampsec');
    $('#dot') && $('#dot').classList.toggle('on', online && lamp && lamp.active);
    if (!d || !lamp) return;
    if (!online) { d.style.background = '#e63946'; d.style.boxShadow = 'none'; tx.textContent = 'Немає зв’язку з лампою'; sc.textContent = ''; return; }
    const t = answering();
    if (t) { d.style.background = color(t); d.style.boxShadow = '0 0 18px ' + color(t); tx.textContent = 'Відповідає: ' + T(t).name; sc.textContent = ''; }
    else if (questionIsCurrent() && isPh(2)) { d.style.background = '#fff'; d.style.boxShadow = '0 0 18px #fff'; tx.textContent = 'Кнопки відкриті'; paintClock(); }
    else {
      d.style.background = '#1d2131'; d.style.boxShadow = 'none';
      const fs = teamIds().filter(i => questionIsCurrent() && lamp.falseStarts & (1 << (i - 1)));
      const bl = teamIds().filter(i => questionIsCurrent() && (lamp.blocked & (1 << (i - 1))) && !fs.includes(i));
      tx.textContent = !S.q ? 'Очікуємо питання' : S.q.reveal || (questionIsCurrent() && isPh(4)) ? (!S.q.reveal && lastTimedOut === S.q.id ? 'Час вийшов' : 'Кнопки закриті') : 'Читання питання' + (fs.length ? ' · фальстарт: ' + fs.map(i => T(i).name).join(', ') : '') + (bl.length ? ' · заблоковано: ' + bl.map(i => T(i).name).join(', ') : '');
      sc.textContent = '';
    }
  }
  function onClick(e) {
    if (view !== 'game' || scoring || scoreAwaitingState) return;
    const b = e.target.closest('[data-a]'); if (!b) return;
    if (e.target.closest('[data-stop]') && b.dataset.a === 'closeMenu' && b.classList.contains('menu')) return;
    const a = b.dataset.a, t = +b.dataset.t || 0;
    if ((startingQuestion || closingQuestion) && !['closeMenu', 'hallwin'].includes(a)) return;
    if (b.classList.contains('menu') && e.target !== b) return;
    switch (a) {
      case 'cell': A.cell(+b.dataset.c, +b.dataset.i); break;
      case 'page': A.page(+b.dataset.p); break;
      case 'screen': A.screen(b.dataset.s); break;
      case 'award': A.award(t, +b.dataset.v); break;
      case 'res': A.res(t, +b.dataset.v); break;
      case 'again': A.again(t); break;
      case 'adjust': A.adjust(t, +b.dataset.v); break;
      case 'pastor': A.pastor(t); break;
      case 'shop': A.shop(t); break;
      case 'over': A.over(b.dataset.k); break;
      case 'present': A.present(t); break;
      case 'menu-card': menu('card', { t }); break;
      case 'pickTarget': menu('card', { t, n: 2 }); break;
      case 'card': A.card(t, +b.dataset.n, +b.dataset.target || 0); break;
      case 'menu-game': menu('game'); break;
      case 'menu-present': A.screen('present'); break;
      case 'closeMenu': closeMenu(); renderOp(); break;
      case 'reopen': A.reopen(+b.dataset.c, +b.dataset.i); break;
      case 'hallwin': openHall(); break;
      case 'changeFolder':
      case 'home': closeMenu(); home(); break;
      case 'editor': editor('game'); break;
      default: if (A[a]) A[a]();
    }
  }
  function onKey(e) {
    if (view !== 'game' || e.repeat || e.isComposing || scoring || scoreAwaitingState || startingQuestion || closingQuestion) return;
    if (e.target.closest('input,textarea,select,[contenteditable]')) { if (e.key === 'Enter' && S.screen === 'stakes') A.startQuestion(); return; }
    if (menuState && e.key === 'Escape') { closeMenu(); renderOp(); return; }
    if (e.key === 'Escape') { if (S.over) A.close(); return; }
    if (S.screen !== 'question' || !S.q) return;
    if (e.key === ' ' && !e.target.closest('button,a')) { e.preventDefault(); if (questionIsCurrent() && isPh(0, 4) && !S.q.reveal) A.arm(); }
    else if (e.key === 'Enter') { e.preventDefault(); S.q.reveal ? A.score() : A.reveal(); }
    else if (e.key.toLowerCase() === 'w' || e.key.toLowerCase() === 'ц') { if (answering()) A.wrong(); }
  }
  let toastTimer = 0;
  function toast(t, ok) { const e = $('#toast'); if (!e) return; e.textContent = t; e.className = 'toast' + (ok ? ' ok' : ''); e.style.display = 'block'; clearTimeout(toastTimer); toastTimer = setTimeout(() => e.style.display = 'none', 2600); }

  // ============================================================== lamp poll
  let requestEpoch = 0, polling = false;
  async function takeLamp(s, saved = false) {
    if (!s || !Array.isArray(s.teams)) throw Error('missing state');
    const previous = lamp;
    if (!HALL && previous?.active && s.active && s.rev < rev) return;
    syncClock(s, previous);
    lamp = s; online = true;
    if (HALL) {
      if (await hallFollow(s)) { S = s.doc; renderHall(); }
      return;
    }
    if (saved || (!saving && !dirty && s.rev !== rev)) {
      rev = s.rev;
      if (!saved && view === 'game' && s.doc?.v === 2) {
        if (s.doc.game && s.doc.game !== GID) { await showOperator(s); return; }
        S = s.doc;
      }
    }
    if (view === 'game') renderOp();
    else if (view === 'wizard') wizLamp();
    else if (view === 'home') homeLamp();
  }
  async function poll() {
    const epoch = requestEpoch;
    try {
      const r = await call('GET', HALL ? 'public' : 'state');
      if (epoch === requestEpoch) {
        const state = HALL ? r : r.state;
        if (!HALL && lamp?.active && state && !state.active && view === 'game') { location.reload(); return; }
        await takeLamp(state);
        if (!HALL && online && state.rev >= rev) scoreAwaitingState = false;
        if (!HALL && view === 'setup' && $('#offline')) await showOperator(state);
      }
    } catch (e) {
      online = false;
      if (e.auth && !HALL && view !== 'home' && view !== 'editor') {
        polling = false;
        pair();
        return;
      }
      if (view === 'game') renderOp();
      if (view === 'home') homeLamp();
      if (view === 'wizard') wizLamp();
      if (HALL) {
        if (view === 'hall') renderHall();
        else hallWait('Немає зв’язку з лампою. Повторюємо підключення…');
      }
    }
    setTimeout(poll, HALL ? 200 : 300);
  }

  // ================================================================ EDITOR
  // Everything of the game can be changed here; the result is kept as
  // game.json next to the folder files (IndexedDB) and can be downloaded.
  const chan = 'BroadcastChannel' in window ? new BroadcastChannel('brainring-og') : null;
  async function putFile(name, blob) { await putMedia(GID, name, blob); pack.set(name, blob); const previous = urls.get(name); if (previous) URL.revokeObjectURL(previous); urls.delete(name); }
  let edTab = 'general', edCat = 0, edTeam = 0, edSaveTimer = 0, edStatus = '';
  const imgs = () => [...pack.keys()].filter(k => /\.(jpe?g|png|webp|gif)$/i.test(k)).sort();
  const vids = () => [...pack.keys()].filter(k => /\.(mp4|mov|webm|m4v)$/i.test(k)).sort();
  function edSave() {
    edStatus = 'Збереження…'; edStatusPaint();
    clearTimeout(edSaveTimer);
    edSaveTimer = setTimeout(async () => {
      try {
        G.v = 1;
        await saveGame();
        edStatus = '✓ Збережено'; if (chan) chan.postMessage({ game: GID, t: Date.now() });
      } catch (e) { edStatus = 'Не вдалося зберегти: ' + e.message; }
      edStatusPaint();
    }, 400);
  }
  function edStatusPaint() { const e = $('#edstatus'); if (e) e.textContent = edStatus; }
  function getPath(o, p) { return p.split('.').reduce((a, k) => a == null ? a : a[k], o); }
  function setPath(o, p, v) { const ks = p.split('.'), last = ks.pop(); const t = ks.reduce((a, k) => a[k], o); t[last] = v; }
  const field = (label, path, type, extra) => {
    const v = getPath(G, path);
    if (type === 'area') return `<label class="ef"><span>${label}</span><textarea data-p="${path}" rows="${extra || 3}">${esc(v || '')}</textarea></label>`;
    if (type === 'bool') return `<label class="ef chk"><input type="checkbox" data-p="${path}" data-t="bool" ${v ? 'checked' : ''}><span>${label}</span></label>`;
    if (type === 'color') return `<label class="ef"><span>${label}</span><input type="color" data-p="${path}" value="${esc(v || '#ffb703')}"></label>`;
    if (type === 'img' || type === 'vid') {
      const list = type === 'img' ? imgs() : vids();
      return `<label class="ef"><span>${label}</span><div class="pick"><select data-p="${path}"><option value="">— немає —</option>${list.map(n => `<option ${n === v ? 'selected' : ''}>${esc(n)}</option>`).join('')}</select>
        <button class="btn sm" data-ea="upload" data-path="${path}" data-kind="${type}">＋ Файл</button></div>${type === 'img' && v && media(v) ? `<img class="thumb" src="${media(v)}" alt="">` : ''}</label>`;
    }
    return `<label class="ef"><span>${label}</span><input type="${type === 'num' ? 'number' : 'text'}" data-p="${path}" ${type === 'num' ? 'data-t="num"' : ''} value="${esc(v == null ? '' : v)}" ${extra || ''}></label>`;
  };
  let edReturn = 'home';
  const editingRunningGame = () => lamp?.active && lamp.doc?.game === GID;
  function editor(from) {
    menuState = null; edReturn = from || 'home'; edStatus = ''; view = 'editor';
    app.innerHTML = `<div class="op ed"><div class="top"><button class="btn sm" data-ea="back">${edReturn === 'game' ? '← До гри' : '← Мої ігри'}</button><span class="t">Редактор гри</span><span class="s" id="edstatus">${esc(edStatus)}</span><span class="sp"></span>${edReturn === 'home' ? '<button class="btn sm gold" data-ea="play">▶ Грати</button>' : ''}
      <button class="btn sm" data-ea="export">⬇ Скачати game.json</button><label class="btn sm" for="edimport">⬆ Завантажити game.json</label><input type="file" id="edimport" accept=".json,application/json" class="hidden"></div>
      <div class="edmain"><nav class="ednav" id="ednav"></nav><div class="edbody" id="edbody"></div></div><input type="file" id="edfile" class="hidden"></div>`;
    edPaint();
  }
  function edPaint() {
    const tabs = [['general', '⚙ Загальне'], ['cats', '▦ Категорії і питання'], ['teams', '👥 Команди'], ['cards', '🃏 Карти'], ['media', '🎬 Медіа']];
    $('#ednav').innerHTML = tabs.map(([k, n]) => `<button class="btn ${edTab === k ? 'on' : ''}" data-ea="tab" data-k="${k}">${n}</button>`).join('');
    let h = '';
    if (edTab === 'general') {
      h = `<div class="box"><h4>Назва гри</h4><div class="eg2">${field('Назва', 'title')}${field('Підзаголовок', 'subtitle')}</div>${field('Логотип / фон', 'logo', 'img')}
        <div class="hint">Розмір поля: ${G.cats.length} категорій × 4 питання, ${Math.ceil(G.cats.length / 5)} раунд(и) по 5 категорій.</div></div>`;
    }
    if (edTab === 'cats') {
      edCat = Math.min(edCat, G.cats.length - 1);
      const list = G.cats.map((c, i) => `<button class="ecat ${i === edCat ? 'on' : ''}" data-ea="cat" data-i="${i}"><small>Р${Math.floor(i / 5) + 1}</small> ${esc(c.name || 'Без назви')}${c.auction ? ' 🏛' : ''}${c.clues ? ' 🔎' : ''}</button>`).join('');
      const c = G.cats[edCat], p = 'cats.' + edCat;
      const qs = c ? c.qs.map((q, i) => {
        const qp = p + '.qs.' + i;
        const clues = q.clues ? `<div class="ef"><span>Підказки (від найважчої)</span>${q.clues.map((_, k) => `<div class="pick"><input type="text" data-p="${qp}.clues.${k}" value="${esc(q.clues[k])}"><button class="btn sm red" data-ea="delClue" data-q="${i}" data-k="${k}">✕</button></div>`).join('')}<button class="btn sm" data-ea="addClue" data-q="${i}">＋ Підказка</button></div>` : field('Питання', qp + '.q', 'area', 2);
        return `<div class="eq"><div class="eqh"><b>Питання ${i + 1}</b>${field('Бали', qp + '.pts', 'text', 'style="width:90px"')}</div>
          ${clues}${c.clues ? '' : field('Картинка (необов’язково)', qp + '.img', 'img')}${field('Правильна відповідь', qp + '.a', 'area', 2)}</div>`;
      }).join('') : '';
      h = `<div class="edcols"><div class="box"><h4>Категорії<span class="sp"></span><button class="btn sm" data-ea="addCat">＋</button></h4><div class="ecats">${list}</div><div class="hint">Кожні 5 категорій — окремий раунд.</div></div>
        <div>${c ? `<div class="box"><h4>Категорія<span class="sp"></span><button class="btn sm" data-ea="moveCat" data-d="-1">↑</button><button class="btn sm" data-ea="moveCat" data-d="1">↓</button><button class="btn sm red" data-ea="delCat">Видалити</button></h4>
          ${field('Назва', p + '.name')}
          <div class="row">${field('Питання «Хто я?» з підказками', p + '.clues', 'bool')}${field('Аукціон (ставки)', p + '.auction', 'bool')}${field('Клітинки «?» на полі', p + '.mystery', 'bool')}${field('Не показувати бали', p + '.hidePts', 'bool')}${field('Велика картинка', p + '.bigImg', 'bool')}</div></div>${qs}` : '<div class="empty">Додайте категорію</div>'}</div></div>`;
    }
    if (edTab === 'teams') {
      edTeam = Math.min(edTeam, G.teams.length - 1);
      const t = G.teams[edTeam], p = 'teams.' + edTeam;
      h = `<div class="edcols"><div class="box"><h4>Команди<span class="sp"></span><button class="btn sm" data-ea="addTeam" ${G.teams.length >= 8 ? 'disabled' : ''}>＋</button></h4>
        <div class="ecats">${G.teams.map((x, i) => `<button class="ecat ${i === edTeam ? 'on' : ''}" data-ea="team" data-i="${i}" style="border-left:5px solid ${esc(x.color)}">${esc(x.name)}</button>`).join('')}</div>
        <div class="hint">Колір у грі береться з лампи (як світяться кнопки); тут — запасний.</div></div>
        <div class="box"><h4>Команда<span class="sp"></span><button class="btn sm red" data-ea="delTeam" ${G.teams.length <= 2 ? 'disabled' : ''}>Видалити</button></h4>
          <div class="eg2">${field('Назва', p + '.name')}${field('Колір', p + '.color', 'color')}</div>
          ${field('Фото / емблема', p + '.img', 'img')}${field('Відео-представлення', p + '.video', 'vid')}
          ${field('Пастор-наставник', p + '.pastor')}${field('Картинка підказки пастора', p + '.pastorImg', 'img')}
          <div class="ef"><span>Склад (позначте капітана)</span>${t.members.map((m, k) => `<div class="pick"><input type="text" data-p="${p}.members.${k}.name" value="${esc(m.name)}"><label class="chk"><input type="checkbox" data-p="${p}.members.${k}.captain" data-t="bool" ${m.captain ? 'checked' : ''}> капітан</label><button class="btn sm red" data-ea="delMember" data-k="${k}">✕</button></div>`).join('')}
          <button class="btn sm" data-ea="addMember">＋ Учасник</button></div></div></div>
        <div class="hint">Зміна кількості команд застосується після «Нова гра».</div>`;
    }
    if (edTab === 'cards') {
      h = `<div class="box"><h4>Arena Cards</h4><div class="hint" style="margin-bottom:10px">Номер визначає дію на лампі: 1 — блок усіх суперників на 1 питання, 2 — блок обраної команди на 2 питання, 3 — ×2 бали, 4 — повторна спроба. Назви й описи — будь-які.</div>
        ${G.cards.map((c, i) => `<div class="eq"><div class="eqh"><b>Карта №${c.n}</b>${field('Іконка', 'cards.' + i + '.icon', 'text', 'style="width:80px"')}</div><div class="eg2">${field('Назва', 'cards.' + i + '.title')}${field('Опис', 'cards.' + i + '.desc')}</div></div>`).join('')}</div>`;
    }
    if (edTab === 'media') {
      h = `<div class="box"><h4>Відео і призи</h4>${field('Інтро-відео', 'intro', 'vid')}
        <div class="ef"><span>Призи (відкриваються у фіналі)</span>${G.prizes.map((_, k) => `<div class="pick">${field('', 'prizes.' + k, 'img')}<button class="btn sm red" data-ea="delPrize" data-k="${k}">✕</button></div>`).join('')}<button class="btn sm" data-ea="addPrize">＋ Приз</button></div></div>
        <div class="box"><h4>Файли гри (${pack.size})<span class="sp"></span><button class="btn sm" data-ea="upload" data-kind="any">＋ Додати файли</button></h4>
        <div class="files">${imgs().map(n => `<figure><img src="${media(n)}" alt=""><figcaption>${esc(n)}</figcaption></figure>`).join('')}</div>
        <div class="hint">Відео: ${vids().map(esc).join(', ') || 'немає'}</div></div>`;
    }
    $('#edbody').innerHTML = h;
    if (editingRunningGame()) {
      const structural = '[data-ea=delCat],[data-ea=moveCat],[data-ea=delTeam],[data-ea=addTeam]';
      $('#edbody').querySelectorAll(structural).forEach(button => {
        button.disabled = true;
        button.title = 'Доступно після завершення гри';
      });
      $('#edimport').disabled = true;
    }
  }
  let uploadTarget = null;
  async function edClick(e) {
    const b = e.target.closest('[data-ea]'); if (!b) return;
    const a = b.dataset.ea, cat = G.cats[edCat], team = G.teams[edTeam];
    if (editingRunningGame() && ['delCat', 'moveCat', 'delTeam', 'addTeam'].includes(a)) return;
    if (a === 'back') {
      clearTimeout(edSaveTimer);
      G.v = 1; await saveGame();
      if (chan) chan.postMessage({ game: GID });
      if (edReturn === 'game') {
        const d = lamp?.doc;
        if (!saving && !dirty && d?.v === 2 && d.game === GID) enterGame(d);
        else enterGame();
      } else home();
      return;
    }
    if (a === 'play') { clearTimeout(edSaveTimer); await saveGame(); wizard(); return; }
    if (a === 'tab') edTab = b.dataset.k;
    if (a === 'cat') edCat = +b.dataset.i;
    if (a === 'team') edTeam = +b.dataset.i;
    if (a === 'addCat' && G.cats.length < 300) { G.cats.push({ name: 'Нова категорія', auction: false, mystery: false, hidePts: false, clues: false, bigImg: false, qs: [100, 200, 300, 400].map(p => ({ pts: p, q: '', a: '', img: '', clues: null })) }); edCat = G.cats.length - 1; edSave(); }
    if (a === 'delCat' && G.cats.length > 1) { if (b.dataset.sure) { G.cats.splice(edCat, 1); edSave(); } else { b.dataset.sure = 1; b.textContent = 'Точно видалити?'; return; } }
    if (a === 'moveCat') { const j = edCat + +b.dataset.d; if (j >= 0 && j < G.cats.length) { [G.cats[edCat], G.cats[j]] = [G.cats[j], G.cats[edCat]]; edCat = j; edSave(); } }
    if (a === 'addClue') { const q = cat.qs[+b.dataset.q]; q.clues = q.clues || []; q.clues.push(''); edSave(); }
    if (a === 'delClue') { const q = cat.qs[+b.dataset.q]; q.clues.splice(+b.dataset.k, 1); edSave(); }
    if (a === 'addTeam' && G.teams.length < 8) { G.teams.push({ name: 'Команда ' + (G.teams.length + 1), color: PALETTE[G.teams.length % 8], img: '', members: [], pastor: '', video: '', pastorImg: '' }); edTeam = G.teams.length - 1; edSave(); }
    if (a === 'delTeam' && G.teams.length > 2) { if (b.dataset.sure) { G.teams.splice(edTeam, 1); edSave(); } else { b.dataset.sure = 1; b.textContent = 'Точно видалити?'; return; } }
    if (a === 'addMember') { team.members.push({ name: '', captain: false }); edSave(); }
    if (a === 'delMember') { team.members.splice(+b.dataset.k, 1); edSave(); }
    if (a === 'addPrize') { G.prizes.push(''); edSave(); }
    if (a === 'delPrize') { G.prizes.splice(+b.dataset.k, 1); edSave(); }
    if (a === 'upload') {
      uploadTarget = b.dataset.path || null;
      const f = $('#edfile'); f.multiple = !uploadTarget; f.accept = b.dataset.kind === 'img' ? 'image/*' : b.dataset.kind === 'vid' ? 'video/*' : 'image/*,video/*';
      f.value = ''; f.click(); return;
    }
    if (a === 'export') {
      if (ANDROID) {
        window.brAndroidFiles.save('game.json', 'application/json', JSON.stringify({ ...G, libraryId: GID }, null, 1))
          .then(() => { edStatus = '✓ Експортовано'; edStatusPaint(); })
          .catch(e => { if (e.name !== 'AbortError') { edStatus = 'Не вдалося зберегти: ' + e.message; edStatusPaint(); } });
        return;
      }
      const u = URL.createObjectURL(new Blob([JSON.stringify({ ...G, libraryId: GID }, null, 1)], { type: 'application/json' }));
      const l = document.createElement('a'); l.href = u; l.download = 'game.json'; document.body.appendChild(l); l.click(); l.remove(); setTimeout(() => URL.revokeObjectURL(u), 2000); return;
    }
    edPaint();
  }
  function edInput(e) {
    const t = e.target, p = t.dataset && t.dataset.p; if (!p) return;
    let v = t.type === 'checkbox' ? t.checked : t.value;
    if (t.dataset.t === 'num') v = Number(v) || 0;
    if (/\.pts$/.test(p) && /^-?\d+$/.test(String(v).trim())) v = Number(v);
    // "Хто я?" questions keep clues instead of a single question text.
    if (/^cats\.\d+\.clues$/.test(p)) { const c = getPath(G, p.replace(/\.clues$/, '')); c.qs.forEach(q => { if (v && !q.clues) q.clues = q.q ? [q.q] : ['']; if (!v && q.clues) { q.q = q.q || q.clues.join('<br>'); q.clues = null; } }); }
    setPath(G, p, v);
    edSave();
    // Text fields never repaint the form (focus stays where the user types);
    // a renamed category or team is updated in the list in place.
    const m = /^(cats|teams)\.(\d+)\.name$/.exec(p);
    if (m) { const b = document.querySelectorAll('.ecat')[+m[2]]; if (b) { if (b.lastChild?.nodeType === Node.TEXT_NODE) b.lastChild.textContent = ' ' + v; else b.append(' ' + v); } }
    if (e.type === 'change' && (t.tagName === 'SELECT' || t.type === 'checkbox' || t.type === 'color')) edPaint();
  }
  async function edFiles(e) {
    const files = [...e.target.files]; if (!files.length) return;
    edStatus = 'Додаю файли…'; edStatusPaint();
    for (const f of files) await putFile(f.name, f);
    if (uploadTarget) { setPath(G, uploadTarget, files[0].name); edSave(); } else { edStatus = '✓ Додано файлів: ' + files.length; }
    edPaint(); edStatusPaint();
  }
  async function edImport(e) {
    if (editingRunningGame()) return;
    const f = e.target.files[0]; if (!f) return;
    try { const g = JSON.parse(await f.text()); G = validateGame(g); edSave(); edPaint(); }
    catch (err) { edStatus = 'Не вдалося відкрити: ' + err.message; edStatusPaint(); }
  }
  document.addEventListener('click', e => { if ($('.ed')) edClick(e); });
  document.addEventListener('input', e => { if ($('.ed') && e.target.dataset.p && e.target.tagName !== 'SELECT' && e.target.type !== 'checkbox') edInput(e); });
  document.addEventListener('change', e => { if (!$('.ed')) return; if (e.target.id === 'edfile') edFiles(e); else if (e.target.id === 'edimport') edImport(e); else if (e.target.dataset.p) edInput(e); });
  // Hall: a saved game is shown at once.
  // Hall: edits of the running game are shown at once (same computer).
  let reloadTimer = 0;
  if (HALL && chan) chan.onmessage = e => {
    if (!e.data || e.data.game !== GID) return;
    clearTimeout(reloadTimer);
    reloadTimer = setTimeout(async () => { if (await openGame(GID)) { H = {}; hallShell(); renderHall(); } }, 350);
  };
  // ================================================================== views
  let view = 'boot';
  function setupCard(inner, sub) {
    view = 'setup';
    app.innerHTML = `<div class="setup"><div class="card"><h1>BrainRing</h1><div class="sub">${esc(sub || (HALL ? 'Екран залу' : 'Ігри'))}</div>${inner}<div class="err" id="err"></div></div></div>`;
  }
  function pair() {
    setupCard(
      (ANDROID ? '<button class="big" id="pair-request">Запросити доступ</button><div id="pair-comparison" class="code" hidden></div><button class="big" id="pair-approve" hidden>Відкрити підтвердження</button>' :
        '<a class="big" href="/arena">Відкрити головний пульт</a><div class="note">Підтвердьте доступ у головному пульті, потім поверніться сюди.</div>') +
      '<button class="big alt" id="retry">Перевірити доступ</button><button class="big alt" id="offline">Працювати з іграми без лампи</button>',
      'Підключення до лампи'
    );
    $('#retry').onclick = boot;
    $('#offline').onclick = () => { online = false; home(); startPoll(); };
    if (ANDROID) nativePairControls();
  }

  function nativePairControls() {
    const request = $('#pair-request'), approve = $('#pair-approve'), comparison = $('#pair-comparison');
    const message = $('#err');
    let proof = '';
    async function exchange(mode) {
      try {
        const response = await fetch('/arena/api/v2/pair', {
          method: 'POST', cache: 'no-store', headers: { 'Content-Type': 'application/x-www-form-urlencoded' },
          body: form({ mode, proof })
        });
        if (!request.isConnected) return;
        const result = await response.json();
        if (!request.isConnected) return;
        if (response.ok && result.res === 'ok') { boot(); return; }
        if (response.ok && result.res === 'waiting' && /^\d{4}$/.test(String(result.code))) {
          comparison.textContent = result.code;
          comparison.hidden = approve.hidden = false;
          message.textContent = 'Звірте код у вікні підтвердження.';
          setTimeout(() => { if (request.isConnected) exchange('claim'); }, 1300);
          return;
        }
        request.disabled = false;
        comparison.hidden = approve.hidden = true;
        if (result.res === 'denied') message.textContent = 'Доступ відхилено.';
        else if (result.res === 'expired') message.textContent = 'Час підтвердження вичерпано. Запросіть доступ ще раз.';
        else if (response.status === 429) message.textContent = 'Забагато запитів. Спробуйте пізніше.';
        else message.textContent = 'Не вдалося підтвердити доступ. Повторіть запит.';
        if (response.status < 500) proof = '';
      } catch (error) {
        request.disabled = false;
        message.textContent = 'Немає зв’язку з лампою. Відновіть Wi-Fi та повторіть.';
      }
    }
    request.onclick = () => {
      if (!proof) proof = Array.from(crypto.getRandomValues(new Uint8Array(16)), b => b.toString(16).padStart(2, '0')).join('');
      request.disabled = true;
      exchange('request');
    };
    approve.onclick = () => window.BRArenaLocal.showApproval();
  }
  function openHall() {
    if (ANDROID) window.BRArenaLocal.showPublic();
    else window.open('/arena/og/hall', 'brainring-hall', 'popup,width=1280,height=720');
  }

  // ---------------------------------------------------------------- home
  let homeMsg = '';
  const homeImages = [];
  async function home() {
    view = 'home'; menuState = null;
    const games = await listGames();
    if (view !== 'home') return;
    homeImages.splice(0).forEach(url => URL.revokeObjectURL(url));
    const running = lamp && lamp.active && lamp.doc && lamp.doc.v === 2 && lamp.doc.game ? games.find(g => g.id === lamp.doc.game) : null;
    const stats = g => { const qs = g.game.cats.reduce((n, c) => n + c.qs.length, 0), empty = g.game.cats.reduce((n, c) => n + c.qs.filter(q => !strip(q.q) && !(q.clues && q.clues.some(Boolean)) && !q.img).length, 0); return `${g.game.cats.length} категорій · ${qs} питань · ${g.game.teams.length} команди${empty ? ` · <span style="color:#ff8a8a">${empty} порожніх</span>` : ''}`; };
    app.innerHTML = `<div class="op home"><div class="top"><span class="dot" id="dot" title="Лампа"></span><span class="t">Brain<b>Ring</b></span><nav class="apps" aria-label="Формат гри"><a href="/arena">Класична і турнір</a><a href="/arena/scenarios">Сценарії</a><a href="/arena/og" aria-current="page">Покоління 12–18</a></nav><span class="sp"></span><span class="onair" id="lampst"></span></div>
      <div class="hmain">
        ${running ? `<div class="resume"><div><div class="k">Гра триває на лампі</div><b>${esc(running.name)}</b></div><button class="btn gold" data-h="resume" data-id="${running.id}">▶ Продовжити гру</button></div>` : ''}
        <div class="hhead"><h2>Мої ігри</h2><span class="sp"></span>
          <button class="btn gold" data-h="new">＋ Нова гра</button>
          <label class="btn" for="hfolder">📁 ${ANDROID ? 'Імпорт файлів гри' : 'Імпорт папки гри'}</label>
          <label class="btn" for="hjson">⬆ Відкрити game.json</label></div>
        <div class="err" id="herr">${esc(homeMsg)}</div>
        ${games.length ? `<div class="glist">${games.map(g => {
          const logo = g.game.logo ? `<div class="gl" data-logo="${esc(g.id)}"></div>` : `<div class="gl ph">${esc((g.game.title || '?').slice(0, 1))}</div>`;
          return `<div class="gcard ${running && running.id === g.id ? 'live' : ''}">${logo}<div class="gi"><b>${esc(g.name)}</b><span>${stats(g)}</span><small>Змінено ${new Date(g.updated).toLocaleString('uk-UA', { day: 'numeric', month: 'short', hour: '2-digit', minute: '2-digit' })}</small></div>
            <div class="ga"><button class="btn gold" data-h="play" data-id="${g.id}">▶ Грати</button><button class="btn" data-h="edit" data-id="${g.id}">✏ Редагувати</button>
            <button class="btn sm" data-h="dup" data-id="${g.id}" title="Копія">⧉</button><button class="btn sm" data-h="export" data-id="${g.id}" title="Скачати game.json">⬇</button><button class="btn sm red" data-h="del" data-id="${g.id}" title="Видалити">🗑</button></div></div>`;
        }).join('')}</div>` : `<div class="hempty"><div class="ic">🎯</div><b>Тут з’являться ваші ігри</b><p>Імпортуйте папку оригінальної гри (з <code>game.html</code>, картинками й відео) або створіть нову гру з нуля.</p><div class="row" style="justify-content:center"><label class="btn gold" for="hfolder">📁 ${ANDROID ? 'Імпорт файлів гри' : 'Імпорт папки гри'}</label><button class="btn" data-h="new">＋ Нова гра</button></div></div>`}
        <div class="hint" style="margin-top:18px">Ігри й медіа зберігаються в цьому браузері. Щоб перенести гру на інший комп’ютер — «⬇» (game.json) та папка з медіа.</div>
      </div>
      <input type="file" id="hfolder" ${ANDROID ? 'accept="text/html,.html,application/json,.json,image/*,video/*"' : 'webkitdirectory directory'} multiple class="hidden"><input type="file" id="hjson" accept=".json,application/json" class="hidden"><div class="toast" id="toast"></div></div>`;
    homeMsg = '';
    for (const e of document.querySelectorAll('[data-logo]')) { const g = games.find(x => x.id === e.dataset.logo); const b = g && await tx('media', 'readonly', s => s.get(g.id + '/' + g.game.logo)); if (b && e.isConnected) { const url = URL.createObjectURL(b); homeImages.push(url); e.style.backgroundImage = `url("${url}")`; } }
    homeLamp();
  }
  function homeLamp() {
    const d = $('#dot'), st = $('#lampst');
    if (d) d.classList.toggle('on', online);
    if (st) st.textContent = online ? 'Лампа підключена' : 'Немає зв’язку з лампою';
  }
  document.addEventListener('change', async e => {
    if (view !== 'home') return;
    const t = e.target;
    try {
      if (t.id === 'hfolder' && t.files.length) {
        const files = [...t.files];
        if (!files.some(f => /(^|\/)game\.(html|json)$/i.test(f.webkitRelativePath || f.name))) { homeMsg = 'У папці немає game.html або game.json'; return home(); }
        $('#herr').textContent = 'Імпортую…';
        await importFolder(files); home();
      }
      if (t.id === 'hjson' && t.files.length) {
        await importPackage(new Map([['game.json', t.files[0]]]));
        home();
      }
    } catch (err) { homeMsg = 'Не вдалося імпортувати: ' + err.message; home(); }
  });
  document.addEventListener('click', async e => {
    if (view !== 'home') return;
    const b = e.target.closest('[data-h]'); if (!b) return;
    const id = b.dataset.id, h = b.dataset.h;
    if (h === 'new') { const nid = newId(), g = blankGame(); g.libraryId = nid; await putGame({ id: nid, name: g.title, updated: Date.now(), game: g }); await openGame(nid); editor('home'); }
    if (h === 'edit') { await openGame(id); editor('home'); }
    if (h === 'play') { await openGame(id); wizard(); }
    if (h === 'resume') { await openGame(id); enterGame(lamp.doc); }
    if (h === 'dup') {
      const r = await getGame(id);
      const nid = newId();
      r.game.libraryId = nid;
      r.game.title += ' (копія)';
      await storeGame({ id: nid, name: r.name + ' (копія)', updated: Date.now(), game: r.game }, await loadMedia(id));
      home();
    }
    if (h === 'export') {
      const r = await getGame(id);
      const data = JSON.stringify({ ...r.game, libraryId: id }, null, 1);
      if (ANDROID) {
        try { await window.brAndroidFiles.save('game.json', 'application/json', data); }
        catch (e) { if (e.name !== 'AbortError') toast('Не вдалося експортувати гру'); }
        return;
      }
      const url = URL.createObjectURL(new Blob([data], { type: 'application/json' }));
      const link = document.createElement('a');
      link.href = url; link.download = 'game.json'; link.click();
      setTimeout(() => URL.revokeObjectURL(url), 1000);
    }
    if (h === 'del') {
      if (lamp?.active && lamp.doc?.game === id) { toast('Спочатку завершіть цю гру на лампі'); return; }
      if (b.dataset.sure) { await deleteGame(id); home(); }
      else { b.dataset.sure = 1; b.textContent = 'Видалити?'; b.classList.remove('sm'); }
    }
  });

  // -------------------------------------------------------------- wizard
  // Before a game: teams, a button check on the real lamp, the hall screen.
  let wz = { step: 0, hall: 0 };
  async function wizard() {
    view = 'wizard'; wz = { step: 0, hall: 0, seen: 0 };
    wizPaint();
  }
  function wizPaint() {
    const steps = ['Команди', 'Перевірка кнопок', 'Екран залу', 'Старт'];
    const empty = G.cats.reduce((n, c) => n + c.qs.filter(q => !strip(q.q) && !(q.clues && q.clues.some(Boolean)) && !q.img).length, 0);
    let body = '';
    if (wz.step === 0) body = `<h3>Хто грає?</h3><div class="wteams">${G.teams.map((t, i) => `<div class="wteam" style="--c:${color(i + 1)}"><span class="no">${i + 1}</span><input type="text" data-wt="${i}" value="${esc(t.name)}"></div>`).join('')}</div>
      <div class="hint">Номер = кнопка команди. Колір береться з лампи (як світиться кнопка).</div>`;
    if (wz.step === 1) body = `<h3>Натисніть кнопку кожної команди</h3><div class="wbtns">${G.teams.map((t, i) => `<div class="wbtn ${wz.seen & (1 << i) ? 'ok' : ''}" style="--c:${color(i + 1)}"><span>${i + 1}</span><b>${esc(t.name)}</b><em>${wz.seen & (1 << i) ? '✓ працює' : 'чекаємо натискання…'}</em></div>`).join('')}</div>
      <div class="hint">${esc(wz.note || 'Перевірку можна пропустити.')}</div>`;
    if (wz.step === 2) body = `<h3>Екран залу</h3><p class="wp">Відкрийте екран залу на проекторі або телевізорі. На цьому ж комп’ютері — кнопкою нижче й перетягніть вікно на проектор (F11 — на весь екран).</p>
      <div class="row"><button class="btn teal" data-w="hall">🖥 Відкрити екран залу</button><span class="wstat ${wz.hall ? 'ok' : ''}">${wz.hall ? '✓ Табло відгукнулося' : 'Очікуємо відгуку табло'}</span></div>
      <div class="hint">Інший пристрій у мережі лампи: відкрийте <code>${esc(location.host)}/arena/og/hall</code> (потрібна ця сама гра на тому пристрої).</div>`;
    if (wz.step === 3) body = `<h3>Усе готово</h3><div class="wsum"><div><b>${G.cats.length}</b><span>категорій</span></div><div><b>${G.cats.reduce((n, c) => n + c.qs.length, 0)}</b><span>питань</span></div><div><b>${G.teams.length}</b><span>команди</span></div></div>
      ${empty ? `<div class="err" style="text-align:left">⚠ ${empty} питань без тексту — їх краще заповнити в редакторі.</div>` : ''}
      <p class="wp">«Почати» скидає рахунок на лампі й відкриває пульт. Зал побачить титульний екран.</p>`;
    app.innerHTML = `<div class="op wiz"><div class="top"><button class="btn sm" data-w="home">← Мої ігри</button><span class="t">${esc(G.title)}</span><span class="s">${esc(G.subtitle || '')}</span><span class="sp"></span><span class="dot ${online ? 'on' : ''}" id="dot"></span></div>
      <div class="wmain"><ol class="wsteps">${steps.map((n, i) => `<li class="${i === wz.step ? 'on' : i < wz.step ? 'done' : ''}"><span>${i < wz.step ? '✓' : i + 1}</span>${n}</li>`).join('')}</ol>
      <div class="box wbox">${body}<div class="row wnav">${wz.step ? '<button class="btn" data-w="prev">← Назад</button>' : ''}<span class="sp"></span>
        ${wz.step < 3 ? `<button class="btn gold" data-w="next">Далі →</button>` : `<button class="btn gold big2" data-w="start">▶ Почати гру</button>`}</div></div></div><div class="toast" id="toast"></div></div>`;
  }
  async function wizStep(n) {
    wz.step = Math.max(0, Math.min(3, n));
    if (wz.step === 1) {
      wz.checkId = 0;
      wz.seen = 0;
      const state = (await call('GET', 'state').catch(() => null))?.state;
      if (state?.doc?.v === 2) wz.note = 'На лампі триває гра. Перевірку кнопок пропущено.';
      else if (!state || (!state.active && !await cmd('enter')) || !await cmd('teams', teamArgs()) || !await cmd('question', { q: freshId() })) {
        wz.note = 'Перевірка недоступна. Перевірте зв’язок і режим лампи.';
      } else { wz.checkId = lamp.qid; wz.note = ''; }
    }
    wizPaint();
  }
  function wizLamp() {
    if (wz.step === 1 && lamp) {
      const seen = wz.checkId && lamp.qid === wz.checkId ? lamp.falseStarts | 0 : 0;
      if (seen !== wz.seen) { wz.seen = seen; wizPaint(); }
    }
    const d = $('#dot'); if (d) d.classList.toggle('on', online);
  }
  document.addEventListener('input', e => { if (view === 'wizard' && e.target.dataset.wt) { G.teams[+e.target.dataset.wt].name = e.target.value; saveGame(); } });
  document.addEventListener('click', async e => {
    if (view !== 'wizard') return;
    const b = e.target.closest('[data-w]'); if (!b) return;
    const w = b.dataset.w;
    if (w === 'home') { if (wz.checkId && lamp?.qid === wz.checkId) await cmd('stop'); home(); }
    if (w === 'next' || w === 'prev' || w === 'go') {
      if (wz.busy) return;
      wz.busy = true;
      try { await wizStep(w === 'go' ? +b.dataset.i : wz.step + (w === 'next' ? 1 : -1)); }
      finally { wz.busy = false; }
    }
    if (w === 'hall') openHall();
    if (w === 'start') {
      b.disabled = true;
      try {
        const state = (await call('GET', 'state')).state;
        if (state.doc?.v === 2 && !confirm('Поточна гра на лампі завершиться, а рахунок буде скинуто. Почати нову?')) return;
        await saveGame();
        if ((!state.active && !await cmd('enter')) || !await cmd('reset') || !await cmd('teams', teamArgs())) return;
        S = fresh(); dirty = true; enterGame(); await save();
      } catch (e) {
        if (e.auth) pair();
        else toast('Не вдалося почати гру. Перевірте зв’язок із лампою.');
      } finally { b.disabled = false; }
    }
  });
  if (!HALL && chan) chan.addEventListener('message', e => { if (e.data && e.data.hall && view === 'wizard') { if (!wz.hall) { wz.hall = 1; if (wz.step === 2) wizPaint(); } } });

  function enterGame(doc) {
    view = 'game';
    if (doc && doc.v === 2) S = doc;
    opKey = ''; opShell(); renderOp();
  }

  // ---------------------------------------------------------------- boot
  async function boot() {
    try { await db(); } catch (e) { setupCard('', 'Браузер не дозволяє зберігати ігри (IndexedDB)'); return; }
    try { await migrateLegacy(); }
    catch (e) { homeMsg = 'Не вдалося перенести попередню гру: ' + e.message; }
    if (HALL) { hallWait(); startPoll(); return; }
    let s;
    try { s = await call('GET', 'state'); }
    catch (e) {
      if (e.auth) return pair();
      setupCard(`<button class="big" id="retry">Повторити</button><button class="big alt" id="offline">Працювати з іграми без лампи</button>`, 'Лампа не відповідає');
      $('#retry').onclick = () => boot(); $('#offline').onclick = () => { online = false; home(); startPoll(); }; return;
    }
    if (!s?.state || !Array.isArray(s.state.teams)) {
      setupCard('<button class="big" id="retry">Повторити</button><button class="big alt" id="offline">Працювати з іграми без лампи</button>', 'Режим гри недоступний');
      $('#retry').onclick = boot;
      $('#offline').onclick = () => { home(); startPoll(); };
      return;
    }
    lamp = s.state; rev = lamp.rev; online = true;
    syncClock(lamp);
    await showOperator(lamp);
    startPoll();
  }

  async function showOperator(state) {
    const d = state.doc;
    if (state.active && d?.v === 2) {
      let id = d.game;
      if (!id) id = (await listGames()).find(g => g.legacy)?.id;
      if (id && await openGame(id)) {
        enterGame({ ...d, game: id });
        if (!d.game) { dirty = true; save(); }
        return;
      }
    }
    await home();
  }

  function startPoll() {
    if (polling) return;
    polling = true;
    poll();
  }

  function hallWait(text) {
    view = 'hallwait';
    const message = text || 'Очікуємо початку гри з пульта…';
    if ($('#hall-message')?.textContent === message) return;
    setupCard('<div class="note" id="hall-message"></div>', 'Екран залу');
    view = 'hallwait';
    $('#hall-message').textContent = message;
  }
  let nextLibraryLookup = 0;
  async function hallFollow(s) {
    const d = s.doc;
    if (!s.active || d?.v !== 2) { hallWait(); return false; }
    const id = d.game || (await listGames()).find(g => g.legacy)?.id;
    if (id === GID && view === 'hall') return true;
    if (performance.now() < nextLibraryLookup && H.waitFor === id) return false;
    H.waitFor = id;
    nextLibraryLookup = performance.now() + 1200;
    if (!id || !await openGame(id)) {
      hallWait('Гри немає в цьому браузері. Імпортуйте її в «Мої ігри» на цьому пристрої або відкрийте табло в браузері пульта.');
      return false;
    }
    view = 'hall'; H = {}; hallShell(); return true;
  }
  if (HALL && chan) setInterval(() => chan.postMessage({ hall: 1 }), 1500);
  boot();
})();
