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
  const MAXQ = 6;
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
    const ws = () => { for (;;) { while (/\s/.test(s[i])) i++; if (s.startsWith('//', i)) { while (i < s.length && s[i] !== '\n') i++; } else if (s.startsWith('/*', i)) { const end = s.indexOf('*/', i + 2); if (end < 0) throw Error('Незакритий коментар у game.html'); i = end + 2; } else break; } };
    const value = (depth = 0) => {
      if (depth > 64) throw Error('Занадто вкладені дані у game.html');
      ws(); const c = s[i];
      if (c === '[') { i++; const a = []; ws(); while (s[i] !== ']') { a.push(value(depth + 1)); ws(); if (s[i] === ',') { i++; ws(); } } i++; return a; }
      if (c === '{') {
        i++; const o = Object.create(null); ws();
        while (s[i] !== '}') {
          let k; if (s[i] === '"' || s[i] === "'") k = str(); else { const m = /^[\w$]+/.exec(s.slice(i)); if (!m) throw Error('key at ' + i); k = m[0]; i += k.length; }
          ws(); if (s[i] !== ':') throw Error(': at ' + i); i++; o[k] = value(depth + 1); ws(); if (s[i] === ',') { i++; ws(); }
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
    const intro = dom.querySelector('#intro-player source[src]') || dom.querySelector('#intro-player[src]');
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
        g.cats.some(c => !c || typeof c.name !== 'string' || !Array.isArray(c.qs) || c.qs.length > MAXQ ||
          c.qs.some(q => !q || typeof q !== 'object' || Array.isArray(q) || (q.clues && (!Array.isArray(q.clues) || q.clues.some(c => typeof c !== 'string')))))) {
      throw Error('Потрібні 2–8 команд і до шести питань у кожній категорії');
    }
    g.title = typeof g.title === 'string' && g.title.trim() ? g.title : 'Bible Arena';
    g.subtitle = typeof g.subtitle === 'string' ? g.subtitle : '';
    for (const [i,t] of g.teams.entries()) {
      if (!/^#[a-f0-9]{6}$/i.test(t.color)) t.color = PALETTE[i];
      t.members = Array.isArray(t.members) ? t.members.filter(member => member && typeof member.name === 'string') : [];
    }
    g.cards = Array.isArray(g.cards) ? g.cards.filter(card => card && Number.isInteger(card.n) && card.n >= 0 && card.n <= 4).slice(0, 24) : [];
    if (!Array.isArray(g.prizes)) g.prizes = [];
    return g;
  }
  let pack = new Map(), urls = new Map(), G = null, PARTIAL = false;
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
    if (existing && editionOf(existing.game)!==editionOf(game)) {
      const copy=newId();game.libraryId=copy;
      await storeGame({id:copy,game,name:game.title,updated:Date.now(),legacy},assets);return copy;
    }
    if (existing) {
      if (assets.length) { delete existing.partial; await storeGame(existing, assets); }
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
  // ---- one-file game package (.zip): game.json + pictures + videos.
  // Reader: stored and deflated entries (DecompressionStream). Writer: stored
  // entries only — pictures and videos are already compressed.
  const CRC = (() => { const t = new Uint32Array(256); for (let n = 0; n < 256; n++) { let c = n; for (let k = 0; k < 8; k++) c = c & 1 ? 0xedb88320 ^ (c >>> 1) : c >>> 1; t[n] = c >>> 0; } return t; })();
  function crc32(bytes) { let c = 0xffffffff; for (let i = 0; i < bytes.length; i++) c = CRC[(c ^ bytes[i]) & 255] ^ (c >>> 8); return (c ^ 0xffffffff) >>> 0; }
  const MIME = n => /\.png$/i.test(n) ? 'image/png' : /\.jpe?g$/i.test(n) ? 'image/jpeg' : /\.webp$/i.test(n) ? 'image/webp' : /\.gif$/i.test(n) ? 'image/gif' : /\.(mp4|m4v)$/i.test(n) ? 'video/mp4' : /\.mov$/i.test(n) ? 'video/quicktime' : /\.webm$/i.test(n) ? 'video/webm' : /\.json$/i.test(n) ? 'application/json' : /\.html?$/i.test(n) ? 'text/html' : 'application/octet-stream';
  async function readZip(file) {
    const buf = new Uint8Array(await file.arrayBuffer()), v = new DataView(buf.buffer);
    let e = -1;
    for (let i = buf.length - 22; i >= Math.max(0, buf.length - 65557); i--) if (v.getUint32(i, true) === 0x06054b50) { e = i; break; }
    if (e < 0) throw Error('Оберіть ZIP-архів із файлом game.json');
    const count = v.getUint16(e + 10, true); let p = v.getUint32(e + 16, true);
    const out = new Map(), utf = new TextDecoder();
    for (let n = 0; n < count; n++) {
      if (v.getUint32(p, true) !== 0x02014b50) throw Error('Пошкоджений zip-архів');
      const method = v.getUint16(p + 10, true), size = v.getUint32(p + 20, true), nameLen = v.getUint16(p + 28, true), extra = v.getUint16(p + 30, true), note = v.getUint16(p + 32, true), local = v.getUint32(p + 42, true);
      const name = utf.decode(buf.subarray(p + 46, p + 46 + nameLen)); p += 46 + nameLen + extra + note;
      if (name.endsWith('/') || /(^|\/)(__MACOSX|\.)/.test(name)) continue;
      const start = local + 30 + v.getUint16(local + 26, true) + v.getUint16(local + 28, true), raw = buf.subarray(start, start + size);
      let data;
      if (method === 0) data = raw;
      else if (method === 8 && 'DecompressionStream' in window) data = new Uint8Array(await new Response(new Blob([raw]).stream().pipeThrough(new DecompressionStream('deflate-raw'))).arrayBuffer());
      else throw Error('Архів стиснуто непідтримуваним способом. Створіть звичайний .zip');
      out.set(name, new Blob([data], { type: MIME(name) }));
    }
    // A zip of a folder: drop the common top folder.
    const names = [...out.keys()], top = names[0] && names[0].includes('/') ? names[0].split('/')[0] + '/' : '';
    if (top && names.every(k => k.startsWith(top))) return new Map([...out].map(([k, b]) => [k.slice(top.length), b]));
    return out;
  }
  async function writeZip(files) {
    const parts = [], dir = [], enc = new TextEncoder(); let offset = 0;
    for (const [name, blob] of files) {
      const data = new Uint8Array(await blob.arrayBuffer()), nm = enc.encode(name), crc = crc32(data);
      const head = new Uint8Array(30 + nm.length), h = new DataView(head.buffer);
      h.setUint32(0, 0x04034b50, true); h.setUint16(4, 20, true); h.setUint16(6, 0x800, true); h.setUint32(14, crc, true); h.setUint32(18, data.length, true); h.setUint32(22, data.length, true); h.setUint16(26, nm.length, true); head.set(nm, 30);
      const c = new Uint8Array(46 + nm.length), d = new DataView(c.buffer);
      d.setUint32(0, 0x02014b50, true); d.setUint16(4, 20, true); d.setUint16(6, 20, true); d.setUint16(8, 0x800, true); d.setUint32(16, crc, true); d.setUint32(20, data.length, true); d.setUint32(24, data.length, true); d.setUint16(28, nm.length, true); d.setUint32(42, offset, true); c.set(nm, 46);
      parts.push(head, data); dir.push(c); offset += head.length + data.length;
    }
    const size = dir.reduce((n, c) => n + c.length, 0), end = new Uint8Array(22), e = new DataView(end.buffer);
    e.setUint32(0, 0x06054b50, true); e.setUint16(8, dir.length, true); e.setUint16(10, dir.length, true); e.setUint32(12, size, true); e.setUint32(16, offset, true);
    return new Blob([...parts, ...dir, end], { type: 'application/zip' });
  }
  // Keep existing games and sort the most recently opened import first.
  async function promoteGame(id) {
    const rec=await getGame(id);
    if(rec){rec.updated=Date.now();await putGame(rec);}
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
  // R5: the edition fingerprint of the game content. Two files with the same
  // library id but different questions get different fingerprints; the hall
  // and a backup console compare it with the lamp's document.
  function stable(v) {
    if (Array.isArray(v)) return '[' + v.map(stable).join(',') + ']';
    if (v && typeof v === 'object') return '{' + Object.keys(v).filter(k => k !== 'libraryId' && v[k] !== undefined).sort().map(k => JSON.stringify(k) + ':' + stable(v[k])).join(',') + '}';
    return JSON.stringify(v) ?? 'null';
  }
  function editionOf(g) {
    const text = stable(g); let h = 0x811c9dc5;
    for (let i = 0; i < text.length; i++) { h ^= text.charCodeAt(i); h = Math.imul(h, 0x01000193); }
    return (h >>> 0).toString(16).padStart(8, '0');
  }
  let EDITION = '';
  // Files the game refers to that this device does not have (photos, videos).
  function mediaNames(g) {
    const names = new Set([g.logo, g.intro]);
    for (const t of g.teams || []) { names.add(t.img); names.add(t.video); names.add(t.pastorImg); for (const m of t.members || []) names.add(m.img); }
    for (const c of g.cats || []) for (const q of c.qs || []) names.add(q.img);
    for (const p of g.prizes || []) if (p && typeof p === 'object') names.add(p.img);
    return [...names].filter(name => typeof name === 'string' && name);
  }
  function missingMedia() {
    if (!G) return 0;
    let n = 0; for (const name of mediaNames(G)) if (!media(name)) n++;
    return n;
  }
  async function openGame(id) {
    const rec = await getGame(id);
    if (!rec) return false;
    const assets = await loadMedia(id);
    for (const u of urls.values()) if (u) URL.revokeObjectURL(u);
    GID = id; G = validateGame(rec.game); pack = assets; urls = new Map(); PARTIAL = !!rec.partial; EDITION = editionOf(G);
    copyDirty = false; copyTooBig = false; copyRetryAt = 0; copySent = '';
    return true;
  }
  async function saveGame() {
    const id = GID;
    const game = structuredClone({ ...G, libraryId: id });
    const edition = editionOf(G);
    // Edited during a running game: the lamp's document must name the new
    // edition, so the hall and other consoles can see they are out of date.
    if (edition !== EDITION && lamp?.active && S.game === GID) ghPending = true;
    EDITION = edition;
    const rec = (await getGame(id)) || { id };
    copyDirty = true;
    rec.game = game; rec.name = game.title + (game.subtitle ? ' · ' + game.subtitle : ''); rec.updated = Date.now();
    await putGame(rec);
  }

  // ============================================ game copy kept on the lamp
  // The questions live in this browser only. So that another paired phone or PC
  // can take over at any moment, the lamp also keeps a text-only copy of the
  // game (texts, team names, file names; never photos or videos). It is handed
  // out only to a paired operator device, never to the hall screen.
  const COPY_MAX = 40 * 1024, bytesOf = text => new TextEncoder().encode(text).length;
  let copySent = '', copyDirty = true, copySending = false, copyRetryAt = 0, copyTooBig = false, copyTakeover = 0;
  function copyBody() {
    const make = g => JSON.stringify({ ...g, libraryId: GID });
    let text = make(G);
    if (bytesOf(text) > COPY_MAX) text = make({ ...G, teams: G.teams.map(t => ({ ...t, members: [] })) });
    return bytesOf(text) > COPY_MAX ? '' : text;
  }
  async function syncCopy() {
    if (HALL || copySending || !online || !G || !GID || view !== 'game' || !lamp?.active || lamp.doc?.game !== GID || typeof lamp.copy !== 'number') return;
    if (!/^g[a-z0-9]{1,31}$/.test(GID) || performance.now() < copyRetryAt || lamp.copy === 1) return;
    const stored = lamp.copy === 2 && lamp.copyId === GID;
    if (stored && (!copyDirty || PARTIAL)) return; // the common case: nothing to compare on every poll
    const text = copyBody();
    copyTooBig = !text;
    if (!text) return;
    if (stored && copySent === text) { copyDirty = false; return; }
    copySending = true;
    try {
      const r = await call('POST', 'game?id=' + GID, text, 'application/json');
      if (r.res === 'ok') { copySent = text; copyDirty = !!G && copyBody() !== text; } else copyRetryAt = performance.now() + 15000;
    } catch (e) { copyRetryAt = performance.now() + 15000; }
    finally { copySending = false; }
  }
  // "" = fine, otherwise a short warning for the status line.
  function copyWarning() {
    if (!lamp?.active || typeof lamp.copy !== 'number') return '';
    if (editionDiffers()) return 'на цьому пристрої інша редакція гри (Дії → Завершити гру → Взяти з лампи)';
    if (copyTooBig) return 'гра завелика для резерву на лампі';
    if (lamp.copy === 3) return 'резерв гри на лампі не збережено';
    return '';
  }
  // The lamp runs this game, but its document was written from another
  // edition (questions edited on another console, or another file).
  const editionDiffers = () => !!(lamp?.active && lamp.doc?.game === GID && lamp.doc?.gh && EDITION && lamp.doc.gh !== EDITION);
  let ghPending = false;
  // A paired device without the game file asks the lamp for its text copy.
  // keepMedia: this device already has the photos/videos of that game.
  async function fetchLampCopy(id, keepMedia = false) {
    try {
      const r = await call('GET', 'game');
      if (r?.res !== 'ok' || r.id !== id || !r.copy || typeof r.copy !== 'object') return false;
      const game = validateGame(r.copy);
      game.libraryId = id;
      const partial = keepMedia ? (await loadMedia(id)).size === 0 : true;
      await putGame({ id, name: game.title + (game.subtitle ? ' · ' + game.subtitle : ''), updated: Date.now(), game, partial });
      return true;
    } catch (e) { return false; }
  }

  // ================================================================ lamp I/O
  let lamp = null, rev = 0, online = false, scoring = false, commandPending = false;
  // Bound both the request and the body read. Android's native fetch adapter
  // also supports AbortSignal and cancels the corresponding bridge request.
  async function requestJson(path, options, timeout) {
    const controller = new AbortController();
    let timer;
    try {
      return await Promise.race([
        (async () => {
          const response = await fetch(path, { ...options, signal: controller.signal });
          if (response.status === 401 && path.startsWith('/arena/og/api/'))
            throw Object.assign(Error('auth'), { auth: true });
          const data = await response.json();
          if (!data || typeof data !== 'object') throw Error('Invalid lamp response');
          return { response, data };
        })(),
        new Promise((_, reject) => {
          timer = setTimeout(() => { controller.abort(); reject(Error('Lamp timeout')); }, timeout);
        })
      ]);
    } finally { clearTimeout(timer); }
  }
  async function call(method, route, body, type) {
    const { response, data } = await requestJson('/arena/og/api/' + route, {
      method, body, cache: 'no-store', credentials: 'same-origin',
      headers: { 'X-BrainRing': '1', 'Content-Type': type || 'application/x-www-form-urlencoded' }
    }, ANDROID ? (method === 'GET' ? 4500 : 11000) : (method === 'GET' ? 2800 : 5000));
    // Keep structured conflict/rejection responses, but treat unavailable
    // server responses as transport failures instead of losing local state.
    if (response.status >= 500) throw Error('Lamp unavailable (' + response.status + ')');
    return data;
  }
  const form = o => Object.entries(o).map(([k, v]) => k + '=' + encodeURIComponent(v)).join('&');
  // R5 transactions: an operation id makes every write safe to repeat. Lamps
  // with R5 firmware report "srev" (revision on flash); older lamps keep the
  // R4 protocol, which this console still speaks.
  const newTx = () => (crypto.getRandomValues(new Uint32Array(1))[0] >>> 0) || 1;
  const txCapable = () => !!lamp && typeof lamp.srev === 'number';
  const pause = ms => new Promise(done => setTimeout(done, ms));
  let retryNote = '', lastAction = null;
  let lastFail = '', lastBusyReason = 0;
  async function cmd(op, args) {
    if (commandPending || !online) { toast('Зачекайте на зв’язок з лампою'); return false; }
    commandPending = true;
    lastBusyReason = 0;
    requestEpoch++;
    lampLine();
    try {
      const scope = ['arm','hold','resume','second','wrong','again','stop'].includes(op) && lamp?.qid ? { qid: lamp.qid } : {};
      const tx = txCapable() && op !== 'enter' && op !== 'exit' ? { tx: newTx() } : {};
      const body = form(Object.assign({ op }, scope, args || {}, tx));
      let r;
      // With an operation id the same request may be repeated after a lost
      // reply: the lamp answers "dup" instead of applying it twice.
      for (let attempt = 0; ; attempt++) {
        try { r = await call('POST', 'cmd', body); break; }
        catch (e) {
          if (e.auth || !tx.tx || attempt >= 2) throw e;
          retryNote = 'Повторюємо дію…'; lampLine(); await pause(500 * (attempt + 1));
        } finally { retryNote = ''; }
      }
      if (r?.res === 'dup') r.res = 'ok';
      if (r?.state) await takeLamp(r.state);
      else if (r?.res === 'ok') throw Error('Missing command state');
      lastBusyReason = r?.res === 'busy' ? Number(r.why || 0) : 0;
      lastFail = r && r.res === 'ok' ? '' : op + ': ' + (r?.res || 'немає відповіді') + (r?.why ? ' #' + r.why : '');
      if (!r || r.res !== 'ok') toast(({ busy: lastBusyReason === 3 ? 'На лампі залишилась попередня гра. Завершіть її під час старту.' : 'Лампа зайнята (' + lastFail + ') — спробуйте ще раз', off: 'Гра на лампі не запущена', stale: 'Стан змінився — оновлено, повторіть дію', pending: 'Лампа завершує гру…' })[r?.res] || `Лампа не прийняла дію (${lastFail})`);
      return r && r.res === 'ok';
    } catch (e) {
      online = false;
      if (e.auth) location.reload();
      else if (op === 'question' && args?.q) {
        try {
          const current = (await call('GET', 'state')).state;
          if (current?.qid === args.q && current.active) {
            await takeLamp(current); return true;
          }
          if (current) await takeLamp(current);
        } catch {}
      }
      toast('Дію не підтверджено. Чекаємо на стан лампи.');
      return false;
    } finally {
      commandPending = false;
      requestEpoch++;
      lampLine();
    }
  }

  // ================================================================== state
  const fresh = () => ({
    v: 2, screen: 'title', page: 0, used: [], hist: {}, q: null, over: null, revealed: [],
    fx: { shield: 0, guard: null, double: [], second: [] }, cards: { vp: [], pastor: [], shop: [] },
    bets: {}, res: {}, award: {}, scores: false, present: null, dice: null, finale: null, prize: false, video: null, last: null, seq: 1, game: GID
  });
  let S = fresh();
  let saving = false, dirty = false, saveTimer = 0;
  let saveSettled = Promise.resolve(), scoreAwaitingState = false, unconfirmedDoc = null;
  function commit() { S.seq++; if (EDITION) S.gh = EDITION; dirty = true; renderOp(); save(); }
  async function save() {
    clearTimeout(saveTimer);
    if (HALL || saving || !dirty || !lamp?.active) return;
    requestEpoch++;
    saving = true; dirty = false;
    let settled;
    saveSettled = new Promise(done => { settled = done; });
    const body = unconfirmedDoc?.body ?? JSON.stringify(S), expected = unconfirmedDoc?.rev ?? rev;
    const txid = unconfirmedDoc?.tx ?? newTx(), useTx = unconfirmedDoc ? !!unconfirmedDoc.useTx : txCapable();
    let retry = false;
    lampLine();
    try {
      const r = await call('POST', useTx ? 'tx?' + form({ rev: expected, tx: txid }) : 'doc?rev=' + expected, body, 'application/json');
      if ((r.res === 'ok' || r.res === 'dup') && r.state) {
        unconfirmedDoc = null;
        dirty = dirty || JSON.stringify(S) !== body;
        await takeLamp(r.state, true);
      } else if (r.res === 'stale' && r.state) {
        // A lost ACK is distinguishable from another operator's edit only
        // when the complete document and expected revision match.
        const ownWrite = unconfirmedDoc && r.state.rev === unconfirmedDoc.rev + 1 &&
          JSON.stringify(r.state.doc) === unconfirmedDoc.body;
        unconfirmedDoc = null;
        if (ownWrite) {
          dirty = JSON.stringify(S) !== JSON.stringify(r.state.doc);
          await takeLamp(r.state, true);
        } else {
          dirty = false;
          S = r.state.doc?.v === 2 ? structuredClone(r.state.doc) : fresh();
          rev = r.state.rev;
          await takeLamp(r.state, true);
          if (S.game && S.game !== GID) await showOperator(r.state);
          toast('Стан змінився на іншому пульті. Показано стан лампи.');
        }
      } else if (r.res === 'busy') {
        dirty = true; retry = true;
      } else {
        // Reject optimistic changes instead of leaving the operator and hall
        // permanently displaying different documents.
        dirty = false; unconfirmedDoc = null;
        const confirmed = r.state || lamp;
        if (confirmed?.doc?.v === 2) {
          S = structuredClone(confirmed.doc);
          await takeLamp(confirmed, true);
        }
        toast('Лампа відхилила зміни. Перевірте стан гри.');
      }
    } catch (e) {
      if (e.auth) { location.reload(); return; }
      unconfirmedDoc ||= { rev: expected, body, tx: txid, useTx };
      dirty = true; retry = true; online = false;
    } finally {
      saving = false;
      requestEpoch++;
      settled();
      lampLine();
      if (dirty) saveTimer = setTimeout(save, retry ? 1800 : 0);
    }
  }

  // One observable step = one lamp transaction: the next document, score
  // deltas and an optional button operation (question/stop/again) are applied
  // together or not at all. A lost reply is repeated with the same operation id.
  // apply(next) edits a copy of the document, or returns a replacement.
  async function txUpdate(deltas, apply, op, label) {
    if (scoring || scoreAwaitingState) return false;
    scoring = true;
    try {
      const original = S;
      await saveSettled;
      if (dirty) await save();
      if (saving || dirty || S !== original || !online) {
        toast('Зачекайте, доки пульт звірить стан лампи');
        return false;
      }
      let next = structuredClone(S);
      const replaced = apply ? apply(next) : undefined;
      if (replaced && typeof replaced === 'object') next = replaced;
      next.seq = (S.seq || 0) + 1;
      if (EDITION) next.gh = EDITION;
      const scored = Object.keys(deltas || {}).length > 0;
      const query = form({ rev, tx: newTx(), ...(scored ? { score: 1, ...deltas } : {}), ...(op || {}) });
      const body = JSON.stringify(next);
      if(new TextEncoder().encode(body).length>12288){toast('Протокол завеликий · скоротіть записи');return false;}
      requestEpoch++;
      for (let attempt = 0; ; attempt++) {
        try {
          const r = await call('POST', 'tx?' + query, body, 'application/json');
          if (!r?.state) throw Error('missing transaction state');
          if (['ok', 'dup', 'stale'].includes(r.res)) {
            S = r.state.doc?.v === 2 ? structuredClone(r.state.doc) : fresh();
            // Release the console before drawing the result, so the next
            // step's button is usable the moment it appears.
            scoring = false; retryNote = '';
            await takeLamp(r.state, true);
            if (S.game && S.game !== GID) { await showOperator(r.state); return false; }
            if (r.res === 'stale') { toast('Стан змінився на іншому пульті — дію не виконано. Показано стан лампи.'); return false; }
            if (label) lastAction = { rev: r.state.rev, boot: r.state.boot, label };
            return true;
          }
          scoring = false;
          if (r.state.doc?.v === 2) { S = structuredClone(r.state.doc); await takeLamp(r.state, true); }
          toast(r.res === 'off' ? 'Гра на лампі не запущена' : r.res === 'busy' ? 'Лампа завершує гру' : 'Лампа відхилила дію. Перевірте стан гри.');
          return false;
        } catch (error) {
          if (error.auth) { location.reload(); return false; }
          online = false;
          if (attempt >= 5) {
            // Still unknown: the lamp may have applied it. The next state read
            // settles it; the operator never sees a guessed result.
            scoreAwaitingState = true; retryNote = '';
            toast('Лампа не відповідає. Звіримо стан після відновлення зв’язку.');
            return false;
          }
          retryNote = 'Повторюємо дію (' + (attempt + 1) + ')…'; lampLine();
          await pause(400 * (attempt + 1));
        }
      }
    } finally { scoring = false; retryNote = ''; requestEpoch++; renderOp(); }
  }
  async function scoredUpdate(deltas, apply, label) {
    if (lamp?.scoreDoc && txCapable()) return txUpdate(deltas, apply, null, label);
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
          S = r.state.doc?.v === 2 ? structuredClone(r.state.doc) : fresh();
          if (S.game && S.game !== GID) {
            await takeLamp(r.state, true);
            await showOperator(r.state);
          } else await takeLamp(r.state, true);
          if (r.res === 'stale') toast('Стан змінився. Показано стан лампи.');
        } else toast('Лампа не прийняла нарахування');
      } catch (error) {
        scoreAwaitingState = true;
        online = false;
        toast('Звіряємо нарахування після відновлення зв’язку');
      } finally { requestEpoch++; }
    } finally { scoring = false; renderOp(); }
  }

  const T = i => G?.teams[i - 1];
  const teamIds = () => G.teams.map((_, i) => i + 1);
  const color = t => (lamp?.active && lamp.teams[t - 1] && lamp.teams[t - 1].color) || T(t)?.color || PALETTE[0];
  const score = t => (lamp && lamp.teams[t - 1]) ? lamp.teams[t - 1].score : 0;
  const cellId = (c, i) => i < 4 ? c * 4 + i : 1000000 + c * 8 + i;
  const rowsOf = cats => Math.max(1, ...cats.map(c => G.cats[c].qs.length));
  const pages = () => Math.ceil(G.cats.length / 5);
  const pageCats = p => G.cats.map((c, i) => i).slice(p * 5, p * 5 + 5);
  const curQ = () => S.q ? G.cats[S.q.c]?.qs[S.q.i] : null;
  const curCat = () => S.q ? G.cats[S.q.c] : null;
  const pts = q => Number(/^(\d+):/.exec(q.clues?.[S.q?.clue])?.[1]) || (q.pts === '?' || isNaN(Number(q.pts)) ? 100 : Number(q.pts));
  const cardInfo = n => G.cards.find(c => c.n === n) || { n, icon: '🃏', title: 'Карта ' + n, desc: '' };
  const isPh = (...p) => lamp && p.includes(lamp.phase);
  const questionIsCurrent = () => !!(S.q && lamp?.qid === S.q.id);
  const answering = () => questionIsCurrent() && isPh(3, 6) && T(lamp.team) ? lamp.team : 0;
  const clock = { until: 0, left: 0 };
  let lastTimedOut = 0;
  function syncClock(state, previous) {
    if (state.phase === 4 && previous?.phase === 2 && previous.qid === state.qid && clock.until <= performance.now() + 350) lastTimedOut = state.qid;
    if (state.phase === 2) lastTimedOut = 0;
    if (state.hold || ![2,3].includes(state.phase)) { clock.left = 0; return; }
    const left = Math.max(0, state.left);
    const now = performance.now();
    const same = previous && !previous.hold && previous.phase === state.phase && state.qid === previous.qid && left <= previous.left + 250;
    clock.until = same ? Math.min(clock.until, now + left) : now + left;
    clock.left = Math.max(0, clock.until - now);
  }
  function paintClock() {
    if(HALL && lamp?.phase===6 && $('#mentorClock')) $('#mentorClock').textContent='Час вийшов';
    if (!online || !questionIsCurrent() || lamp.hold || !isPh(2,3) || S.q.reveal) return;
    clock.left = Math.max(0, clock.until - performance.now());
    const seconds = Math.ceil(clock.left / 1000);
    const big=!HALL&&$('#time9');if(big){big.textContent=seconds+' с';big.classList.toggle('urgent',seconds<=5);}
    if(isPh(3)){
      const display=HALL?$('#answerSeconds'):$('#lampsec');
      if(display) display.textContent=seconds+' с';
      const mentor=HALL && $('#mentorClock');if(mentor)mentor.textContent=seconds+' с';
      return;
    }
    if (HALL) {
      const ring = $('#qfoot .ring');
      if (!ring) return;
      ring.querySelector('.num').textContent = seconds;
      ring.querySelector('.bar').setAttribute('stroke-dashoffset', 2 * Math.PI * 63 * (1 - Math.min(1, clock.left / ((lamp.window || 30) * 1000))));
      ring.classList.toggle('low', seconds <= 5);
    } else if (view === 'game' && $('#lampsec')) $('#lampsec').textContent = seconds;
  }
  setInterval(paintClock, 55);
  function blockedMask(state = S) {
    let m = 0;
    if (state.fx.shield) teamIds().forEach(t => { if (t !== state.fx.shield) m |= 1 << (t - 1); });
    if (state.fx.guard && state.fx.guard.left > 0) m |= 1 << (state.fx.guard.t - 1);
    return m;
  }
  const freshId = () => (Date.now() % 2000000000) || 1;

  // Pure rules shared by the web console and Android WebView.
  const tournament = {
    written(cat) { return !!cat.auction || (cat.written ?? /числ|цифр|машин.*час|машин.*врем|порядок подій/i.test(cat.name)); },
    rank(scores,i){return 1+scores.filter(v=>v>scores[i]).length;},
    finish(d,cell){
      if(d.q.guardBefore && d.fx.guard && d.q.guardBefore.by===d.fx.guard.by && --d.fx.guard.left<=0)d.fx.guard=null;
      if(d.q.doubles) d.fx.double=d.fx.double.filter(t=>!d.q.doubles.includes(t));
      if(d.q.paper || d.q.bid) (d.minutes??={})[cell]={paper:d.q.paper,bid:d.q.bid,bets:d.q.bid?{...d.bets}:undefined};
    },
    closest(paper,key){
      const entries=Object.entries(paper).filter(([t,v])=>Number.isFinite(v));
      const min=Math.min(...entries.map(([t,v])=>Math.abs(v-key)));
      return entries.filter(([t,v])=>Math.abs(v-key)===min).map(([t])=>+t);
    },
    invalidBet(value, balance) {
      return !Number.isSafeInteger(value) || value<0 || value%50!==0 || value>Math.max(0,balance);
    },
    allocate(ids, auction, state) {
      const deltas = {}, shown = {}, doubled = [];
      for (const t of ids) {
        let v = auction ? (state.res[t]||0)*(state.bets[t]||0) : (state.award[t]||0);
        if (!auction && v>0 && state.fx.double.includes(t)) {v*=2;doubled.push(t);}
        if (v) { deltas['d'+t]=v; shown[t]=v; }
      }
      return {deltas,shown,doubled};
    }
  };
  function validStakes(){
    for(const t of teamIds()){
      if(tournament.invalidBet(S.bets[t]??0,score(t))){
        toast(T(t).name+' · крок 50, максимум '+Math.max(0,Math.floor(score(t)/50)*50));
        $('[data-bet="'+t+'"]')?.focus(); return false;
      }
    }
    if(!teamIds().some(t=>S.bets[t]>0)){toast('Введіть хоча б одну ставку');return false;}
    return true;
  }
  // ================================================================ actions
  // Effects of a question the lamp accepted: replaying a cell discards its
  // previous result; applied cards are consumed exactly once.
  function openQuestion(d) {
    const cell = cellId(d.q.c, d.q.i);
    delete d.hist[cell];
    if (d.last?.cell === cell) d.last = null;
    if(d.fx.guard && !G.cats[d.q.c].auction) d.q.guardBefore={...d.fx.guard};
    if(!G.cats[d.q.c].auction) d.fx.shield = 0;
    if(!G.cats[d.q.c].auction) d.q.doubles=[...d.fx.double];
    d.screen = 'question'; d.over = null;
  }
  let startingQuestion = false, closingQuestion = false;
  const A = {
    screen(s) { S.screen = s; S.over = null; if (s !== 'finale') S.finale = null; commit(); },
    page(p) { S.page = p; if (S.screen !== 'board') S.screen = 'board'; commit(); },
    cell(c, i, replay = false, previewed = false) {
      const cat = G.cats[c], id = cellId(c, i);
      if(G.bibleArena && c>=5 && S.used.filter(n=>n<20).length<20)return toast('Спочатку завершіть перші 20 питань');
      if(G.bibleArena && cat.auction && S.used.filter(n=>n<36).length<36)return toast('Завершіть 36 питань перед аукціоном');
      if(replay && S.fx.guard?.left && !cat.auction) return toast('Під час дії варти продовжуйте питання через паузу');
      if(replay && S.hist[id] && Object.keys(S.hist[id]).length) return toast('Спочатку скасуйте нарахування. Повтор не змінює рахунок.');
      if (!replay && S.used.includes(id)) { menu('used', { c, i }); return; }
      if (cat.auction && !S.revealed.includes(c)) { S.revealed.push(c); S.over = { k: 'auction' }; S.screen = 'board'; commit(); return; }
      if (startingQuestion) return;
      if(G.bibleArena && !cat.auction && !previewed){
        const item=cat.qs[i];
        if(!confirm('Попередній перегляд · '+cat.name+' · '+item.pts+'\n'+strip(item.clues?.[0]||item.q)+'\n\nПоказати залу?'))return;
      }
      if (txCapable() && !cat.auction) {
        // One transaction: the cell is used, the question is open in the
        // document AND the lamp is reading it - or nothing changed at all.
        const q = { c, i, clue: 0, reveal: false, id: freshId() }, blocked = blockedMask();
        startingQuestion = true;
        txUpdate({}, next => {
          if (!replay && !next.used.includes(id)) next.used.push(id);
          next.q = q; next.award = {}; next.res = {};
          openQuestion(next);
        }, { op: 'question', q: q.id, blocked, written:+tournament.written(cat) }).finally(() => { startingQuestion = false; });
        return;
      }
      const previous = S.q, oldAwards = S.award, oldResults = S.res;
      if (!replay) S.used.push(id);
      S.q = { c, i, clue: 0, reveal: false, id: freshId() };
      S.award = {}; S.res = {};
      if (cat.auction) { S.bets = {}; S.screen = 'stakes'; S.over = null; commit(); return; }
      const attempted = S.q.id;
      A.startQuestion().then(ok => {
        if (ok || S.q?.id !== attempted) return;
        if (!replay) S.used = S.used.filter(value => value !== id);
        S.q = previous; S.award = oldAwards; S.res = oldResults;
        renderOp();
      });
    },
    async startQuestion() {
      if (startingQuestion || !S.q || (curCat().auction && !validStakes())) return;
      startingQuestion = true;
      const id = S.q.id;
      if (txCapable()) {
        try { return await txUpdate({}, next => { if (next.q?.id === id) openQuestion(next); }, { op: 'question', q: id, blocked: curCat().auction?0:blockedMask(), written:+tournament.written(curCat()) }); }
        finally { startingQuestion = false; }
      }
      try {
        if (!await cmd('question', { q: id, blocked: blockedMask() }) || S.q?.id !== id) return false;
        A.showQuestion();
        return true;
      } finally { startingQuestion = false; }
    },
    showQuestion() { openQuestion(S); commit(); },
    reopen(c, i) { closeMenu(); A.cell(c, i, true); },
    clue() { const q = curQ(); if (q && !S.q.reveal && q.clues && S.q.clue < q.clues.length - 1) { S.q.clue++; S.award={};commit(); } },
    arm() { if(G.bibleArena && curCat()?.auction && !S.q.bid)return toast('Вкажіть переможця торгів'); if (questionIsCurrent() && isPh(0, 4) && !S.q.reveal) return cmd('arm', { s: 30 }); },
    async wrong() {
      if (!answering() || !online || closingQuestion) return;
      closingQuestion = true;
      try { await cmd('wrong', Number.isInteger(lamp.generation) ? { g: lamp.generation } : undefined); }
      finally { closingQuestion = false; }
    },
    async again(t) {
      if (!S.fx.second.includes(t)) return;
      if (txCapable()) return txUpdate({}, next => { next.fx.second = next.fx.second.filter(x => x !== t); }, { op: 'again', t, ...(S.q && questionIsCurrent() ? { qid: S.q.id } : {}) });
      if (!await cmd('again', { t })) return;
      S.fx.second = S.fx.second.filter(x => x !== t); commit();
    },
    async reveal() {
      if(G.bibleArena && curCat()?.auction && !S.q?.bid)return toast('Спочатку проведіть торги');
      if (!curQ() || !questionIsCurrent() || S.q.reveal || closingQuestion) return;
      closingQuestion = true;
      const q = S.q;
      if (txCapable()) {
        try {
          const t = T(lamp.team) && isPh(3, 6) ? lamp.team : 0, auction = curCat().auction, value = pts(curQ());
          const ok = await txUpdate({}, next => {
            next.q.reveal = true;
            if (t && !auction && !next.award[t]) next.award[t] = value;
          }, { op: 'stop', qid: q.id });
          // The press may have reached the lamp after this console last read
          // it: the stop reply names who answered. Pre-select their points.
          const answered = lamp?.team;
          if (ok && !t && !auction && !lamp.noAward && S.q?.reveal && T(answered) && !S.award[answered] && isPh(3, 6, 4)) { S.award[answered] = value; commit(); }
          return ok;
        } finally { closingQuestion = false; }
      }
      try {
        if (!await cmd('stop', { qid: q.id }) || S.q !== q) return;
        const t = questionIsCurrent() && T(lamp.team) && isPh(3, 6, 4) ? lamp.team : 0;
        S.q.reveal = true;
        if (t && !curCat().auction && !S.award[t]) S.award[t] = pts(curQ());
        commit();
      } finally { closingQuestion = false; }
    },
    bid(t,input){
      if(!curCat()?.auction || !S.bets[t] || !isPh(0) || S.q.reveal)return;
      const old=S.q.bid?.n||0;
      const n=Number(input??prompt('Скільки відповідей? Більше ніж '+old,old+1));
      if(!Number.isSafeInteger(n)||n<=old||n>999)return toast('Потрібна більша ціла заявка');
      S.q.bid={t,n};S.res={};commit();
    },
    sheets(values){
      const b=S.q?.bid;
      if(!b)return;
      const lists=[];
      for(let i=0;i<2;i++){
        const raw=values?.[i]??prompt('Аркуш '+(i+1)+' · через кому або число прийнятих',b.lists?.[i]||'');
        if(raw===null)return;
        if(raw.length>200)return toast('До 200 символів на аркуш');
        lists.push(raw.trim());
      }
      const items=lists.flatMap(x=>x.split(/[,;]/)).map(x=>x.trim().toLowerCase()).filter(Boolean);
      const dup=[...new Set(items.filter((x,i)=>items.indexOf(x)!==i))];
      const decision=values?.[2]??prompt('Потрібно '+b.n+' · унікальних записів '+new Set(items).size+' · повтори: '+(dup.join(', ')||'—')+' · рішення комісії',b.decision||'');
      if(!decision?.trim())return;
      Object.assign(b,{lists,dup,decision:decision.slice(0,100)});S.res={};commit();
    },
    paper(t,input,defer=false){
      const p=S.q.paper??={};
      const numeric=/числ|цифр/i.test(curCat().name);
      const raw=input??prompt(numeric?'Число · порожньо = запізнення':'Порядок літер · порожньо = запізнення',p[t]??'');
      if(raw===null)return;
      const v=raw.trim().toUpperCase().replace(/[–—]/g,'-');
      if(v.length>24 || (v && numeric && !Number.isSafeInteger(Number(v))))return toast('Перевірте відповідь');
      p[t]=v?(numeric?Number(v):v):null;
      S.award={};
      const key=curQ().a;
      const winners=(numeric&&!Number.isFinite(Number(key)))||(!numeric && !/^[A-D–— -]+$/.test(key))?[]:numeric?tournament.closest(p,Number(key)):teamIds().filter(i=>p[i]&&p[i].replace(/[^A-Z]/g,'')===key.replace(/[^A-Z]/g,''));
      if(numeric && winners.length>1 && p[winners[0]]!==Number(key))toast('Однакова відстань · рішення судді');
      else for(const i of winners)S.award[i]=pts(curQ());
      if(!defer)commit();
    },
    award(t, v) {
      if(S.q.paper?.[t]===null || (!curCat().auction && S.fx.guard?.t===t))return toast('Команда не допущена'); S.award[t] = S.award[t] === v ? 0 : v; commit(); },
    res(t,v) {
      if(S.q.bid && S.q.bid.t!==t)return toast('Інша команда виграла торги');
      if(!S.bets[t]) return toast('Команда без ставки');
      S.res = S.res[t]===v ? {} : {[t]:v}; commit();
    },
    bet(t, v) {
      if (!online || scoring || scoreAwaitingState || commandPending || S.screen !== 'stakes') return;
      const value = Number(v);
      if (S.bets[t] === value) return;
      S.bets[t] = value; dirty = true; S.seq++;
      clearTimeout(saveTimer); saveTimer = setTimeout(save, 250);
      lampLine();
    },
    allocation() { return tournament.allocate(teamIds(),curCat().auction,S); },
    score() {
      if (!curQ() || !S.q.reveal) return;
      if(curCat().auction){
        if(!validStakes()) return;
        if(G.bibleArena && (!S.q.bid?.decision || !S.res[S.q.bid.t]))return toast('Внесіть протокол та рішення переможця торгів');
        const actors=teamIds().filter(t=>S.res[t]);
        if(actors.length!==1 || !S.bets[actors[0]] || ![1,-1].includes(S.res[actors[0]]))
          return toast('Позначте результат однієї команди, що виграла торги');
      }
      if(G.bibleArena && !curCat().auction && tournament.written(curCat()) && teamIds().some(t=>S.fx.guard?.t!==t && S.q.paper?.[t]===undefined))return toast('Позначте кожну табличку або запізнення');
      const {deltas, shown, doubled} = A.allocation();
      const cell = cellId(S.q.c, S.q.i);
      const label = Object.entries(shown).map(([t, v]) => T(+t).name + ' ' + (v > 0 ? '+' : '') + v).join(', ') || 'питання без балів';
      return scoredUpdate(deltas, next => {
        tournament.finish(next,cell);
        next.hist[cell] = shown;
        next.last = { s: Date.now(), d: shown, cell, dbl: next.q.doubles || doubled, guard: next.q.guardBefore };
        if(G.bibleArena && next.used.filter(id=>id<20).length===20)next.page=1;
        next.q = null; next.screen = 'board'; next.award = {}; next.res = {};
      }, label);
    },
    async back() {
      if (closingQuestion || scoring) return;
      if(G.bibleArena && S.q?.reveal && (curCat().auction||tournament.written(curCat()))) return toast('Завершіть через протокол і «Зарахувати»');
      if(S.q && !S.q.reveal && S.screen!=='stakes' && !confirm('Скасувати питання та повернути на поле? Для перевірки кнопок оберіть паузу.'))return;
      closingQuestion = true;
      const q = S.q;
      if (txCapable()) {
        try {
          const toBoard = next => {
            if(next.q){
              const cell=cellId(next.q.c,next.q.i);
              if(!next.q.reveal) next.used=next.used.filter(id=>id!==cell);
              else {tournament.finish(next,cell);next.hist[cell]={};next.last={s:Date.now(),d:{},cell,dbl:next.q.doubles,guard:next.q.guardBefore};}
            }
            if(G.bibleArena && next.used.filter(id=>id<20).length===20)next.page=1;
            next.q = null; next.screen = 'board'; next.over = null; };
          // A question the lamp no longer holds (reboot, other console) can
          // always be left; otherwise the buttons stop in the same step.
          return await txUpdate({}, toBoard, q && questionIsCurrent() ? { op: 'stop', qid: q.id } : null);
        } finally { closingQuestion = false; }
      }
      try {
        const notStarted = S.screen === 'stakes' && !questionIsCurrent();
        if ((notStarted || (q && questionIsCurrent() && await cmd('stop', { qid: q.id }))) && S.q === q) {
          if(q&&!q.reveal) S.used=S.used.filter(id=>id!==cellId(q.c,q.i));
          else if(q){const cell=cellId(q.c,q.i); tournament.finish(S,cell); S.hist[cell]={}; S.last={s:Date.now(),d:{},cell,dbl:q.doubles,guard:q.guardBefore};}
          if(G.bibleArena && S.used.filter(id=>id<20).length===20)S.page=1;
          S.q = null; S.screen = 'board'; S.over = null; commit();
        }
      } finally { closingQuestion = false; }
    },
    async card(t, n, target, ci) {
      if(G.bibleArena && S.used.filter(id=>id<36).length>=36 && !S.q)return toast('Карти завершено');
      if(G.bibleArena && (!S.cards.shop.includes(t)||S.cards.vp.includes(t)))return toast('Потрібна невикористана карта');
      if (S.q?.reveal || (S.q && curCat()?.auction) || (G.bibleArena && S.used.length>36)) return toast('В аукціоні карти не діють');
      if(n===2 && S.q && !isPh(0))return toast('Оберіть варту до старту');
      if (n===2 && S.fx.guard?.left) return toast('Попередня варта ще діє');
      const original = S, next = structuredClone(S);
      if (!next.cards.vp.includes(t)) next.cards.vp.push(t);
      if (n === 1) next.fx.shield = t;
      if (n === 2 && target) next.fx.guard = { t: target, left: 2, by: t };
      if (n === 3 && !next.fx.double.includes(t)) next.fx.double.push(t);
      if (n === 4 && !next.fx.second.includes(t)) next.fx.second.push(t);
      if(n===3 && next.q)next.q.doubles=[...next.fx.double];
      next.over = { k: 'card', n, ci: Number.isInteger(ci) && ci >= 0 ? ci : undefined, t, target: target || 0, s: Date.now() };
      // Do not consume or display a hardware card until the lamp accepts it.
      if (txCapable()) {
        let op = null;
        if (next.q && next.screen === 'question' && questionIsCurrent() && isPh(0) && (n === 1 || n === 2)) {
          op = { op: 'question', q: freshId(), blocked: blockedMask(next), written:+!!lamp.written };
          if (n === 1) next.fx.shield = 0;
          if (n === 2 && next.fx.guard) {next.q.guardBefore={...next.fx.guard}; }
          next.q.id = op.q;
        }
        closeMenu();
        return txUpdate({}, () => next, op, 'карта «' + cardInfo(n).title + '» · ' + T(t).name);
      }
      if (next.q && next.screen === 'question' && questionIsCurrent() && isPh(0) && (n === 1 || n === 2)) {
        const blocked = blockedMask(next);
        const id = freshId();
        if (!await cmd('question', { q: id, blocked }) || S !== original) return;
        if (n === 1) next.fx.shield = 0;
        if (n === 2 && next.fx.guard) next.q.guardBefore={...next.fx.guard};
        next.q.id = id;
      }
      S = next; closeMenu(); commit();
    },
    pastor(t) {
      if(!S.q || S.q.reveal || curCat()?.auction || !questionIsCurrent() || S.cards.pastor.includes(t)) return toast('Допомога зараз недоступна');
      if(!lamp.written && (!isPh(3) || answering()!==t)) return toast('Наставника можна запросити за 5 секунд після натискання');
      if(lamp.written && !isPh(0,2)) return toast('Час на відповідь завершено');
      return txUpdate({}, next=>{next.cards.pastor.push(t);next.over={k:'pastor',t};},
        lamp.written?null:{op:'mentor',qid:S.q.id,t});
    },
    shop(t) {
      if (S.cards.shop.includes(t)) return;
      if(G.bibleArena && ![12,20].includes(S.used.length))return toast('Магазин після 3-го та 5-го кола');
      if(S.q) return toast('Магазин доступний між питаннями');
      if(score(t)<300) return toast('Для покупки потрібно 300 балів');
      if(!confirm(T(t).name+' · списати 300 балів за карту?')) return;
      return scoredUpdate({ ['d' + t]: -300 }, next => {
        next.cards.shop.push(t);
        next.last = { s: Date.now(), d: { [t]: -300 }, shop: t };
      }, 'магазин · ' + T(t).name + ' −300');
    },
    adjust(t, d) {
      return scoredUpdate({ ['d' + t]: d }, next => {
        next.last = { s: Date.now(), d: { [t]: d } };
      }, 'поправка · ' + T(t).name + ' ' + (d > 0 ? '+' : '') + d);
    },
    // Any amount, for a mistake the fixed ±50/±100 buttons cannot fix.
    adjustBy(t) {
      const raw = prompt('Команда «' + T(t).name + '»: скільки балів додати? Мінус — зняти (наприклад 150 або -75)', '');
      if (raw === null) return;
      const text = String(raw).replace(/[−–—]/g, '-').replace(/\s/g, '');
      const v = /^[+-]?\d{1,5}$/.test(text) ? parseInt(text, 10) : NaN;
      if (!Number.isInteger(v) || !v) { toast('Введіть ціле число від −99999 до 99999'); return; }
      return A.adjust(t, v);
    },
    // Takes back the last award (or card purchase) and, for a question, puts the cell back on the board.
    undo(note) {
      const last = S.last;
      if (!last || last.undone || !last.d || S.q || S.screen === 'question' || S.screen === 'stakes') return;
      const deltas = {};
      for (const t of Object.keys(last.d)) deltas['d' + t] = -last.d[t];
      const reason=(note??prompt('Причина скасування · '+lastText(last)))?.trim().slice(0,100);
      if(!reason)return;
      return scoredUpdate(deltas, next => {
        (next.corrections??=[]).push({cell:last.cell,d:last.d,reason,record:next.minutes?.[last.cell]});
        next.corrections=next.corrections.slice(-3);
        if (Number.isInteger(last.cell)) {
          if(G.bibleArena)next.page=last.cell<20?0:1;
          if(next.minutes)delete next.minutes[last.cell];
          next.used = next.used.filter(x => x !== last.cell); delete next.hist[last.cell];
          if(last.guard && (!next.fx.guard || next.fx.guard.by===last.guard.by)) next.fx.guard={...last.guard};
          for (const t of last.dbl || []) if (!next.fx.double.includes(t)) next.fx.double.push(t);
        }
        if (last.shop) next.cards.shop = next.cards.shop.filter(x => x !== last.shop);
        next.last = { s: Date.now(), d: Object.fromEntries(Object.entries(last.d).map(([t, v]) => [t, -v])), undone: true };
      }, 'скасування: ' + lastText(last));
    },
    results() { menu('results'); },
    exportResults() { return saveResults(); },
    printResults() { window.print(); },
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
    async takeLampEdition() {
      if (!confirm('Замінити питання на цьому пристрої текстом гри з лампи? Фото й відео цього пристрою залишаться.')) return;
      closeMenu();
      if (await fetchLampCopy(GID, true) && await openGame(GID)) { opShell(); renderOp(); toast('Текст гри оновлено з лампи', true); }
      else toast('Не вдалося взяти гру з лампи');
    },
    async newGame() {
      if (saving || dirty || !confirm('Скинути рахунок і відкрити нову гру?')) return;
      closeMenu();
      if (await cmd('reset') && await cmd('teams', teamArgs())) { S = fresh(); commit(); }
    },
    async exitMode() {
      if (!confirm('Завершити гру й вийти з режиму «Покоління 12–18»?')) return;
      // Let the last change reach the lamp first instead of refusing to exit.
      for (let i = 0; i < 20 && (saving || dirty); ++i) { if (dirty && !saving) save(); await saveSettled; await new Promise(done => setTimeout(done, 250)); }
      try {
        const r = await call('POST', 'cmd', form({op:'exit'}));
        if (r.res === 'ok' && !r.state?.active) { location.reload(); return; }
        if (r.res !== 'pending') { toast('Лампа не вийшла з режиму'); return; }
        for (let i = 0; i < 40; ++i) {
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
    app.onclick = unlock;
    if(!ANDROID){
      const nav=document.createElement('details');nav.className='project8';
      nav.innerHTML='<summary aria-label="Екран залу">•••</summary><div><button id="full8">На весь екран · F</button><button id="larger8" aria-pressed="false">Збільшити фото</button></div>';
      $('.hall').appendChild(nav);
      nav.onclick=e=>e.stopPropagation();
      $('#full8').onclick=()=>{
        const action=document.fullscreenElement?document.exitFullscreen?.():document.documentElement.requestFullscreen?.();
        action?.catch(()=>{});nav.open=false;
      };
      $('#larger8').onclick=e=>{
        const on=$('#stage').classList.toggle('large8');
        e.currentTarget.setAttribute('aria-pressed',String(on));
        e.currentTarget.textContent=on?'Звичайний розмір':'Збільшити фото';
        nav.open=false;
      };
      nav.ontoggle=()=>{if(nav.open)$('#full8').textContent=document.fullscreenElement?'Вийти з повного екрана':'На весь екран · F';};
      $('#stage').addEventListener('click',()=>nav.open=false);
    }
    window.onkeydown = e => {
      if (e.key.toLowerCase() === 'f' && !e.repeat && !e.ctrlKey && !e.altKey && !e.metaKey) {
        e.preventDefault();
        const action = document.fullscreenElement ? document.exitFullscreen?.() : document.documentElement.requestFullscreen?.();
        action?.catch(() => {});
      }
      unlock();
    };
  }
  function once(key, name, fn) { if (H[name] !== key) { H[name] = key; fn(); } }
  function layer(name) { for (const e of document.querySelectorAll('.layer')) e.classList.toggle('on', e.id === 'L-' + name); }

  function stripHTML() {
    return teamIds().map(t => {
      const fx = [];
      if (S.fx.double.includes(t)) fx.push('<span>⚡ ×2</span>');
      if (S.fx.second.includes(t)) fx.push('<span>шанс</span>');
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
        const rows = rowsOf(cats);
        grid.style.gridTemplateRows = `110px repeat(${rows},1fr)`;
        let h = cats.map(c => { const cat = G.cats[c]; const hide = cat.auction && !S.revealed.includes(c); return `<div class="cat ${hide ? 'mystery' : ''}">${hide ? '?' : esc(cat.name)}</div>`; }).join('');
        for (let r = 0; r < rows; r++) h += cats.map(c => {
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
      once(JSON.stringify([S.q.c, S.q.i, S.q.id,S.q.clue]), 'qhead', () => {
        const points = q.clues?pts(q):Number(q.pts);
        const visible = !cat.hidePts && !cat.auction && q.pts !== '' && q.pts !== null && Number.isFinite(points);
        const n = Math.abs(points), tail = n % 100, one = n % 10;
        const unit = !Number.isInteger(n) || (tail >= 11 && tail <= 14) ? 'балів' : one === 1 ? 'бал' : one >= 2 && one <= 4 ? 'бали' : 'балів';
        const label = visible ? cat.name + ' · ' + points + ' ' + unit : cat.name;
        $('#qhead').innerHTML = `<span class="question-meta">${esc(label)}</span><span class="question-caption">Питання №${S.used.length}</span>`;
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
      if(lamp?.hold) foot='<div class="status">Технічна пауза</div>';
      else if (answeringTeam) foot = `<div class="hall-answering" style="--team-color:${color(live)}"><span class="hall-answering-label">${isPh(6)?"Час вийшов":"Відповідає"} <b id="answerSeconds"></b></span><strong class="hall-answering-name">${esc(answeringTeam.name)}</strong></div>`;
      else {
        const ready = questionIsCurrent();
        const open = ready && isPh(2);
        const ended = ready && isPh(4);
        if (!online) foot = '<div class="status">Немає зв’язку з лампою</div>';
        else if (open) {
          const C = 2 * Math.PI * 63;
          foot = `<div class="ring"><svg viewBox="0 0 150 150" aria-hidden="true"><circle class="track" cx="75" cy="75" r="63"/><circle class="bar" cx="75" cy="75" r="63" stroke-dasharray="${C}"/></svg><div class="num"></div></div><div class="status go">${lamp.written?'Записуйте відповіді':'Тисніть кнопки!'}</div>`;
        } else foot = `<div class="status">${ended ? (cat.auction ? 'Перевірка відповідей' : lastTimedOut === S.q.id ? 'Час вийшов' : 'Кнопки закриті') : 'Слухайте питання'}</div>`;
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
      <div class="chart">${teamIds().map(t => `<div class="bar" style="--c:${color(t)}"><div class="v">${finale ? '?' : score(t)+' · №'+tournament.rank(sc,t-1)}</div><div class="tube"><div class="fill"></div></div><div class="n">${esc(T(t).name)}</div></div>`).join('')}</div>`;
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
      const w = $('#winner'); w.textContent = '' + winners.map(t => T(t).name).join(' та ') + ' 🏆'; w.classList.add('on');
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
    const o = lamp?.hold?null:S.over, box = $('#over');
    const key = JSON.stringify(o);
    if (H.over === key) return; H.over = key;
    box.classList.toggle('on', !!o);
    if (!o) { setTimeout(() => { if (!S.over || lamp?.hold) box.innerHTML = ''; }, 400); return; }
    if (o.k === 'card') {
      const c = (o.ci != null && G.cards[o.ci]) || cardInfo(o.n);
      box.innerHTML = `<div class="acard"><div class="who">${o.t ? esc(T(o.t)?.name) : ''}</div><div class="no">${o.n ? 'КАРТА №' + o.n : 'КАРТА'}</div><div class="ic">${esc(c.icon)}</div><div class="ttl">${esc(c.title)}</div><div class="ds">${esc(c.desc)}</div>${o.target ? `<div class="tg">⛔ ${esc(T(o.target)?.name)}</div>` : ''}</div>`;
    } else if (o.k === 'pastor') {
      const img = T(o.t)?.pastorImg;
      box.innerHTML = `<div class="pastor"><b id="mentorClock" style="position:absolute;right:5%;top:6%;font-size:42px"></b>${img && media(img) ? `<img src="${media(img)}" alt="">` : `<div class="acard"><div class="ic">🙏</div><div class="ttl">Підказка наставника</div><div class="ds">${esc(T(o.t)?.name)}</div></div>`}</div>`;
    } else if (o.k === 'dice') {
      const face = n => { const pos = { 1: [4], 2: [0, 8], 3: [0, 4, 8], 4: [0, 2, 6, 8], 5: [0, 2, 4, 6, 8], 6: [0, 2, 3, 5, 6, 8] }[n]; let h = ''; for (let k = 0; k < 9; k++) h += pos.includes(k) ? `<i class="${n === 1 ? 'r' : ''}"></i>` : '<span></span>'; return `<div class="face f${n}">${h}</div>`; };
      const die = () => `<div class="die">${[1, 2, 3, 4, 5, 6].map(face).join('')}</div>`;
      box.innerHTML = `<div class="dice">${die()}${die()}</div>`;
      const rot = { 1: [0, 0], 2: [-90, 0], 3: [0, -90], 4: [0, 90], 5: [90, 0], 6: [180, 0] };
      const ds = box.querySelectorAll('.die');
      requestAnimationFrame(() => setTimeout(() => [o.a, o.b].forEach((v, i) => { ds[i].style.transform = `rotateX(${1440 + rot[v][0]}deg) rotateY(${1440 + rot[v][1]}deg)`; }), 50));
    } else if (o.k === 'shop') {
      box.innerHTML = `<div style="text-align:center"><div class="bigtitle" style="font-size:80px;margin-bottom:40px">Arena Cards · 300</div><div style="display:flex;gap:30px">${G.cards.map((c, i) => `<div class="acard" style="width:400px;padding:36px 26px;animation-delay:${i * 0.08}s"><div class="no">${c.n ? 'КАРТА №' + c.n : 'КАРТА'}</div><div class="ic" style="font-size:100px">${esc(c.icon)}</div><div class="ttl" style="font-size:36px">${esc(c.title)}</div><div class="ds" style="font-size:24px">${esc(c.desc)}</div></div>`).join('')}</div></div>`;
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
  // Panel selection stays on this device. Never send navigation to the hall.
  let panelPhase = '';
  function selectPanel(n) {
    const root = $('#desk');
    if (!root) return;
    root.dataset.panel = n;
    root.querySelectorAll('[data-panel-id]').forEach(b => b.setAttribute('aria-pressed', String(b.dataset.panelId === n)));
    if (matchMedia('(max-width:1100px)').matches) $('#c' + n).scrollTop = 0;
  }
  function deskOverview() {
    const cats = pageCats(S.page);
    const ids = cats.flatMap(c => G.cats[c].qs.map((_, i) => cellId(c,i)));
    const left = ids.filter(id => !S.used.includes(id)).length;
    const order = teamIds().sort((a,b) => score(b) - score(a));
    const best = score(order[0]), low = Math.min(0,score(order.at(-1)));
    const span = Math.max(1, Math.max(0,best) - low);
    const next = Array.from({length: pages()}, (_,i) => (S.page+i+1)%pages())
      .find(p => pageCats(p).some(c => G.cats[c].qs.some((_,i) => !S.used.includes(cellId(c,i)))));
    const lead = best - score(order[1]);
    return `<section class="box pace"><h4>Раунд ${S.page+1}<span class="sp"></span>${ids.length-left} / ${ids.length}</h4>
      <div class="track"><i style="width:${100*(ids.length-left)/(ids.length||1)}%"></i></div>
      <strong>${left ? 'Оберіть питання' : next == null ? 'Поле завершено' : 'Раунд завершено'}</strong>
      ${left ? '<span>Питань на полі · '+left+(G.bibleArena&&!S.q?' · Коло '+(1+Math.floor(S.used.length/4)):'')+'</span>' : next == null ? '<button class="btn gold" data-a="results">Переглянути підсумки</button>' : '<button class="btn gold" data-a="page" data-p="'+next+'">До раунду '+(next+1)+' →</button>'}
      </section><section class="box standings"><h4>Турнірна таблиця<span class="sp"></span><small>Лише пульт</small></h4>
      ${order.map(t => `<div class="standing" style="--team:${color(t)}"><b>${1+order.filter(j=>score(j)>score(t)).length}</b><div>${esc(T(t).name)}<div class="track"><i style="margin-left:${100*(Math.min(0,score(t))-low)/span}%;width:${100*Math.abs(score(t))/span}%"></i></div></div><strong>${score(t)}</strong></div>`).join('')}
      <div class="hint">${lead ? 'Відрив від другого місця · '+lead : 'На першому місці · '+order.filter(t=>score(t)===best).length}</div></section>
      <div class="box keys"><kbd>Пробіл</kbd> Кнопки <kbd>W</kbd> Невірно <kbd>Enter</kbd> Відповідь / бали</div>`;
  }
  function lostNote() {
    let text = '';
    try { text = sessionStorage.getItem('br-lost') || ''; sessionStorage.removeItem('br-lost'); } catch {}
    return text ? `<div class="lostnote" role="alert">⚠ Лампа перезапустилася раніше, ніж зберегла останню дію: «${esc(text)}». Перевірте рахунок і за потреби повторіть її.<button class="btn sm" data-a="dismissLost">Зрозуміло</button></div>` : '';
  }
  function opShell() {
    panelPhase = '';
    app.innerHTML = `<div class="op" id="desk"><header>
      <div class="top"><span class="dot" id="dot"></span><span class="t">${esc(G.title)}</span><span class="s">${esc(G.subtitle)}</span><span class="sp"></span>
        <span class="linkstatus" id="linkstatus" role="status" aria-live="polite"></span>
        <span class="hallstatus" id="hallstatus" role="status" hidden></span>
        <span class="btnwarn" id="btnwarn" role="status"></span>
        <span class="onair" id="onair"></span>
        <button class="btn sm more" aria-expanded="false" aria-controls="deskTools">Меню ▾</button>
        <div id="deskTools"><button class="btn sm" data-a="help8">Як вести гру</button><button class="btn sm teal" data-a="hallwin">Відкрити екран залу</button>
        <button class="btn sm" data-a="results">Підсумки</button>
        <button class="btn sm" data-a="editor">✏ Редагувати</button>
        <button class="btn sm" data-a="home">☰ Головна</button>
        <button class="btn sm red" data-a="menu-game">Завершити гру</button></div></div>
      ${lostNote()}
      ${PARTIAL ? `<div class="partial" role="note">Гру відновлено з копії на лампі: питання, відповіді й рахунок працюють${missingMedia() ? ', а фото й відео на цьому пристрої немає. Щоб повернути їх, завантажте файл гри (.zip) на головній.' : '.'}</div>` : ''}
      <div id="guide8"></div></header>
      <div id="flow9"></div><nav class="panels" aria-label="Розділи пульта">${['Поле','Питання','Команди'].map((label,i)=>`<button data-panel-id="${i+1}" aria-controls="c${i+1}">${label}</button>`).join('')}</nav>
      <div class="main"><div class="col" id="c1"></div><div class="col" id="c2"></div><div class="col" id="c3"></div></div>
      <div id="menu"></div><div class="toast" id="toast"></div></div>`;
    if (opBound) return; opBound = true;
    app.addEventListener('click', onClick);
    app.addEventListener('focusout', e => { if (e.target.dataset.bet || e.target.dataset.tcolor) { opKey = ''; setTimeout(renderOp, 0); } });
    app.addEventListener('change', e => { const t = e.target; if (t.dataset.bet) A.bet(+t.dataset.bet, t.value); });
    app.addEventListener('input', e => { const t = e.target; if (t.dataset.bet) A.bet(+t.dataset.bet, t.value); });
    addEventListener('keydown', onKey);
  }
  function renderOp() {
    if (ghPending && view === 'game' && online && !saving && !dirty && lamp?.active && S.game === GID) {
      ghPending = false;
      if (S.gh !== EDITION) { commit(); return; }
    }
    if (HALL || !G || !$('#c1')) return;
    const key = JSON.stringify([S, menuState, lamp && lamp.teams.map(t => [t.score, t.color]), lamp && lamp.btn, lamp && [lamp.phase,lamp.hold,lamp.tested,lamp.pass,lamp.written,lamp.team, lamp.blocked, lamp.mask, lamp.falseStarts]]);
    if (key === opKey) { lampLine(); return; }
    opKey = key;
    updatePanel($('#guide8'),guide8());
    const mid=$('nav [data-panel-id="2"]');
    mid.textContent=S.q?(S.screen==='stakes'?'Ставки':S.q.reveal?'Бали':'Питання'):'Огляд';
    const phase = ['question','stakes','present','finale','prize'].includes(S.screen) ? S.screen + (S.q?.id || '')+(S.q?.reveal?'done':'')+(lamp?.hold?'hold':'') : 'field';
    if (panelPhase !== phase) {
      panelPhase = phase;
      selectPanel(phase === 'field' ? '1' : '2');
      $('#c2').scrollTop = 0;
    }
    const returning = S.q && !['question','stakes'].includes(S.screen);
    updatePanel($('#c1'), boardOp());
    const resume = returning ? `<button class="btn gold" data-a="screen" data-s="${curCat()?.auction && !questionIsCurrent() && !S.q.reveal ? 'stakes' : 'question'}">↩ Повернутися до питання</button>` : '';
    updatePanel($('#c2'), resume + centerOp());
    updatePanel($('#c3'), teamsOp());
    flow9();
    updatePanel($('#menu'), menuState ? menuHTML() : '');
    updatePanel($('#onair'), 'В залі: <b>' + esc(onAir()) + '</b>');
    lampLine();
  }
  // Reuse the real actions, including all state guards and keyboard bindings.
  function flow9(){
    const bar=$('#flow9'), center=$('#c2');
    center.classList.toggle('timed9',!!$('#time9'));
    const actions=[];
    const pick=(a,label,kind='gold')=>{
      const el=center.querySelector('[data-a="'+a+'"]:not(:disabled)');
      if(el)actions.push([el,label,kind]);
    };
    if(S.q&&S.screen==='stakes')pick('startQuestion','Показати тему');
    else if(S.q&&S.screen==='question'){
      if(lamp?.hold)pick('resume','Продовжити');
      else if(S.q.reveal){
        const cat=curCat(),bid=S.q.bid,amount=A.allocation().shown;
        if(cat.auction && bid && !bid.decision)pick('sheets','Перевірити аркуші');
        else if(cat.auction && bid && !S.res[bid.t]){
          for(const el of center.querySelectorAll('[data-a="res"][data-t="'+bid.t+'"]'))actions.push([el,el.dataset.v==='1'?'Зарахувати ставку':'Зняти ставку',el.dataset.v==='1'?'green':'red']);
        }else if(!cat.auction&&tournament.written(cat)&&teamIds().some(t=>S.fx.guard?.t!==t&&S.q.paper?.[t]===undefined))pick('papers','Внести відповіді');
        else pick('score',Object.keys(amount).length?'Зарахувати '+Object.values(amount).map(signed).join(' / ')+' і до поля':'Завершити без балів');
      }else if(answering()){
        pick('wrong','Неправильно','red');pick('reveal','Правильно','green');
      }else if(isPh(0))pick('arm',lamp.written?'Почати запис · 30 с':'Відкрити кнопки · 30 с','green');
      else if(isPh(2))pick('hold','Пауза');
      else if(isPh(4))pick('reveal','Показати відповідь');
    }
    for(const el of center.querySelectorAll('.docked9'))el.classList.remove('docked9');
    const key=JSON.stringify([actions.map(x=>[x[0].dataset.a,x[1]]),S.q?.id,answering(),lamp?.phase]);
    if(bar._key!==key||actions.some((x,i)=>bar.children[i]?._action!==x[0])){
      bar._key=key;bar.replaceChildren();
      for(const [el,label,kind] of actions){
        const b=document.createElement('button');b.className='btn '+kind;b.textContent=label;b._action=el;b.dataset.flow=el.dataset.a;
        b.onclick=()=>{
          const now=performance.now();
          if(el.isConnected&&!el.disabled&&!menuState&&(!bar.lastTap||now-bar.lastTap>300)){
            bar.lastTap=now;el.click();
          }
        };
        bar.append(b);
      }
    }
    for(const [el] of actions)el.classList.add('docked9');
  }
  function updatePanel(panel, html) {
    if (!panel || panel._html === html) return;
    const focused = document.activeElement;
    if (panel.contains(focused) && (focused?.dataset?.bet || focused?.dataset?.tcolor)) {
      opKey = ''; // defer only this panel, not the entire console
      return;
    }
    const action = panel.contains(focused) && focused?.dataset?.a ? focused.outerHTML : null;
    const scroll = panel.scrollTop;
    panel.innerHTML = html;
    panel._html = html;
    panel.scrollTop = scroll;
    if (action) {
      const equivalent = [...panel.querySelectorAll('[data-a]')].find(e => e.outerHTML === action);
      equivalent?.focus({ preventScroll: true });
    }
  }
  function onAir() {
    const s = { title: 'Титул', board: 'Поле', question: 'Питання', stakes: 'Ставки', chart: 'Рахунок', finale: 'Фінал', prize: 'Приз', present: 'Команди', video: 'Інтро' }[S.screen] || S.screen;
    const o = S.over ? ' + ' + ({ card: 'карта', pastor: 'пастор', dice: 'кубики', shop: 'магазин', auction: 'аукціон' }[S.over.k] || '') : '';
    return s + o;
  }
  function boardOp() {
    const cats = pageCats(S.page);
    let g = cats.map(c => { const cat = G.cats[c]; return `<div class="mcat">${cat.auction && !S.revealed.includes(c) ? '? ' : ''}${esc(cat.name)}</div>`; }).join('');
    for (let r = 0, rows = rowsOf(cats); r < rows; r++) g += cats.map(c => {
      const q = G.cats[c].qs[r]; if (!q) return '<div></div>';
      const id = cellId(c, r), used = S.used.includes(id), h = S.hist[id] || {};
      const dots = Object.keys(h).map(t => `<i style="background:${h[t] > 0 ? color(+t) : '#555'}"></i>`).join('');
      const cur = S.q && S.q.c === c && S.q.i === r;
      return `<button class="mcell ${used ? 'used' : ''} ${cur ? 'cur' : ''}" data-a="cell" data-c="${c}" data-i="${r}" aria-label="${esc(G.cats[c].name)} · ${r+1} · ${esc(q.pts)}${used?' · зіграно':''}" title="${esc(strip(q.q || (q.clues || [])[0]))}">${used?'✓':G.cats[c].mystery?'№'+(r+1):esc(q.pts)}${dots ? `<small>${dots}</small>` : ''}</button>`;
    }).join('');
    const tabs = Array.from({ length: pages() }, (_, p) => `<button class="btn sm ${S.page === p ? 'on' : ''}" data-a="page" data-p="${p}">Раунд ${p + 1}</button>`).join('');
    return `<div class="box"><h4>Поле<span class="sp"></span><span class="tabs">${tabs}</span></h4>
      <div class="mgrid" style="grid-template-columns:repeat(${cats.length},1fr)">${g}</div>
      <div class="hint">${G.bibleArena?'Оберіть суму для перегляду питання. Позначка ✓ означає, що питання вже зіграли.':'Оберіть суму, щоб показати питання в залі.'}</div>
      ${S.last && S.last.d && !S.last.undone && !S.q ? `<div class="row lastrow"><span class="hint" style="flex:1">Останнє: ${esc(lastText(S.last))}</span><button class="btn sm red" data-a="undo">Скасувати дію</button></div>` : ''}</div>
      <div class="box stage8"><h4>Екран залу</h4><div class="row">
        <button class="btn sm ${S.screen === 'title' ? 'on' : ''}" data-a="screen" data-s="title">Заставка</button>
        <button class="btn sm" data-a="intro" ${G.intro && media(G.intro) ? '' : 'disabled'}>Інтро</button>
        <button class="btn sm ${S.screen === 'present' ? 'on' : ''}" data-a="menu-present">Команди</button>
        <button class="btn sm ${S.screen === 'board' ? 'on' : ''}" data-a="screen" data-s="board">▦ Поле</button>
        <button class="btn sm ${S.screen === 'chart' ? 'on' : ''}" data-a="scores">Рахунок</button>
        <button class="btn sm ${S.over && S.over.k === 'dice' ? 'on' : ''}" data-a="dice">Кубики</button>
        <button class="btn sm ${S.over && S.over.k === 'shop' ? 'on' : ''}" data-a="over" data-k="shop">Магазин</button>
        <button class="btn sm ${S.screen === 'finale' ? 'on' : ''}" data-a="finale">Фінал</button>
        <button class="btn sm ${S.screen === 'prize' ? 'on' : ''}" data-a="prize">Приз</button>
      </div>
      <div class="row" style="margin-top:8px">
        <button class="btn sm ${S.scores ? 'on' : ''}" data-a="toggleScores">${S.scores ? 'Рахунок видно в залі' : 'Рахунок схований у залі'}</button>
        ${S.over ? '<button class="btn sm red" data-a="close">✕ Прибрати з екрана <kbd>Esc</kbd></button>' : ''}
      </div></div>`;
  }
  function centerOp() {
    if(lamp?.hold && S.q) return questionOp();
    const s = S.screen;
    if (s === 'finale') return `<div class="box"><h4>Фінал</h4>${!S.finale || S.finale.stage === 'ask' ? `<div class="qq">У залі: «Хто переможець?»</div><button class="btn gold" data-a="finaleRun">Дізнатися результат</button>` : `<div class="qq">Інтрига ~13 с, потім переможець і конфеті.</div><button class="btn gold" data-a="prize">Далі: приз</button>`} <button class="btn" data-a="screen" data-s="board">До поля</button></div>`;
    if (s === 'prize') return `<div class="box"><h4>Приз</h4>${S.prize ? '<div class="qq">Приз відкривається…</div>' : '<button class="btn gold" data-a="prizeOpen">Показати приз</button>'} <button class="btn" data-a="screen" data-s="board">До поля</button></div>`;
    if (s === 'present') return `<div class="box"><h4>Представлення команд</h4><div class="row">${teamIds().map(t => `<button class="btn ${S.present && S.present.t === t ? 'on' : ''}" data-a="present" data-t="${t}" style="border-left:5px solid ${color(t)}">${esc(T(t).name)}${T(t).video ? ' 🎬' : ''}</button>`).join('')}</div>
      <div class="row" style="margin-top:10px">${S.present && S.present.video ? '<button class="btn" data-a="presentCard">Пропустити відео → картка</button>' : ''}<button class="btn teal" data-a="presentAll">Усі команди разом</button><button class="btn gold" data-a="screen" data-s="board">Почати гру ▶</button></div></div>`;
    if (s === 'stakes' && S.q) {
      return `<div class="box"><h4>Аукціон · ставки</h4><div class="award">${teamIds().map(t => `<div class="arow"><span class="nm"><i style="background:${color(t)}"></i>${esc(T(t).name)} <small style="color:var(--mute)">(${score(t)})</small></span>
        <input class="stakein" type="number" min="0" max="${Math.max(0,score(t))}" step="50" inputmode="numeric" aria-label="Ставка · ${esc(T(t).name)}" data-bet="${t}" value="${S.bets[t] || ''}" placeholder="0"><button type="button" class="btn sm" data-a="stakesMax" data-t="${t}">Макс.</button></div>`).join('')}</div>
        <div class="hint">Крок 50. Нуль або порожнє поле — пропуск. Суми бачить лише ведучий.</div>
        <div class="row" style="margin-top:12px"><button class="btn gold" data-a="startQuestion">Відкрити тему торгів →</button><button class="btn" data-a="back">Скасувати</button></div></div>`;
    }
    if (s === 'question' && S.q) return questionOp();
    if (S.q) return '<div class="box">Поточне питання · ' + esc(curCat()?.name || '') + '</div>';
    return deskOverview();
  }
  function questionOp() {
    const cat = curCat(), q = curQ(), auction = cat.auction;
    let body = '';
    if (q.clues) body = q.clues.map((c, k) => `<div class="qq" style="font-size:17px;opacity:${k <= S.q.clue ? 1 : .35}">${k <= S.q.clue ? '' : ''}${rich(c)}</div>`).join('');
    else body = `${q.img ? `<img class="qimgop" src="${media(q.img)}" alt="">` : ''}<div class="qq">${rich(q.q)}</div>`;
    const clueBtn = !S.q.reveal && q.clues && S.q.clue < q.clues.length - 1 ? `<button class="btn teal" data-a="clue">Наступна підказка (${S.q.clue + 2}/${q.clues.length})</button>` : '';
    const live = answering();
    const again = S.fx.second.filter(t => lamp && !(lamp.mask & (1 << (t - 1))) && t !== live);
    if(lamp?.hold && questionIsCurrent()){
      return `<div class="box"><h4>Пауза · перевірка кнопок</h4>
      <div class="qq">${esc(cat.name)} · ${live?esc(T(live).name):'Поточне питання'} ${lamp.left>=0?' · '+Math.ceil(lamp.left/1000)+' с':''}</div>
      <p>Натисніть кнопки по черзі. Черга, спроби та бали збережені.</p>
      ${teamIds().map(t=>`<div class="qq" style="border-left:4px solid ${color(t)};padding-left:12px">${esc(T(t).name)} · ${lamp.tested&(1<<(t-1))?'✓ Є сигнал':'Чекаємо'}</div>`).join('')}
      <button class="btn green" data-a="resume">Продовжити питання</button>${isPh(2)&&!lamp.written&&lamp.mask?'<button class="btn" data-a="renew">Ще 30 с для допущених</button>':''}</div>`;
    }
    let ctrl = `<div class="row">`;
    if(lamp && 'hold' in lamp && !S.q.reveal && questionIsCurrent()){
      ctrl+='<button class="btn" data-a="hold">Пауза</button>';
      if(isPh(4) && !lamp.mask && lamp.pass===1 && !lamp.written && teamIds().some(t=>!(lamp.blocked&(1<<(t-1)))))
        ctrl+='<button class="btn teal" data-a="second">Друге коло · 30 с</button>';
    }
    if (isPh(0, 4) && (lamp.mask || lamp.written) && !S.q.reveal && (!auction||!G.bibleArena||S.q.bid)) ctrl += `<button class="btn green" data-a="arm">${isPh(4)?'Ще 30 с':lamp.written?'Почати запис · 30 с':'Відкрити кнопки · 30 с'} <kbd>Пробіл</kbd></button>`;
    if(live && !auction && !S.cards.pastor.includes(live) && isPh(3)) ctrl += `<button class="btn teal" data-a="pastor" data-t="${live}">Наставник · 30 с</button>`;
    if (live) ctrl += `<button class="btn red" data-a="wrong">✖ Невірно — далі інші <kbd>W</kbd></button>`;
    if(!lamp?.written && !S.q.reveal) again.filter(t=>S.fx.guard?.t!==t).forEach(t => ctrl += `<button class="btn" data-a="again" data-t="${t}" style="border-color:#7b2cbf">Другий шанс: ${esc(T(t).name)}</button>`);
    ctrl += `</div>`;
    if(auction){
      const b=S.q.bid;
      ctrl+='<div class="qq">'+(b?esc(T(b.t).name)+' · '+b.n+' відповідей · '+S.bets[b.t]:'Торги за кількість відповідей')+'</div>';
      if(isPh(0)&&!S.q.reveal)ctrl+=teamIds().filter(t=>S.bets[t]).map(t=>`<button class="btn sm" data-a="bid" data-t="${t}">↑ ${esc(T(t).name)}</button>`).join('');
      if(b && S.q.reveal)ctrl+='<button class="btn" data-a="sheets">Два аркуші · комісія</button> '+esc(b.decision||'');
    }else if(S.q.reveal && tournament.written(cat)){
      ctrl+='<button class="btn gold" data-a="papers">Таблички · '+Object.keys(S.q.paper||{}).length+' з '+teamIds().filter(t=>S.fx.guard?.t!==t).length+'</button>';
    }
    if(!auction && !S.q.reveal && !lamp?.written && lamp)ctrl+='<div class="elig8">'+teamIds().map(t=>'<span style="--c:'+color(t)+'">'+esc(T(t).name)+'<small>'+(S.fx.guard?.t===t?'Варта':live===t?'Відповідає':lamp.falseStarts&(1<<(t-1))?'Фальстарт':lamp.blocked&(1<<(t-1))?'Недоступно':lamp.mask&(1<<(t-1))?(isPh(0)?'До старту':'Може натиснути'):'Спроба або черга')+'</small></span>').join('')+'</div>';
    let award = '';
    if (S.q.reveal) {
      const {shown} = A.allocation();
      award = `<div class="box" style="margin-top:12px"><h4>${auction ? 'Рішення за ставкою' : 'Нарахування'}</h4><div class="award">` + teamIds().map(t => {
        const x2 = !auction && S.fx.double.includes(t) ? '<span class="x2">×2</span>' : '';
        const first = questionIsCurrent() && lamp.team === t && isPh(3, 4, 6);
        const chips = S.q.paper?.[t]===null?'Запізнення':!auction && S.fx.guard?.t===t?'Варта':auction && S.q.bid && S.q.bid.t!==t?'Без змін':auction
          ? `<span style="color:var(--mute);font-weight:800;margin-right:6px">${S.bets[t] || 0}</span><button class="chip ok ${S.res[t] === 1 ? 'on' : ''}" data-a="res" data-t="${t}" data-v="1">+${S.bets[t]}</button><button class="chip no ${S.res[t] === -1 ? 'on' : ''}" data-a="res" data-t="${t}" data-v="-1">−${S.bets[t]}</button>`
          : [...new Set([pts(q), 100, 200, 300, 400])].sort((a, b) => a - b).map(v => `<button class="chip ${S.award[t] === v ? 'on' : ''}" data-a="award" aria-pressed="${S.award[t]===v}" data-t="${t}" data-v="${v}">${v}</button>`).join('');
        return `<div class="arow ${first ? 'first' : ''}"><span class="nm"><i style="background:${color(t)}"></i>${esc(T(t).name)} ${x2}${shown[t] ? `<small class="forecast">${score(t)} ${signed(shown[t])} → ${score(t)+shown[t]}</small>` : ''}</span><span class="chips">${chips}</span></div>`;
      }).join('') + `</div><div class="row" style="margin-top:12px"><button class="btn gold" data-a="score">${Object.keys(shown).length?'Зарахувати й до поля':'Завершити без балів'} <kbd>Enter</kbd></button>${!auction&&Object.keys(shown).length?'<button class="btn" data-a="clear8">Зняти вибір</button>':''}</div></div>`;
    }
    return `<div class="box"><h4><span class="qcat">${esc(cat.name)}</span><span class="sp"></span>${cat.hidePts || auction ? '' : `<b style="color:var(--gold)">${esc(q.clues?pts(q):q.pts)}</b>`}</h4>
      ${S.q.reveal?'<details><summary>Текст питання</summary>'+body+'</details>':body+clueBtn}
      <div class="lampline"><div class="lamp" id="lampdot"></div><div class="txt" id="lamptxt"></div><div class="sec" id="lampsec"></div></div>
      <div class="ctrl8">${ctrl}</div>
      <div class="qa" style="margin-top:12px"><small class="answerScope">${S.q.reveal ? 'Відповідь у залі' : 'Відповідь · лише для ведучого'}</small>${rich(q.a)}</div>
      ${S.q.reveal ? '' : `<div class="row verdict8" style="margin-top:12px"><button class="btn ${live||isPh(4)?'gold':''}" ${auction&&G.bibleArena&&!S.q.bid?'disabled':''} data-a="reveal">${live?'Правильно · показати відповідь':auction?'До перевірки відповідей':'Показати відповідь залу'} <kbd>Enter</kbd></button><button class="btn" data-a="back">Скасувати питання</button></div>`}
      </div>${award}`;
  }
  // A team colour is picked by clicking its circle; the lamp and buttons follow.
  const hex6 = c => /^#[0-9a-f]{6}$/i.test(c) ? c.toLowerCase() : '#888888';
  const swatch = (t, cls, label) => `<label class="swatch ${cls || ''}" style="background:${hex6(color(t))}" title="Змінити колір">${label || ''}<input type="color" data-tcolor="${t}" value="${hex6(color(t))}"></label>`;
  document.addEventListener('change', async e => {
    const t = +e.target.dataset?.tcolor; if (!t || !G?.teams[t - 1]) return;
    const c = e.target.value;
    G.teams[t - 1].color = c; saveGame();
    if (lamp?.active) await cmd('color', { t, c: c.slice(1) });
    if (view === 'wizard') wizPaint(); else if (view === 'game') renderOp();
  });
  function teamsOp() {
    return `<div class="box"><h4>Команди</h4><div style="display:grid;gap:8px">${teamIds().map(t => {
      const fx = [];
      if (S.cards.pastor.includes(t)) fx.push('Допомогу використано'); if (S.cards.vp.includes(t)) fx.push('Карту зіграно'); if (S.fx.double.includes(t)) fx.push('⚡ ×2'); if (S.fx.second.includes(t)) fx.push('шанс'); if (S.fx.shield === t) fx.push('🛡 щит на наступне');
      if (S.fx.guard && S.fx.guard.t === t) fx.push('⛔ заблоковано ' + S.fx.guard.left);
      return `<div class="tcard ${answering() === t ? 'live' : ''}" style="--c:${color(t)}"><div class="h">${swatch(t)}<b>${esc(T(t).name)}</b>${btnBadge(t)}<span class="sc">${score(t)}</span></div>
        <div class="r">
          ${canMentor8(t)?`<button class="btn sm teal" data-a="pastor" data-t="${t}">Наставник</button>`:''}
          ${canCard8(t)?`<button class="btn sm teal" data-a="menu-card" data-t="${t}">Зіграти карту</button>`:''}
          ${canBuy8(t)?`<button class="btn sm" data-a="shop" data-t="${t}">Карта · −300</button>`:''}
          <button class="btn sm" data-a="teamTools" data-t="${t}">Змінити бали</button></div>
        <div class="fx">${fx.join(' · ')}</div></div>`;
    }).join('')}</div></div>`;
  }
  // Link and battery of the paired buttons, as reported by the lamp (operator view).
  const btnOf = role => (lamp?.btn || []).find(b => b.r === role);
  function btnBadge(t) {
    if (!Array.isArray(lamp?.btn)) return '';
    const b = btnOf(t - 1);
    if (!b) return '<span class="bt dim" title="Кнопку цієї команди не прив’язано до лампи">кнопки немає</span>';
    if (b.l === 0) return '<span class="bt bad" title="Лампа не чує кнопку">⚠ немає зв’язку</span>';
    const level = b.b < 0 ? '' : ' ' + b.b + '%';
    const cls = b.b >= 0 && b.b <= 10 ? 'bad' : b.b >= 0 && b.b <= 20 ? 'warn' : '';
    return `<span class="bt ${cls}" title="${b.l === 2 ? 'Кнопка спить і прокинеться від натискання' : 'Кнопка на зв’язку'}">${b.l === 2 ? 'Сон' : 'Заряд'}${level}</span>`;
  }
  // Problems worth a glance mid-game: a team button the lamp cannot hear, or a nearly empty one.
  function btnProblems() {
    if (!Array.isArray(lamp?.btn)) return [];
    const out = [];
    for (const b of lamp.btn) {
      const name = b.r === 32 ? 'ведучого' : T(b.r + 1) ? '«' + T(b.r + 1).name + '»' : '';
      if (!name) continue;
      if (b.l === 0) out.push('кнопка ' + name + ': немає зв’язку');
      else if (b.b >= 0 && b.b <= 10) out.push('кнопка ' + name + ': заряд ' + b.b + '%');
    }
    return out;
  }
  const signed = v => (v > 0 ? '+' : v < 0 ? '−' : '') + Math.abs(v);
  const lastText = l => Object.keys(l.d).map(t => (T(+t)?.name || 'Команда ' + t) + ' ' + signed(l.d[t])).join(', ');
  // Everything the lamp scored, per team and per question, from the page's own history.
  function protocol() {
    const sums = {}, rows = [];
    G.cats.forEach((cat, c) => cat.qs.forEach((q, i) => {
      const h = S.hist[cellId(c, i)];
      if (!h) return;
      const got = Object.keys(h).filter(t => h[t]).map(t => ({ t: +t, v: h[t] }));
      for (const x of got) sums[x.t] = (sums[x.t] || 0) + x.v;
      rows.push({ cat: cat.name, pts: q.pts, q: strip(q.q || (q.clues || [])[0] || ''), got });
    }));
    const board = teamIds().map(t => ({ t, name: T(t).name, score: score(t), asked: sums[t] || 0 }))
      .sort((a, b) => b.score - a.score);
    board.forEach((x, i) => {
      x.rank = i && board[i - 1].score === x.score ? board[i - 1].rank : i + 1;
      x.other = x.score - x.asked;
    });
    return { board, rows };
  }
  const csvCell = v => typeof v === 'number' && Number.isFinite(v) ? String(v) : '"' + String(v ?? '').replace(/^(?=\s*[=+@-])/, "'").replace(/"/g, '""') + '"';
  function resultsCsv() {
    const { board, rows } = protocol();
    const out = [['Місце', 'Команда', 'Рахунок', 'За питання', 'Інші нарахування (магазин, ручні виправлення)'].map(csvCell).join(';')];
    board.forEach(x => out.push([x.rank, x.name, x.score, x.asked, x.other].map(csvCell).join(';')));
    out.push('', ['Категорія', 'Балів у питанні', 'Питання', 'Команда', 'Нараховано'].map(csvCell).join(';'));
    for (const r of rows) {
      if (!r.got.length) out.push([r.cat, r.pts, r.q, '', 0].map(csvCell).join(';'));
      for (const x of r.got) out.push([r.cat, r.pts, r.q, T(x.t).name, x.v].map(csvCell).join(';'));
    }
    out.push('', 'Протокол · команда за номером столу, null = запізнення');
    for(const [id,data] of Object.entries(S.minutes||{}))out.push([G.cats[Math.floor(id/4)]?.name,1+id%4,JSON.stringify(data)].map(csvCell).join(';'));
    for(const item of S.corrections||[])out.push(['Скасування',JSON.stringify(item)].map(csvCell).join(';'));
    return '\ufeff' + out.join('\r\n') + '\r\n';
  }
  async function saveResults() {
    const name = ('brainring-results-' + new Date().toISOString().slice(0, 16).replace(/[:T]/g, '-') + '.csv');
    const text = resultsCsv();
    try {
      if (ANDROID && window.brAndroidFiles) await window.brAndroidFiles.save(name, 'text/csv', text);
      else {
        const u = URL.createObjectURL(new Blob([text], { type: 'text/csv;charset=utf-8' }));
        const a = document.createElement('a'); a.href = u; a.download = name; document.body.appendChild(a); a.click(); a.remove();
        setTimeout(() => URL.revokeObjectURL(u), 4000);
      }
      toast('Підсумки збережено: ' + name, true);
    } catch (e) { if (e?.name !== 'AbortError') toast('Не вдалося зберегти: ' + (e.message || e)); }
  }
  function resultsHTML() {
    const { board, rows } = protocol();
    return `<div class="menu results" data-a="closeMenu"><div class="box" data-stop="1"><h4>Підсумки гри<span class="sp"></span><button class="btn sm" data-a="closeMenu">✕</button></h4>
      <table class="rtab"><thead><tr><th>#</th><th>Команда</th><th>Рахунок</th><th>За питання</th><th>Інше</th></tr></thead><tbody>${board.map(x =>
        `<tr><td>${x.rank}</td><td><i style="background:${color(x.t)}"></i>${esc(x.name)}</td><td><b>${x.score}</b></td><td>${x.asked}</td><td>${x.other ? signed(x.other) : '—'}</td></tr>`).join('')}</tbody></table>
      <div class="hint">«Інше» — магазин карт і ручні виправлення балів: різниця між рахунком на лампі та сумою за питання.</div>
      <div class="rlist">${rows.length ? rows.map(r => `<div class="rrow"><span class="rc">${esc(r.cat)} · ${esc(r.pts)}</span><span class="rq">${esc(r.q).slice(0, 90)}</span><span class="rg">${r.got.length ? r.got.map(x => `<b style="color:${color(x.t)}">${esc(T(x.t).name)} ${signed(x.v)}</b>`).join(' · ') : '<em>ніхто</em>'}</span></div>`).join('') : '<div class="hint">Ще жодне питання не зіграно.</div>'}</div>
      <div class="row" style="margin-top:10px"><button class="btn gold" data-a="exportResults">⬇ Зберегти таблицю (CSV)</button>${ANDROID ? '' : '<button class="btn" data-a="printResults">🖨 Друк</button>'}<button class="btn" data-a="closeMenu">Закрити</button></div></div></div>`;
  }
  function menuHTML() {
    const m = menuState;
    if (m.k === 'card') return `<div class="menu" data-a="closeMenu"><div class="box" data-stop="1"><h4>Карта команди «${esc(T(m.t).name)}»<span class="sp"></span><button class="btn sm" data-a="closeMenu">✕</button></h4>
      ${m.n === 2 ? `<div class="qq" style="font-size:16px">Кого блокує «${esc(cardInfo(2).title)}» на 2 питання?</div><div class="row">${teamIds().filter(t => t !== m.t).map(t => `<button class="btn" data-a="card" data-t="${m.t}" data-n="2" data-ci="${m.ci ?? ''}" data-target="${t}" style="border-left:5px solid ${color(t)}">${esc(T(t).name)}</button>`).join('')}</div>`
        : `<div class="cardopts">${G.cards.map((c, i) => `<button class="cardopt" data-a="${c.n === 2 ? 'pickTarget' : 'card'}" data-t="${m.t}" data-n="${c.n}" data-ci="${i}"><div class="i">${esc(c.icon)}</div><b>${esc(c.title)}</b><span>${esc(c.desc)}</span></button>`).join('')}</div>`}
      <div class="hint">Карта одразу з’явиться в залі, а лампа застосує її до кнопок.</div></div></div>`;
    if (m.k === 'present') { A.screen('present'); menuState = null; return ''; }
    if (m.k === 'results') return resultsHTML();
    if (m.k === 'game') return `<div class="menu" data-a="closeMenu"><div class="box" data-stop="1"><h4>Гра<span class="sp"></span><button class="btn sm" data-a="closeMenu">✕</button></h4>
      <div class="qq" style="font-size:15px">Папка гри: ${esc(G.title)} ${esc(G.subtitle)} · ${G.cats.length} категорій · ${G.teams.length} команди</div>
      ${editionDiffers() ? `<div class="err" style="text-align:left">Питання на цьому пристрої відрізняються від редакції, яку веде лампа (змінено на іншому пульті або завантажено інший файл).${lamp.copy === 2 && lamp.copyId === GID ? ' <button class="btn sm gold" data-a="takeLampEdition">Взяти текст гри з лампи</button>' : ' Відкрийте на цьому пристрої той самий файл гри.'}</div>` : ''}
      <div class="row"><button class="btn red" data-a="newGame">Почати спочатку (скинути рахунок і поле)</button><button class="btn" data-a="changeFolder">Головна</button><button class="btn gold" data-a="exitMode">Завершити гру</button></div></div></div></div>`;
    if (m.k === 'used') { const q = G.cats[m.c].qs[m.i]; return `<div class="menu" data-a="closeMenu"><div class="box" data-stop="1"><h4>Питання вже зігране</h4><div class="qq" style="font-size:16px">${esc(G.cats[m.c].name)} · ${esc(q.pts)}</div><div class="hint">Повтор доступний лише без нарахованих балів. Для перевірки кнопок використовуйте паузу в питанні.</div><div class="row" style="margin-top:10px"><button class="btn gold" data-a="reopen" data-c="${m.c}" data-i="${m.i}">Зіграти ще раз</button><button class="btn" data-a="closeMenu">Скасувати</button></div></div></div>`; }
    return '';
  }
  // R5: "Збережено" only when the lamp reports the revision on flash. Short
  // gaps while it writes (a press, a timer) are not shown as a problem.
  let unsavedSince = 0;
  function savedLabel() {
    if (!txCapable()) return 'Підключено';
    if (lamp.storageError) return '⚠ Лампа не може зберегти гру';
    const saved = lamp.durable === true && lamp.srev >= lamp.rev;
    if (saved) { unsavedSince = 0; return '✓ Збережено'; }
    if (!unsavedSince) unsavedSince = performance.now();
    return performance.now() - unsavedSince > 1500 ? 'Зберігаємо на лампі…' : '✓ Збережено';
  }
  // What the hall screen confirmed (it reports every poll through the lamp).
  let hallLagSince = 0;
  function hallState() {
    if (!txCapable()) return ['', ''];
    const h = lamp.hall;
    if (!h || h.age > 5000) return ['off', 'Зал не підключено'];
    if (h.e === 2) return ['warn', 'Зал: немає гри на пристрої'];
    if (h.e === 3) return ['warn', 'Зал чекає гру'];
    if (h.e === 1) return ['warn', 'Зал: інша редакція гри'];
    const behind = (lamp.doc?.seq || 0) > h.seq;
    if (!behind) hallLagSince = 0; else if (!hallLagSince) hallLagSince = performance.now();
    if (behind && performance.now() - hallLagSince > 3000) return ['warn', 'Зал відстає'];
    if (h.m) return ['warn', 'Зал: бракує файлів — ' + h.m];
    return ['ok', 'Зал ✓'];
  }
  function menu(k, extra) { menuState = Object.assign({ k }, extra || {}); opKey = ''; renderOp(); }
  function closeMenu() { menuState = null; opKey = ''; }
  function lampLine() {
    const flow=$('#flow9');
    if(flow)for(const b of flow.children)b.disabled=!online||scoring||scoreAwaitingState||commandPending;
    if(!online&&$('#time9'))$('#time9').textContent='—';
    const d = $('#lampdot'), tx = $('#lamptxt'), sc = $('#lampsec');
    $('#dot') && $('#dot').classList.toggle('on', online && (view==='home'||lamp?.active));
    const status = $('#linkstatus');
    if (status) {
      const label = retryNote ? retryNote : !online ? 'Відновлюємо зв’язок…' : scoreAwaitingState ? 'Звіряємо рахунок' :
        commandPending ? 'Виконуємо дію…' : saving || dirty ? 'Синхронізація…' : savedLabel();
      const warn = online ? copyWarning() : '';
      const text = warn ? label + ' · ⚠ ' + warn : label;
      if (status.textContent !== text) status.textContent = text;
      status.classList.toggle('offline', !online);
      status.classList.toggle('warn', (!!warn || !!lamp?.storageError) && online);
      status.classList.toggle('saved', online && text === '✓ Збережено');
    }
    const hs = $('#hallstatus');
    if (hs) {
      const [kind, text] = hallState();
      if (hs.textContent !== text) hs.textContent = text;
      hs.className = 'hallstatus ' + kind;
      hs.hidden = !text;
    }
    const warn = $('#btnwarn');
    if (warn) { const p = online ? btnProblems() : []; const text = p.length ? '⚠ ' + p.join(' · ') : ''; if (warn.textContent !== text) warn.textContent = text; }
    if (!d || !lamp) return;
    if (!online) { d.style.background = '#e63946'; d.style.boxShadow = 'none'; tx.textContent = 'Немає зв’язку з лампою'; sc.textContent = ''; return; }
    if(lamp.hold){tx.textContent='Технічна пауза';sc.textContent='';return;}
    const t = answering();
    if (t) { d.style.background = color(t); d.style.boxShadow = '0 0 18px ' + color(t); tx.textContent = (isPh(6)?'Час вийшов · рішення ведучого · ':'Відповідає · ') + T(t).name; sc.textContent = '';paintClock(); }
    else if (questionIsCurrent() && isPh(2)) { d.style.background = '#fff'; d.style.boxShadow = '0 0 18px #fff'; tx.textContent = lamp.written?'Письмові відповіді':lamp.pass===2?'Друге коло':'Кнопки відкриті'; paintClock(); }
    else {
      d.style.background = '#1d2131'; d.style.boxShadow = 'none';
      const fs = teamIds().filter(i => questionIsCurrent() && lamp.falseStarts & (1 << (i - 1)));
      const bl = teamIds().filter(i => questionIsCurrent() && (lamp.blocked & (1 << (i - 1))) && !fs.includes(i));
      tx.textContent = !S.q ? 'Очікуємо питання' : S.q.reveal || (questionIsCurrent() && isPh(4)) ? (!S.q.reveal && curCat()?.auction ? 'Перевірка відповідей' : lastTimedOut === S.q.id ? 'Час вийшов' : 'Кнопки закриті') : 'Читання питання' + (fs.length ? ' · фальстарт: ' + fs.map(i => T(i).name).join(', ') : '') + (bl.length ? ' · заблоковано: ' + bl.map(i => T(i).name).join(', ') : '');
      sc.textContent = '';
    }
  }
  function canMentor8(t){
    return S.q&&!S.q.reveal&&!curCat().auction&&!S.cards.pastor.includes(t)&&questionIsCurrent()&&
      (lamp.written?isPh(0,2):isPh(3)&&answering()===t);
  }
  function canBuy8(t){
    return !S.q&&score(t)>=300&&!S.cards.shop.includes(t)&&(!G.bibleArena||[12,20].includes(S.used.length));
  }
  function canCard8(t){
    return G.cards.length&&!S.q?.reveal&&!curCat()?.auction&&(!G.bibleArena||
      (S.cards.shop.includes(t)&&!S.cards.vp.includes(t)&&(S.used.length<36||!!S.q)));
  }
  function guide8(){
    const count=G.cats.reduce((sum,c)=>sum+c.qs.length,0);
    const n=S.used.length,cat=curCat(),live=answering(),choose=G.bibleArena&&n<36?T(n%4+1):null;
    const title=lamp?.hold?'Пауза':S.q?(S.screen==='stakes'?'Прийміть ставки':S.q.reveal?'Перевірте бали':
      live?(isPh(6)?'Час вийшов · ':'Відповідає · ')+T(live).name:isPh(2)?(lamp.written?'Команди пишуть':'Кнопки відкриті'):
      isPh(4)?'Час вийшов':cat.auction&&!S.q.bid?'Проведіть торги':'Прочитайте питання'):
      n===count?'Усі питання зіграно':G.bibleArena&&n>=36?'Аукціон':choose?'Обирає '+choose.name:'Оберіть питання';
    const timed=S.q&&!S.q.reveal&&!lamp?.hold&&questionIsCurrent()&&isPh(2,3);
    const info=S.q?cat.name+(cat.auction?'':' · '+pts(curQ())):n+' / '+count+' зіграно';
    const next=G.bibleArena&&!S.q&&n===20&&S.page===0;
    const action=S.q?'<button data-a="return8">До питання →</button>':n===count?'<button data-a="results">Підсумки →</button>':
      next?'<button data-a="page" data-p="1">Раунд 2 →</button>':S.screen==='title'?'<button data-a="goBoard8">Показати поле →</button>':'';
    return `<div class="guideRow"><strong>${esc(title)}</strong>${timed?'<b id="time9"></b>':'<span>'+esc(info)+'</span>'}${action}</div>
      <div class="progress8"><i style="width:${100*Math.max(0,n-(S.q?1:0))/Math.max(count,1)}%"></i></div>`;
  }
  function sheet8(title,content,ok,apply,ready){
    if(document.querySelector('dialog[open]'))return;
    const d=document.createElement('dialog'),stamp=JSON.stringify([GID,S.q?.id,S.seq,S.screen,lamp?.generation]);
    d.className='sheet8';d.setAttribute('aria-labelledby','sheetTitle');
    d.innerHTML=`<form><div class="sheetHead"><div><div class="kicker">ЛИШЕ НА ПУЛЬТІ</div><h3 id="sheetTitle">${esc(title)}</h3></div><button type="button" aria-label="Закрити" class="btn" id="cancel8">×</button></div><div class="sheetBody">${content}</div><div class="sheetFoot"><div role="alert" class="err"></div><button type="submit" class="btn gold">${esc(ok)}</button></div></form>`;
    document.body.appendChild(d);const f=d.querySelector('form');
    d.addEventListener('close',()=>d.remove(),{once:true});d.querySelector('#cancel8').onclick=()=>d.close();
    f.onsubmit=e=>{
      e.preventDefault();
      const error=d.querySelector('.err');
      if(apply && (view!=='game'||!online||lamp?.hold||commandPending||scoring||scoreAwaitingState||stamp!==JSON.stringify([GID,S.q?.id,S.seq,S.screen,lamp?.generation]))) {
        error.textContent='Стан гри змінився. Закрийте вікно й перевірте дані.';return;
      }
      const msg=apply?.(f);
      if(typeof msg==='string'){error.textContent=msg;return;}
      d.close();
    };
    ready?.(f);d.showModal();
  }
  function preview8(c,i){
    const cat=G.cats[c],q=cat.qs[i];
    sheet8(cat.name+' · '+q.pts,`<p class="sub8">${tournament.written(cat)?'Пишуть усі · 30 с':'Кнопки · 30 с на натискання, 5 с на відповідь'}</p>
      ${q.img&&media(q.img)?'<img alt="Зображення питання" src="'+media(q.img)+'">':''}
      <div class="previewQ">${rich(q.clues?.[0]||q.q)}</div><div class="key8">Відповідь ведучому <b>${rich(q.a)}</b></div>`,
      'Показати питання залу',()=>{A.cell(c,i,false,true);});
  }
  function help8(){
    sheet8('Як вести гру',`<ol><li>На полі оберіть категорію й суму. Перевірте текст перед показом залу.</li><li>Прочитайте питання. Увімкніть кнопки або спільний таймер.</li><li>Для помилкової відповіді натисніть «Невірно». Для правильної відкрийте відповідь та перевірте бали.</li><li>Якщо не працює кнопка, натисніть «Пауза». Спроби збережуться.</li><li>На вкладці команд доступні бали, карти й допомога. Останнє нарахування можна скасувати на полі.</li></ol><p class="sub8">Пробіл — відлік · W — помилка · Enter — відповідь або бали · Esc — закрити</p>`,'Зрозуміло');
  }
  function undo8(){
    if(S.last?.d&&!S.last.undone&&!S.q)return A.undo('Скасовано ведучим');
  }
  function teamTools8(t){
    const initial=score(t);
    sheet8(T(t).name,`<div class="change8">${initial} → <b id="after8">${initial}</b></div>
      <label>Зміна рахунку<input name="delta" placeholder="+100 або −50" type="number" step="1" min="-99999" max="99999" required></label>
      <div class="row">${[-100,-50,50,100].map(x=>`<button type="button" class="btn" data-delta="${x}">${signed(x)}</button>`).join('')}</div>`,'Застосувати зміну',f=>{
      const n=Number(f.elements.delta.value);
      if(!n||!Number.isSafeInteger(n))return 'Вкажіть зміну в балах';
      if(score(t)!==initial)return 'Рахунок уже змінився. Відкрийте команду знову.';
      A.adjust(t,n);
    },f=>{
      const input=f.elements.delta;
      input.oninput=()=>f.querySelector('#after8').textContent=initial+Number(input.value);
      for(const b of f.querySelectorAll('[data-delta]'))b.onclick=()=>{input.value=+b.dataset.delta;input.oninput();};
    });
  }
  function papers8(){
    const ids=teamIds().filter(t=>S.fx.guard?.t!==t),numeric=/числ|цифр/i.test(curCat().name);
    sheet8('Відповіді команд',`<div class="key8">Ключ <b>${esc(curQ().a)}</b></div><p class="sub8">${numeric?'Введіть число для кожної команди. Найближчі відповіді визначаться автоматично.':'Введіть послідовність латинськими літерами, наприклад BDAC.'}</p>`+
      ids.map(t=>`<label class="paper8" style="--team:${color(t)}"><span>${esc(T(t).name)}</span>
      <input name="ans${t}" maxlength="24" autocomplete="off" inputmode="${numeric?'numeric':'text'}" placeholder="${numeric?'Число':'ABCD'}" value="${esc(S.q.paper?.[t]??'')}" required>
      <button type="button" class="btn sm" data-late="${t}">Пізно</button></label>`).join(''),'Перевірити відповіді',f=>{
        for(const t of ids){const x=f.elements['ans'+t];if(x.disabled)continue;
          if(!x.value.trim()||(numeric&&!/^-?\d+$/.test(x.value.trim()))||(numeric&&!Number.isSafeInteger(Number(x.value))))return 'Перевірте поле «'+T(t).name+'»';
        }
        for(const t of ids){const x=f.elements['ans'+t];A.paper(t,x.disabled?'':x.value,true);}
        commit();
        requestAnimationFrame(()=>$('#c2 .award')?.scrollIntoView({block:'nearest'}));
      },f=>{
        for(const b of f.querySelectorAll('[data-late]')){
          const t=b.dataset.late,x=f.elements['ans'+t];
          const mark=late=>{x.disabled=late;b.setAttribute('aria-pressed',String(late));b.classList.toggle('on',late);b.textContent=late?'Пізно ✓':'Пізно';};
          mark(S.q.paper?.[t]===null);b.onclick=()=>mark(!x.disabled);
        }
      });
  }
  function bid8(t){
    const min=(S.q.bid?.n||0)+1;
    if(min>999)return toast('Досягнуто межі заявок');
    sheet8('Заявка · '+T(t).name,`<p>Ставка ${S.bets[t]} балів</p><label>Скільки відповідей назве команда?<input required name="qty" type="number" inputmode="numeric" min="${min}" max="999" value="${min}"></label><div class="row">${[min,min+1,min+2,min+4].filter(n=>n<=999).map(n=>`<button type="button" class="btn" data-num="${n}">${n}</button>`).join('')}</div>`,'Прийняти заявку',f=>{A.bid(t,f.elements.qty.value)},f=>{for(const b of f.querySelectorAll('[data-num]'))b.onclick=()=>f.elements.qty.value=b.dataset.num;});
  }
  function sheets8(){
    const b=S.q.bid;if(!b)return;
    sheet8(T(b.t).name+' · потрібно '+b.n,`<p class="sub8">Відповіді через кому або крапку з комою. Другий аркуш необов’язковий.</p>`+[0,1].map(i=>`<label>Аркуш ${i+1}<textarea name="list${i}" rows="2" maxlength="200">${esc(b.lists?.[i]||'')}</textarea></label>`).join('')+`<p class="key8" id="duplicates8"></p><label>Рішення комісії<input name="decision" required maxlength="100" value="${esc(b.decision||'')}" placeholder="Прийнято 11 відповідей"></label>`,'Зберегти протокол',f=>{
      const {list0,list1,decision}=f.elements;
      if(!decision.value.trim())return 'Вкажіть рішення комісії';
      A.sheets([list0.value,list1.value,decision.value]);
    },f=>{
      f.oninput=()=>{
        const a=[f.elements.list0.value,f.elements.list1.value].flatMap(x=>x.split(/[,;]/)).map(x=>x.trim().toLowerCase()).filter(Boolean);
        const dup=[...new Set(a.filter((x,i)=>a.indexOf(x)!==i))];
        f.querySelector('#duplicates8').textContent='Унікальних записів · '+new Set(a).size+(dup.length?' · Повтори — '+dup.join(', '):'');
      };f.oninput();
    });
  }
  document.addEventListener('keydown',e=>{
    if(['Enter',' '].includes(e.key)&&e.target.matches('label[role=button]')){e.preventDefault();e.target.click();}
  });

  function onClick(e) {
    if (view !== 'game') return;
    const more = $('#desk .more');
    if (more) {
      const toggle = more.contains(e.target);
      more.setAttribute('aria-expanded', String(toggle && more.getAttribute('aria-expanded') !== 'true'));
      if (toggle) return;
    }
    const panel = e.target.closest('[data-panel-id]');
    if (panel) { selectPanel(panel.dataset.panelId); return; }
    const b = e.target.closest('[data-a]'); if (!b || b.disabled) return;
    if (e.target.closest('[data-stop]') && b.dataset.a === 'closeMenu' && b.classList.contains('menu')) return;
    const a = b.dataset.a, t = +b.dataset.t || 0;
    if (S.q && ['cell','reopen','page'].includes(a)) {
      selectPanel('2');
      toast('Завершіть поточне питання, перш ніж обрати інше.');
      return;
    }
    if(lamp?.hold && !['resume','renew','return8','hallwin','closeMenu'].includes(a)) return toast('Спочатку продовжте питання');
    if (a === 'dismissLost') { b.closest('.lostnote')?.remove(); return; }
    const navigation = ['hallwin', 'closeMenu', 'home', 'editor', 'changeFolder', 'results', 'exportResults', 'printResults'].includes(a);
    if (((scoring || scoreAwaitingState || commandPending) && !['hallwin', 'closeMenu'].includes(a)) || (!online && !navigation)) {
      toast('Зачекайте, доки пульт звірить стан лампи'); return;
    }
    if ((startingQuestion || closingQuestion) && !['closeMenu', 'hallwin'].includes(a)) return;
    if (b.classList.contains('menu') && e.target !== b) return;
    switch (a) {
      case 'renew': if(questionIsCurrent())cmd('resume',{renew:1});break;
      case 'hold': case 'resume': case 'second': if(questionIsCurrent()) cmd(a); break;
      case 'cell': {
        const c=+b.dataset.c,i=+b.dataset.i;
        if(G.bibleArena&&!G.cats[c].auction&&!S.used.includes(cellId(c,i))&&(c<5||S.used.filter(n=>n<20).length>=20)) preview8(c,i);
        else A.cell(c,i);
        break;
      }
      case 'return8': selectPanel('2');break;
      case 'goBoard8': A.screen('board');break;
      case 'undo': undo8(); break;
      case 'teamTools': teamTools8(t); break;
      case 'papers': papers8(); break;
      case 'help8': help8(); break;
      case 'stakesMax': {const n=Math.max(0,Math.floor(score(t)/50)*50);A.bet(t,n);opKey='';renderOp();break;}
      case 'clear8': if(S.q?.reveal){S.award={};commit();}break;
      case 'page': A.page(+b.dataset.p); break;
      case 'screen': A.screen(b.dataset.s); break;
      case 'bid': bid8(t);break; case 'sheets': sheets8();break;case 'paper': papers8();break;
      case 'award': A.award(t, +b.dataset.v); break;
      case 'res': A.res(t, +b.dataset.v); break;
      case 'again': A.again(t); break;
      case 'adjust': A.adjust(t, +b.dataset.v); break;
      case 'adjustBy': A.adjustBy(t); break;
      case 'pastor': A.pastor(t); break;
      case 'shop': A.shop(t); break;
      case 'over': A.over(b.dataset.k); break;
      case 'present': A.present(t); break;
      case 'menu-card': menu('card', { t }); break;
      case 'pickTarget': menu('card', { t, n: 2, ci: +b.dataset.ci }); break;
      case 'card': A.card(t, +b.dataset.n, +b.dataset.target || 0, b.dataset.ci === '' || b.dataset.ci == null ? undefined : +b.dataset.ci); break;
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
    if(document.querySelector("dialog[open]"))return;
    if (lamp?.hold || view !== 'game' || !online || e.repeat || e.isComposing || scoring || scoreAwaitingState || commandPending || startingQuestion || closingQuestion) return;
    if (e.defaultPrevented || e.ctrlKey || e.metaKey || e.altKey) return;
    if (e.key === 'Enter' && e.target.closest('button,a')) return;
    if (e.target.closest('input,textarea,select,[contenteditable]')) { if (e.key === 'Enter' && S.screen === 'stakes') {e.preventDefault();e.target.blur();} return; }
    if (menuState) { if (e.key === 'Escape') { closeMenu(); renderOp(); } return; }
    if (e.key === 'Escape') { if (S.over) A.close(); return; }
    if (S.screen !== 'question' || !S.q || !$('#c2')?.getClientRects().length) return;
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
    const wasDown=!online && previous && view==='game';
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
        S = structuredClone(s.doc);
      }
    }
    if (view === 'game') { renderOp(); syncCopy(); if(wasDown)toast('Зв’язок відновлено',true); }
    else if (view === 'wizard') wizLamp();
    else if (view === 'home') homeLamp();
  }
  async function poll() {
    if (commandPending || scoring) { setTimeout(poll, 250); return; }
    const epoch = requestEpoch;
    try {
      const r = await call('GET', HALL ? 'public' + hallReport() : 'state');
      if (epoch === requestEpoch && !commandPending && !scoring) {
        const state = HALL ? r : r.state;
        if (!HALL && lamp?.active && state && !state.active && view === 'game') { location.reload(); return; }
        // A reboot or a new match can restart the revision counter.
        // Only trust a poll that did not overlap a local write.
        if (!HALL && !saving && !dirty && lamp?.active && state?.active &&
            (state.rev < rev || (state.rev === rev && state.doc?.game !== lamp.doc?.game))) {
          // The lamp restarted before the last action reached its flash: say
          // which action to repeat instead of silently showing older numbers.
          if (lastAction && state.boot !== lastAction.boot && state.rev < lastAction.rev)
            try { sessionStorage.setItem('br-lost', lastAction.label); } catch {}
          location.reload(); return;
        }
        await takeLamp(state);
        if (!HALL && online && !saving && !dirty && state.rev >= rev) { scoreAwaitingState = false; lampLine(); }
        if (!HALL && view === 'setup' && $('#offline')) await showOperator(state);
      }
    } catch (e) {
      if (epoch !== requestEpoch || commandPending || scoring) { setTimeout(poll, 250); return; }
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
    // The lamp serves every console, the hall and the phone: poll gently and
    // back off while it does not answer instead of hammering it.
    pollFails = online ? 0 : Math.min(pollFails + 1, 5);
    setTimeout(poll, pollFails ? Math.min(4000, 500 * 2 ** pollFails) : HALL ? 400 : 600);
  }
  let pollFails = 0;
  // The hall tells the lamp what it shows: the document it drew, files it
  // lacks and whether its copy of the game is the same edition.
  function hallReport() {
    if (view === 'hall' && G) {
      const want = lamp?.doc?.gh, mismatch = want && EDITION && want !== EDITION ? 1 : 0;
      if (H.missing === undefined) H.missing = missingMedia();
      return '?s=' + (S?.seq || 0) + '&m=' + Math.min(9999, H.missing) + '&e=' + mismatch;
    }
    // 2: the game is not on this device; 3: connected, waiting for the start.
    if (view === 'hallwait') return '?s=0&m=0&e=' + (H.waitFor ? 2 : 3);
    return '';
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
    app.innerHTML = `<div class="op ed"><div class="top"><button class="btn sm" data-ea="back">${edReturn === 'game' ? '← До гри' : '← Головна'}</button><span class="t">Редактор гри</span><span class="s" id="edstatus">${esc(edStatus)}</span><span class="sp"></span>${edReturn === 'home' ? '<button class="btn sm gold" data-ea="play">▶ Грати</button>' : ''}
      <button class="btn sm" data-ea="export">Експорт JSON</button><label class="btn sm" for="edimport">Імпорт JSON</label><input type="file" id="edimport" accept=".json,application/json" class="hidden"></div>
      <div class="edmain"><nav class="ednav" id="ednav"></nav><div class="edbody" id="edbody"></div></div><input type="file" id="edfile" class="hidden"></div>`;
    edPaint();
  }
  function edPaint() {
    const tabs = [['general', '⚙ Загальне'], ['cats', '▦ Категорії і питання'], ['teams', 'Команди'], ['cards', 'Карти'], ['media', 'Медіа']];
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
        return `<div class="eq"><div class="eqh"><b>Питання ${i + 1}</b>${field('Бали', qp + '.pts', 'text', 'style="width:90px"')}<span class="sp"></span><button class="btn sm" data-ea="moveQ" data-q="${i}" data-d="-1">↑</button><button class="btn sm" data-ea="moveQ" data-q="${i}" data-d="1">↓</button><button class="btn sm red" data-ea="delQ" data-q="${i}">Видалити</button></div>
          ${clues}${c.clues ? '' : field('Картинка (необов’язково)', qp + '.img', 'img')}${field('Правильна відповідь', qp + '.a', 'area', 2)}</div>`;
      }).join('') : '';
      h = `<div class="edcols"><div class="box"><h4>Категорії<span class="sp"></span><button class="btn sm" data-ea="addCat">＋</button></h4><div class="ecats">${list}</div><div class="hint">Кожні 5 категорій — окремий раунд.</div></div>
        <div>${c ? `<div class="box"><h4>Категорія<span class="sp"></span><button class="btn sm" data-ea="moveCat" data-d="-1">↑</button><button class="btn sm" data-ea="moveCat" data-d="1">↓</button><button class="btn sm red" data-ea="delCat">Видалити</button></h4>
          ${field('Назва', p + '.name')}
          <div class="row">${field('Питання «Хто я?» з підказками', p + '.clues', 'bool')}${field('Аукціон (ставки)', p + '.auction', 'bool')}<label class="ef chk"><input type="checkbox" data-p="${p}.written" data-t="bool" ${tournament.written(c)?'checked':''} ${c.auction?'disabled':''}><span>Пишуть усі · без кнопок</span></label>${field('Клітинки «?» на полі', p + '.mystery', 'bool')}${field('Не показувати бали', p + '.hidePts', 'bool')}${field('Велика картинка', p + '.bigImg', 'bool')}</div></div>${qs}<button class="btn" data-ea="addQ" ${c.qs.length >= MAXQ ? 'disabled' : ''}>＋ Питання (${c.qs.length}/${MAXQ})</button>` : '<div class="empty">Додайте категорію</div>'}</div></div>`;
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
      const fx = [[0, 'Без дії (просто показати в залі)'], [1, 'Блок усіх суперників на 1 питання'], [2, 'Блок обраної команди на 2 питання'], [3, '×2 бали'], [4, 'Повторна спроба']];
      h = `<div class="box"><h4>Карти<span class="sp"></span><button class="btn sm" data-ea="addCard" ${G.cards.length >= 24 ? 'disabled' : ''}>＋ Карта</button></h4><div class="hint" style="margin-bottom:10px">Створюйте свої карти: назва, іконка, опис і дія на лампі.</div>
        ${G.cards.map((c, i) => `<div class="eq"><div class="eqh"><b>Карта ${i + 1}</b>${field('Іконка', 'cards.' + i + '.icon', 'text', 'style="width:80px"')}<span class="sp"></span><button class="btn sm red" data-ea="delCard" data-k="${i}">Видалити</button></div><div class="eg2">${field('Назва', 'cards.' + i + '.title')}${field('Опис', 'cards.' + i + '.desc')}</div>
          <label class="ef"><span>Дія на лампі</span><select data-p="cards.${i}.n" data-t="num">${fx.map(([n, l]) => `<option value="${n}" ${c.n === n ? 'selected' : ''}>${l}</option>`).join('')}</select></label></div>`).join('') || '<div class="empty">Карт немає — додайте першу.</div>'}</div>`;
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
      const structural = '[data-ea=delCat],[data-ea=moveCat],[data-ea=delTeam],[data-ea=addTeam],[data-ea=addQ],[data-ea=delQ],[data-ea=moveQ]';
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
    if (editingRunningGame() && ['delCat', 'moveCat', 'delTeam', 'addTeam', 'addQ', 'delQ', 'moveQ'].includes(a)) return;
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
    if (a === 'addQ' && cat && cat.qs.length < MAXQ) { const last = cat.qs[cat.qs.length - 1]; cat.qs.push({ pts: (Number(last?.pts) || 0) + 100, q: '', a: '', img: '', clues: cat.clues ? [''] : null }); edSave(); }
    if (a === 'delQ' && cat && cat.qs.length > 1) { if (b.dataset.sure) { cat.qs.splice(+b.dataset.q, 1); edSave(); } else { b.dataset.sure = 1; b.textContent = 'Точно видалити?'; return; } }
    if (a === 'moveQ' && cat) { const i = +b.dataset.q, j = i + +b.dataset.d; if (j >= 0 && j < cat.qs.length) { [cat.qs[i], cat.qs[j]] = [cat.qs[j], cat.qs[i]]; edSave(); } }
    if (a === 'addCard' && G.cards.length < 24) { G.cards.push({ n: 0, icon: '🃏', title: 'Нова карта', desc: '' }); edSave(); }
    if (a === 'delCard') { if (b.dataset.sure) { G.cards.splice(+b.dataset.k, 1); edSave(); } else { b.dataset.sure = 1; b.textContent = 'Точно видалити?'; return; } }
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
      '<button class="big" id="pair-request">Запросити доступ</button><div id="pair-comparison" class="code" hidden></div>' +
      (ANDROID ? '<button class="big" id="pair-approve" hidden>Відкрити підтвердження</button>' :
        '<div class="note">Натисніть «Запросити доступ», потім на телефоні: BrainRing → Налаштування → «Пульт на комп’ютері та екран залу» → підтвердьте цей код.</div>') +
      '<button class="big alt" id="retry">Перевірити доступ</button><button class="big alt" id="offline">Працювати з іграми без лампи</button>',
      'Підключення до лампи'
    );
    $('#retry').onclick = boot;
    $('#offline').onclick = () => { online = false; home(); startPoll(); };
    nativePairControls();
  }

  function nativePairControls() {
    const request = $('#pair-request'), approve = $('#pair-approve'), comparison = $('#pair-comparison');
    const message = $('#err');
    let proof = '';
    async function exchange(mode) {
      try {
        const { response, data: result } = await requestJson('/arena/api/v2/pair', {
          method: 'POST', cache: 'no-store', headers: { 'Content-Type': 'application/x-www-form-urlencoded' },
          body: form({ mode, proof })
        }, ANDROID ? 8000 : 5000);
        if (!request.isConnected) return;
        if (response.ok && result.res === 'ok') { boot(); return; }
        if (response.ok && result.res === 'waiting' && /^\d{4}$/.test(String(result.code))) {
          comparison.textContent = result.code;
          comparison.hidden = false; if (approve) approve.hidden = false;
          message.textContent = ANDROID ? 'Звірте код у вікні підтвердження.' : 'Підтвердьте цей код на телефоні.';
          setTimeout(() => { if (request.isConnected) exchange('claim'); }, 1300);
          return;
        }
        request.disabled = false;
        comparison.hidden = true; if (approve) approve.hidden = true;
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
    if (approve) approve.onclick = () => window.BRArenaLocal.showApproval();
  }
  let hallWindow = null;
  function openHall() {
    if (ANDROID) { window.BRArenaLocal.showPublic(); return; }
    if (hallWindow && !hallWindow.closed) { hallWindow.focus(); return; }
    hallWindow = window.open('/arena/og/hall', 'brainring-hall', 'popup,width=1280,height=720');
    if (!hallWindow) {
      const message = 'Браузер заблокував вікно залу. Дозвольте спливаючі вікна й повторіть.';
      if ($('#toast')) toast(message); else alert(message);
    }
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
    const card=g=>`<article class="game8">
      <div class="kicker">${g.game.bibleArena?'BIBLE ARENA':'МОЯ ГРА'} · ${new Date(g.updated).toLocaleDateString('uk-UA')}</div>
      <h3>${esc(g.game.title)}</h3><div class="sub8">${stats(g)}</div>
      <div class="row"><button class="btn gold" data-h="play" data-id="${esc(g.id)}">Підготувати гру <span>→</span></button>
      <button class="btn" data-h="edit" data-id="${esc(g.id)}">Редагувати</button></div>
      <details><summary>Копія, експорт і видалення</summary><div class="row">
      <button class="btn sm" data-h="dup" data-id="${esc(g.id)}">Створити копію</button>
      <button class="btn sm" data-h="export" data-id="${esc(g.id)}">${ANDROID?'Зберегти JSON без медіа':'Зберегти ZIP'}</button>
      <button class="btn sm red" data-h="del" data-id="${esc(g.id)}">Видалити</button></div></details></article>`;
    app.innerHTML = `<div class="op home"><div class="top"><span class="t">Brain<b>Ring</b></span><span class="sp"></span><span class="dot" id="dot"></span><span id="lampst"></span></div>
      <div class="hmain">
        <div class="kicker">ПУЛЬТ ВЕДУЧОГО</div><h2>Мої ігри</h2>
        <div class="err" id="herr" role="alert">${esc(homeMsg)}</div>
        ${running?`<div class="resume"><div><div class="k">На лампі триває гра</div><b>${esc(running.game.title)}</b></div><button class="btn gold" data-h="resume" data-id="${esc(running.id)}">Продовжити гру</button></div>`:''}
        ${!games.length?`<section class="starter"><div class="kicker">ГОТОВИЙ СЦЕНАРІЙ</div><h3>Bible Arena</h3><p>4 команди · 40 питань · аукціон</p><p>Матвій і Марко. Текстова адаптація гри «Покоління 12–18».</p><button class="btn gold" data-h="sample">Підготувати гру →</button></section>`:''}
        <div class="library8">${games.map(card).join('')}</div>
        <div class="import8"><h3>Додати гру</h3><div class="row">
        <label class="btn teal" tabindex="0" role="button" for="hzip">Імпорт ZIP</label>
        <label class="btn" tabindex="0" role="button" for="hjson">Імпорт JSON</label>
        ${ANDROID?'':'<label class="btn" tabindex="0" role="button" for="hfolder">Відкрити папку</label>'}
        <button class="btn" data-h="new">＋ Створити гру</button>
        ${games.length?'<button class="btn" data-h="sample">Bible Arena · 40 питань</button>':''}</div>
        <p class="hint">Ігри зберігаються на цьому пристрої. ZIP містить питання й медіа, JSON — лише текст і налаштування.</p></div>
      </div>
      <input type="file" id="hzip" accept=".zip,application/zip" class="hidden"><input type="file" id="hfolder" ${ANDROID ? 'accept="text/html,.html,application/json,.json,image/*,video/*"' : 'webkitdirectory directory'} multiple class="hidden"><input type="file" id="hjson" accept=".json,application/json" class="hidden"><div class="toast" id="toast"></div></div>`;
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
    if (!/^h(zip|folder|json)$/.test(t.id) || !t.files.length) return;
    try {
      if (t.id === 'hzip') {
        $('#herr').textContent = 'Завантажую гру…';
        const map = await readZip(t.files[0]);
        if (![...map.keys()].some(k => /(^|\/)game\.(html|json)$/i.test(k))) { homeMsg = 'У архіві немає game.json або game.html'; return home(); }
        await promoteGame(await importPackage(map)); home();
      }
      if (t.id === 'hfolder' && t.files.length) {
        const files = [...t.files];
        if (!files.some(f => /(^|\/)game\.(html|json)$/i.test(f.webkitRelativePath || f.name))) { homeMsg = 'У папці немає game.html або game.json'; return home(); }
        $('#herr').textContent = 'Імпортую…';
        await promoteGame(await importFolder(files)); home();
      }
      if (t.id === 'hjson' && t.files.length) {
        await promoteGame(await importPackage(new Map([['game.json', t.files[0]]])));
        home();
      }
    } catch (err) { homeMsg = 'Не вдалося імпортувати: ' + err.message; home(); }
  });
  document.addEventListener('click', async e => {
    if (view !== 'home') return;
    const b = e.target.closest('[data-h]'); if (!b) return;
    const id = b.dataset.id, h = b.dataset.h;
    if(h==='sample'){
      b.disabled=true;
      try{
        const game={"title":"Bible Arena · Покоління 12–18","subtitle":"Матвій і Марко · реконструкція гри","teams":[{"name":"Діти грому","color":"#ffcb42"},{"name":"Тетелестай","color":"#68b8ff"},{"name":"Екклезіасти","color":"#ff636a"},{"name":"5.45","color":"#ff922b"}],"cards":[{"n":1,"title":"Щит","icon":"🛡","desc":"Захист на питання"},{"n":2,"title":"Свята варта","icon":"⛔","desc":"Обрана команда пропускає два питання"},{"n":3,"title":"Подвоєння","icon":"×2","desc":"Подвійні бали за правильну відповідь поза аукціоном"},{"n":4,"title":"Другий шанс","icon":"↻","desc":"Ще одна спроба"}],"cats":[{"name":"Хто сказав?","qs":[{"q":"Хто просив для двох синів місця праворуч і ліворуч від Ісуса?","a":"Мати синів Зеведеєвих","pts":100},{"q":"Хто через тривожний сон радив судді не мати справи з Праведником?","a":"Дружина Пилата","pts":200},{"q":"Хто розповів Учителю, що учні забороняли сторонньому чоловіку виганяти демонів Його ім’ям?","a":"Іван, син Зеведея","pts":300},{"q":"Хто під час суду вимагав відповісти під присягою, чи Ісус є Христос? Назвіть ім’я.","a":"Первосвященник Каяфа","pts":400}]},{"name":"Чорна скринька","qs":[{"q":"Що жінка сховала в трьох мірах борошна у притчі про Царство?","a":"Закваска","pts":100},{"q":"Який солодкий продукт доповнював їжу Івана Хрестителя в пустелі?","a":"Дикий мед","pts":200},{"q":"Що наповнили оцтом і піднесли до розіп’ятого Ісуса на тростині?","a":"Губка","pts":300},{"q":"Що вилили на голову Ісуса у Віфанії в домі Симона прокаженого?","a":"Дорогоцінне миро","pts":400}]},{"name":"Пазл","qs":[{"q":"Відновіть вислів і заберіть зайве слово. Серцем / побачать / завжди / Бога / чисті / блаженні / бо вони.","a":"Блаженні чисті серцем, бо вони побачать Бога.","pts":100},{"q":"Серце / де / там / скарб / ваше / і / ваш. Складіть вислів.","a":"Де ваш скарб, там і ваше серце.","pts":200},{"q":"Що за користь / душу свою / здобуде / людині / а / цілий світ / занапастить / якщо. Відновіть думку.","a":"Яка користь людині, якщо здобуде цілий світ, а душу свою занапастить?","pts":300},{"q":"Виправте обидві заміни. Люби брата свого, як учителя свого.","a":"Люби ближнього свого, як самого себе.","pts":400}]},{"name":"Хто я?","qs":[{"q":"","a":"Іван Хреститель","pts":400,"clues":["400: Мій одяг був незвичайним.","300: Моя їжа пов’язана з диким медом.","200: Я проповідував у пустелі.","100: Я хрестив Ісуса в Йордані."]},{"q":"","a":"Матвій. Також прийняти Левія за описом у Марка.","pts":400,"clues":["400: Мого батька звали Алфей. Я працював з грішми.","300: Мене покликали на робочому місці.","200: Я сидів на митниці.","100: У Марка мене названо Левієм."]},{"q":"","a":"Яір","pts":400,"clues":["400: Дорогою до мого дому Ісуса затримала хвора жінка.","300: Моя дитина була при смерті.","200: Я очолював синагогу.","100: Моїй доньці було дванадцять років."]},{"q":"","a":"Симон Киринеянин","pts":400,"clues":["400: Моїх синів звали Олександр і Руф.","300: Я повертався з поля.","200: Я походив із Киринеї.","100: Мене примусили нести хрест Ісуса."]}],"clues":true,"mystery":true},{"name":"Числа","qs":[{"q":"Скільки разів пробачати, якщо відповідь Ісуса Петрові обчислити як сімдесят разів по сім?","a":"490","pts":100},{"q":"Скільки жінок згадано в родоводі Ісуса за Матвієм, включно з Марією?","a":"5","pts":200},{"q":"О котрій годині господар вийшов найняти останніх робітників у виноградник?","a":"11","pts":300},{"q":"Скільки годин минуло від розп’яття до смерті Ісуса за Марком?","a":"6","pts":400}],"written":true},{"name":"Biblegram","qs":[{"q":"Багато майна. Змолоду дотримуюся заповідей. Після розмови про досконалість пішов засмучений. Хто я?","a":"Багатий юнак","pts":100},{"q":"Несу воду в глечику. Двоє учнів ідуть за мною до будинку. Яка моя роль?","a":"Чоловік із глечиком, за яким ішли учні. Не господар.","pts":200},{"q":"До мене прийшли учні запитати про кімнату для Пасхи. Ким я був у цій історії?","a":"Господар дому, де відбулася Тайна вечеря. Ім’я не потрібне.","pts":300},{"q":"Я запитав про першу заповідь. Ісус відповів, що я недалеко від Божого Царства. Який мій фах?","a":"Книжник. Потрібна роль, не ім’я.","pts":400}]},{"name":"Зашифровані кадри","qs":[{"q":"Кімната, батьки й троє учнів. Дівчинка встає, їй просять дати їсти. Хто вона?","a":"Донька Яіра","pts":100},{"q":"Розбита алебастрова посудина. Гості сперечаються, чи не краще було продати її вміст. Що сталося?","a":"Помазання Ісуса миром","pts":200},{"q":"Біля озера залишився порожній стіл митника. Яку подію зашифровано?","a":"Покликання Матвія, або Левія","pts":300},{"q":"Край дороги біля Єрихона. Чоловік скидає плащ і підходить на поклик. Назвіть подію та ім’я.","a":"Зцілення сліпого Вартимея","pts":400}]},{"name":"МайстерШеф","qs":[{"q":"На столі хліб для дітей, під столом крихти. Про що просила жінка?","a":"Про звільнення доньки від демона. Прийняти історію про хананеянку.","pts":100},{"q":"Великий торт і дві дрібні монети. Чий малий дар виявився найбільшим?","a":"Бідна вдова, що віддала дві лепти","pts":200},{"q":"На десерті полотно розірване згори донизу. Що сталося в момент смерті Ісуса?","a":"Розірвалася завіса храму","pts":300},{"q":"Чаша, оливки й троє сплячих друзів. Назвіть місце та подію.","a":"Молитва Ісуса в Гетсиманії, поки учні спали","pts":400}]},{"name":"Машина часу","qs":[{"q":"A — розп’яття. B — вхід у Єрусалим. C — порожня гробниця. D — Тайна вечеря.","a":"B-D-A-C","pts":400},{"q":"Петро. A — іде по воді. B — визнає Ісуса Христом. C — тричі зрікається. D — залишає сіті.","a":"D-A-B-C","pts":400},{"q":"A — хрещення Ісуса. B — втеча до Єгипту. C — спокушання в пустелі. D — поклоніння мудреців.","a":"D-B-A-C","pts":400},{"q":"A — нагодування п’яти тисяч. B — вхід у Єрусалим. C — покликання перших учнів. D — преображення.","a":"C-A-D-B","pts":400}],"written":true},{"name":"Аукціон","qs":[{"q":"Назвіть різні притчі Ісуса за Матвієм і Марком.","a":"Зараховуйте окремі притчі без повторів. Одна притча у двох книгах рахується один раз.","pts":"?"},{"q":"Назвіть жінок, згаданих у Матвія або Марка.","a":"Перевірте кожну за двома книгами. Не зараховувати Марту та Єлизавету.","pts":"?"},{"q":"Назвіть людей Старого Завіту, згаданих у Матвія або Марка.","a":"Врахувати родовід. Перевірити, якого саме Юду названо.","pts":"?"},{"q":"Назвіть різних тварин, згаданих у Матвія або Марка.","a":"Повтори на двох аркушах рахувати один раз. Остаточний висновок дає комісія.","pts":"?"}],"auction":true,"written":true,"mystery":true}],"bibleArena":true};
        const id=packageId(validateGame(game));game.libraryId=id;
        if(await getGame(id)){game.libraryId=newId();}
        await putGame({id:game.libraryId,name:game.title,game:validateGame(game),updated:Date.now()});
        await openGame(game.libraryId);await wizard();
      }catch(err){b.disabled=false;toast(err.message);}
      return;
    }
    if (h === 'new') {
      const nid = newId(), g = blankGame(); g.libraryId = nid; await putGame({ id: nid, name: g.title, updated: Date.now(), game: g }); await promoteGame(nid); await openGame(nid); editor('home');
    }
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
      toast('Готую файл гри…', true);
      const zip = await writeZip([['game.json', new Blob([data], { type: 'application/json' })], ...await loadMedia(id)]);
      const url = URL.createObjectURL(zip);
      const link = document.createElement('a');
      link.href = url; link.download = (r.game.title || 'game').replace(/[^\p{L}\p{N} ._-]/gu, '').trim().replace(/\s+/g, '_') + '.zip'; link.click();
      setTimeout(() => URL.revokeObjectURL(url), 4000);
    }
    if (h === 'del') {
      if (lamp?.active && lamp.doc?.game === id) { toast('Спочатку завершіть цю гру на лампі'); return; }
      if (b.dataset.sure) { await deleteGame(id); home(); }
      else { b.dataset.sure = 1; b.textContent = 'Так, видалити гру'; setTimeout(()=>{delete b.dataset.sure;b.textContent='Видалити'},4500); }
    }
  });

  // -------------------------------------------------------------- wizard
  // Before a game: teams, a button check on the real lamp, the hall screen.
  let wz = { step: 0, hall: 0 };
  async function wizard() {
    view = 'wizard'; wz = { step: 0, hall: 0, seen: 0 };
    wizPaint();
  }
  function wizBtnLine(i) {
    const b = btnOf(i), level = b && b.b >= 0 ? ' · 🔋' + b.b + '%' : '';
    if (wz.seen & (1 << i)) return '✓ працює' + level;
    if (!Array.isArray(lamp?.btn)) return 'чекаємо натискання…';
    if (!b) return 'кнопку не прив’язано до лампи';
    if (b.l === 0) return '⚠ немає зв’язку — розбудіть кнопку' + level;
    if (b.l === 2) return 'спить — натисніть' + level;
    return 'на зв’язку' + level + ' — натисніть';
  }
  function wizPaint() {
    const steps = ['Команди', 'Кнопки', 'Зал', 'Старт'];
    const empty = G.cats.reduce((n, c) => n + c.qs.filter(q => !strip(q.q) && !(q.clues && q.clues.some(Boolean)) && !q.img).length, 0);
    let body = '';
    if (wz.step === 0) body = `<h3>Хто грає?</h3><div class="wteams">${G.teams.map((t, i) => `<div class="wteam" style="--c:${color(i + 1)}">${swatch(i + 1, 'no', i + 1)}<input type="text" aria-label="Команда ${i+1}" maxlength="45" data-wt="${i}" value="${esc(t.name)}"></div>`).join('')}</div>
      <div class="hint">Змініть назви й кольори команд. Номер у колі відповідає кнопці на столі.</div>`;
    if (wz.step === 1) body = `<h3>Натисніть кнопку кожної команди</h3><div class="wbtns">${G.teams.map((t, i) => `<div class="wbtn ${wz.seen & (1 << i) ? 'ok' : ''}" style="--c:${color(i + 1)}"><span>${i + 1}</span><b>${esc(t.name)}</b><em>${wizBtnLine(i)}</em></div>`).join('')}</div>
      <div class="hint">${esc(wz.note || 'Перевірку можна пропустити.')}</div>`;
    if (wz.step === 2) body = `<h3>Екран залу</h3><p class="wp">${ANDROID?'Під’єднайте зовнішній екран і натисніть «Табло». Без проєктора можна продовжити.':'Відкрийте табло й перетягніть вікно на проєктор. F11 вмикає повний екран. Цей крок можна пропустити.'}</p>
      <div class="row"><button class="btn teal" data-w="hall">Відкрити екран залу</button><span class="wstat ${wz.hall ? 'ok' : ''} ${wz.hallNoGame ? 'bad' : ''}">${wz.hallNoGame ? '⚠ Табло відкрито, але на тому пристрої немає цієї гри — завантажте там файл гри (.zip)' : wz.hall ? '✓ Табло на зв’язку з лампою' : 'Очікуємо відгуку табло'}</span></div>
      <div class="hint">${ANDROID?'Для ноутбука відкрийте «Пристрої → Доступ з комп’ютера» на телефоні.':'Адреса табло в мережі лампи <code>'+esc(location.host)+'/arena/og/hall</code>'}</div>`;
    if (wz.step === 3) body = `<h3>Перед стартом</h3><div class="checks8">
      <button data-w="go" data-i="1">Кнопки · ${G.teams.filter((_,i)=>wz.seen&(1<<i)).length} з ${G.teams.length} <span>Перевірити →</span></button>
      <button data-w="go" data-i="2">Зал · ${wz.hall?'підключено':'без екрана'} <span>Налаштувати →</span></button></div><div class="wsum"><div><b>${G.cats.length}</b><span>категорій</span></div><div><b>${G.cats.reduce((n, c) => n + c.qs.length, 0)}</b><span>питань</span></div><div><b>${G.teams.length}</b><span>команди</span></div></div>
      ${empty ? `<div class="err" style="text-align:left">⚠ ${empty} питань без тексту — їх краще заповнити в редакторі.</div>` : ''}
      <p class="wp">«Почати» скидає рахунок на лампі й відкриває пульт. Зал побачить титульний екран.</p>`;
    app.innerHTML = `<div class="op wiz"><div class="top"><button class="btn sm" data-w="home">← Головна</button><span class="t">${esc(G.title)}</span><span class="s">${esc(G.subtitle || '')}</span><span class="sp"></span><span class="dot ${online ? 'on' : ''}" id="dot"></span></div>
      <div class="wmain"><ol class="wsteps">${steps.map((n, i) => {
        const completed = i < wz.step && (i === 0 || (i === 1 && wz.checkId && (wz.seen & ((1 << G.teams.length) - 1)) === (1 << G.teams.length) - 1) || (i === 2 && wz.hall));
        return `<li class="${i === wz.step ? 'on' : completed ? 'done' : ''}"><span>${completed ? '✓' : i + 1}</span>${n}${i < wz.step && !completed ? ' · пропущено' : ''}</li>`;
      }).join('')}</ol>
      <div class="box wbox">${body}<div class="row wnav">${wz.step ? '<button class="btn" data-w="prev">← Назад</button>' : ''}<span class="sp"></span>
        ${wz.step < 3 ? `<button class="btn gold" data-w="next">${['Перевірити кнопки','До екрана залу','Перевірити готовність'][wz.step]} →</button>` : `<button class="btn gold big2" data-w="start">▶ Почати гру</button>`}</div></div></div><div class="toast" id="toast"></div></div>`;
  }
  async function wizStep(n) {
    wz.step = Math.max(0, Math.min(3, n));
    if (wz.step === 1) {
      wz.checkId = 0;
      wz.seen = 0;
      const state = (await call('GET', 'state').catch(() => null))?.state;
      if (state?.doc?.v === 2) wz.note = 'На лампі триває гра. Перевірку кнопок пропущено.';
      else if (!state || !await (async () => {
        for (let k = 0; k < 4; k++) {
          if ((state.active || await cmd('enter')) && await cmd('teams', teamArgs()) && await cmd('question', { q: freshId() })) return true;
          if (lastBusyReason === 3 || !/busy|pending/.test(lastFail)) return false;
          await new Promise(r => setTimeout(r, 700));
        }
        return false;
      })()) {
        wz.note = lastBusyReason === 3 ? 'Збережено старий турнір. Його можна завершити під час старту нової гри. Перевірку кнопок пропущено.' : 'Перевірка недоступна (' + (lastFail || 'немає зв’язку') + '). Завершіть раунд на лампі й спробуйте ще раз; перевірку можна пропустити.';
      } else { wz.checkId = lamp.qid; wz.note = ''; }
    }
    wizPaint();
  }
  function wizLamp() {
    // Any hall that polls the lamp counts: this browser, another computer, the
    // Android second screen. The lamp tells which one is ready.
    const h = lamp?.hall, live = !!h && h.age < 5000;
    const hall = live && !h.e ? 1 : 0, noGame = live && h.e === 2;
    if ((hall !== wz.hall || noGame !== !!wz.hallNoGame) ) { wz.hall = hall; wz.hallNoGame = noGame; if (wz.step >= 2) wizPaint(); }
    if (wz.step === 1 && lamp) {
      const seen = wz.checkId && lamp.qid === wz.checkId ? (wz.seen|lamp.falseStarts) : wz.seen;
      const sig = JSON.stringify(lamp.btn || null);
      if (seen !== wz.seen || sig !== wz.btnSig) { wz.seen = seen; wz.btnSig = sig; wizPaint(); }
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
      if(w==='next' && wz.step===0){
        const names=G.teams.map(t=>t.name.trim().toLowerCase());
        const bad=names.findIndex((n,i)=>!n||names.indexOf(n)!==i);
        if(bad>=0){toast('У кожної команди має бути своя назва');document.querySelector('[data-wt="'+bad+'"]').focus();return;}
      }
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
        if (!state.active && !await cmd('enter')) {
          if (lastBusyReason !== 3 || !confirm('На лампі залишився старий турнір. Завершити його й почати нову гру? Старий рахунок буде скинуто.')) return;
          if (!await cmd('enter', { replaceLegacy: 1 })) return;
        }
        if (!await cmd('reset') || !await cmd('teams', teamArgs())) return;
        for (const [i, t] of G.teams.entries()) if (/^#[0-9a-f]{6}$/i.test(t.color)) await cmd('color', { t: i + 1, c: t.color.slice(1) });
        S = fresh(); dirty = true; enterGame(); await save();
      } catch (e) {
        if (e.auth) pair();
        else toast('Не вдалося почати гру. Перевірте зв’язок із лампою.');
      } finally { b.disabled = false; }
    }
  });
  if (!HALL && chan) chan.addEventListener('message', e => { if (e.data && e.data.hall && view === 'wizard') { if (!wz.hall) { wz.hall = 1; if (wz.step >= 2) wizPaint(); } } });

  function enterGame(doc) {
    view = 'game';
    if (doc && doc.v === 2) S = structuredClone(doc);
    opKey = ''; opShell(); renderOp();
  }

  // ---------------------------------------------------------------- boot
  async function boot() {
    setupCard('<div class="note" role="status">Завантаження гри та перевірка зв’язку…</div>', 'Підключення');
    try { await db(); } catch (e) { setupCard('', 'Браузер не дозволяє зберігати ігри (IndexedDB)'); return; }
    try { await migrateLegacy(); }
    catch (e) { homeMsg = 'Не вдалося перенести попередню гру: ' + e.message; }
    if (HALL) { hallWait(); startPoll(); return; }
    let s;
    try { s = await call('GET', 'state'); }
    catch (e) {
      if (e.auth) return pair();
      setupCard(`<button class="big" id="retry">Повторити</button><button class="big alt" id="offline">Працювати з іграми без лампи</button>`, 'Лампа не відповідає. Автоматично повторюємо підключення…');
      $('#retry').onclick = async () => { location.reload(); }; $('#offline').onclick = () => { online = false; home(); startPoll(); }; startPoll(); return;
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
      if (id && !await openGame(id) && online && await fetchLampCopy(id) && await openGame(id)) copyTakeover = Date.now();
      else if (id && GID !== id) { homeMsg = 'Гру цього турніру не знайдено ні в цьому браузері, ні в копії на лампі. Завантажте файл гри (.zip) — рахунок на лампі збережено.'; }
      if (id && GID === id) {
        enterGame({ ...d, game: id });
        if (!d.game) { dirty = true; save(); }
        if (copyTakeover) { copyTakeover = 0; toast('Гру підхоплено з лампи. Фото й відео — лише на пристрої, де гру завантажено.', true); }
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
    if (!s.active || d?.v !== 2) { H.waitFor = undefined; hallWait(); return false; }
    const id = d.game || (await listGames()).find(g => g.legacy)?.id;
    if (id === GID && view === 'hall') return true;
    if (performance.now() < nextLibraryLookup && H.waitFor === id) return false;
    H.waitFor = id;
    nextLibraryLookup = performance.now() + 1200;
    // A hall opened in a browser that is already paired as an operator can take
    // the text of the game from the lamp; an unpaired screen never can.
    if (!id || (!await openGame(id) && !(await fetchLampCopy(id) && await openGame(id)))) {
      hallWait('Гри немає в цьому браузері. Відкрийте пульт у цьому браузері (він підтягне гру з лампи) або завантажте файл гри (.zip) на головній.');
      return false;
    }
    view = 'hall'; H = {}; hallShell(); return true;
  }
  if (HALL && chan) setInterval(() => chan.postMessage({ hall: 1 }), 1500);
  boot();
})();
