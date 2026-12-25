// BrainRing browser client: API calls, idempotent commands, local media store.
// The controller is authoritative; this file only sends intents and reads state.
'use strict';
const SCENARIO_BASE = '/arena/scenarios';
const API = SCENARIO_BASE + '/api/v1/';
function requestIdentity() {
  if (window.crypto && crypto.getRandomValues) return Array.from(crypto.getRandomValues(new Uint32Array(3)), n => n.toString(16).padStart(8, '0')).join('');
  return Date.now().toString(36) + Math.random().toString(36).slice(2, 12);
}
function accessProof() {
  const bytes = new Uint8Array(16);
  if (window.crypto && crypto.getRandomValues) crypto.getRandomValues(bytes);
  else for (let i = 0; i < 16; i++) bytes[i] = Math.floor(Math.random() * 256);
  return Array.from(bytes, b => b.toString(16).padStart(2, '0')).join('');
}
const BR = {
  // Fresh per document, including duplicated tabs whose sessionStorage is
  // cloned by browsers. Unknown network outcomes are never replayed.
  // Each page has at most one request outstanding. Accelerate only the
  // visible buzzer window, never retries, inactive tabs or slow links.
  pollDelay(game, ok, elapsed, hall, hidden) {
    if (hidden) return hall ? 1500 : 2000;
    if (!ok || elapsed > 150 || game?.phase !== 'open' || game.paused ||
        game.consult || game.buzzer === false || game.rules?.buzzer === false)
      return hall ? 350 : 400;
    return Math.max(hall ? 90 : 65, Math.ceil(elapsed * 2));
  },
  cid: requestIdentity(),
  n: 0,
  channel: 'BroadcastChannel' in window ? new BroadcastChannel('brainring-scenarios') : null,
  async request(method, path, body, extra) {
    const headers = { 'X-BrainRing': '1' };
    if (body !== undefined && typeof body !== 'string' && !(body instanceof Blob) && !(body instanceof ArrayBuffer) && !ArrayBuffer.isView(body)) { body = JSON.stringify(body); headers['Content-Type'] = 'application/json'; }
    else if (body !== undefined) headers['Content-Type'] = 'application/octet-stream';
    const control = new AbortController(), external = extra && extra.signal;
    const abort = () => control.abort();
    if (external) { if (external.aborted) abort(); else external.addEventListener('abort', abort, { once: true }); }
    const deadline = setTimeout(abort, method === 'GET' && (path === 'public' || path.startsWith('public?')) ? 1400 :
      method === 'GET' && (path === 'state' || path.startsWith('state?')) ? 2250 : 8000);
    try {
      const r = await fetch(API + path, Object.assign({ method, headers, body, credentials: 'same-origin', cache: 'no-store' }, extra || {}, { signal: control.signal }));
      if (Number(r.headers.get('Content-Length')) > 128 * 1024) throw new Error('Відповідь лампи завелика');
      // Keep the timeout active until the body has arrived, not just headers.
      const data = await r.arrayBuffer();
      if (data.byteLength > 128 * 1024) throw new Error('Відповідь лампи завелика');
      return new Response(r.status === 204 ? null : data, { status: r.status, headers: r.headers });
    } finally { clearTimeout(deadline); if (external) external.removeEventListener('abort', abort); }
  },
  // The lamp was busy with something else and did nothing. Only that answer is
  // repeated, never a request whose outcome is unknown.
  async patient(send, errors = ['busy']) {
    for (let attempt = 0; ; attempt++) {
      const r = await send();
      if (r.status !== 503 || attempt >= 3) return r;
      const reply = r instanceof Response ? await r.clone().json().catch(() => null) : r;
      if (!errors.includes(reply?.err)) return r;
      await sleep(250 * (attempt + 1));
    }
  },
  async json(method, path, body) {
    const r = await this.request(method, path, body);
    if (r.status === 204) return { status: 204 };
    let data = null;
    try { data = await r.json(); if (!data || typeof data !== 'object' || Array.isArray(data)) throw Error('reply'); } catch (e) { data = { ok: false, err: 'bad_reply' }; }
    data.status = r.status;
    return data;
  },
  async scenarios() {
    const rows = new Map(); let offset = 0, storage = {};
    for (let guard = 0; guard < 256; guard++) {
      const page = await this.patient(() => this.json('GET', `scenarios?offset=${offset}&limit=16`));
      if (page.status !== 200 || !Array.isArray(page.scenarios)) return page;
      for (const row of page.scenarios) rows.set(row.id, row);
      storage = page.storage || storage;
      if (page.next === undefined) return { status: 200, scenarios: [...rows.values()], storage };
      if (!Number.isSafeInteger(page.next) || page.next <= offset) throw Error('Неповний список сценаріїв');
      offset = page.next;
    }
    throw Error('Список сценаріїв завеликий');
  },
  // `patience` ms: ask again after a lost reply, with the very same cid, n and
  // body. The lamp remembers it and answers without doing the action twice.
  async cmd(op, args, patience = 0) {
    if (this.n >= 0xffffffff) { this.cid = requestIdentity(); this.n = 0; }
    const n = ++this.n;
    const body = Object.assign({ cid: this.cid, n, op }, args || {}), until = Date.now() + patience;
    for (let attempt = 0; attempt < 4; attempt++) {
      try {
        const r = await this.json('POST', 'cmd', body);
        if (r.status === 503 && ['busy', 'memory'].includes(r.err) && attempt < 3) { await sleep(300 * (attempt + 1)); continue; }
        if (this.channel) this.channel.postMessage({ poke: Date.now() });
        return r;
      } catch (e) { if (Date.now() < until) { attempt--; await sleep(250); continue; } return { ok: false, err: 'unconfirmed', message: 'Не вдалося підтвердити дію. Перечитайте стан лампи перед повтором.' }; }
    }
    return { ok: false, err: 'busy' };
  },
  // Pin all chunks either to the library revision the host chose, or to the
  // immutable source of the match. Equal byte counts do not imply equal files.
  scenario(id, { rev, boot, session } = {}) {
    const target = Number.isInteger(session) && Number.isInteger(boot) ? `&session=${session}&boot=${boot}` :
      Number.isInteger(rev) && rev > 0 ? '&base=' + rev : '';
    return this.download('scenario?id=' + encodeURIComponent(id) + target, 96 * 1024);
  },
  // Chunked download of a raw controller file (scenario, history, journal).
  async download(path, limit = 1024 * 1024) {
    let text = '', offset = 0;
    const decoder = new TextDecoder('utf-8', { fatal: true });
    const parts = [];
    let complete = false, expected = null;
    for (let guard = 0; guard < Math.ceil(limit / 1024) + 2; guard++) {
      const sep = path.includes('?') ? '&' : '?';
      const r = await this.patient(() => this.request('GET', `${path}${sep}offset=${offset}`));
      if (!r.ok) {
        let reason = '';
        try { reason = (await r.json()).err; } catch (e) { /* non-JSON error */ }
        if (reason === 'conflict') throw new Error('Гру змінили на іншому пристрої. Оновіть список і повторіть.');
        throw new Error(ERR[reason] || `Не вдалося прочитати файл з лампи (${r.status}).`);
      }
      const buf = new Uint8Array(await r.arrayBuffer());
      const total = Number(r.headers.get('X-Total') || 0);
      if (total && (!Number.isSafeInteger(total) || total < 0 || total > limit)) throw new Error('Файл завеликий');
      if (total && expected !== null && expected !== total) throw new Error('Файл змінився під час завантаження');
      if (total) expected = total;
      if (!buf.length) { complete = expected === null || offset === expected; break; }
      if (offset + buf.length > limit || expected !== null && offset + buf.length > expected) throw new Error('Файл завеликий або пошкоджений');
      parts.push(buf); offset += buf.length;
      // Bluetooth replies carry no headers: without X-Total read until the empty
      // chunk at the end (chunk size depends on the lamp's free buffer).
      if (expected !== null && offset === expected) { complete = true; break; }
    }
    if (!complete) throw new Error('Завантаження не завершено. Повторіть читання файлу.');
    const all = new Uint8Array(offset); let at = 0;
    for (const p of parts) { all.set(p, at); at += p.length; }
    text = decoder.decode(all);
    return text;
  },
  // Chunked upload with validation on the controller. base = library revision the edit started from.
  async upload(id, text, base) {
    const bytes = new TextEncoder().encode(text);
    if (bytes.length > 96 * 1024) return { ok: false, err: 'invalid', message: 'Сценарій більший за 96 КБ' };
    const chunk = 8000, upload = requestIdentity(); let committed = false;
    try {
      for (let offset = 0; offset < bytes.length || offset === 0; offset += chunk) {
        const last = offset + chunk >= bytes.length;
        let q = `scenario?id=${encodeURIComponent(id)}&upload=${upload}&offset=${offset}${last ? '&final=1' : ''}`;
        q += `&base=${base === undefined || base === null ? 0 : base}`;
        const r = await this.patient(() => this.json('PUT', q, bytes.slice(offset, offset + chunk)));
        if (last && r.ok) committed = true;
        if (!r.ok || last) return r;
      }
      return { ok: false, err: 'empty' };
    } finally {
      if (!committed) try { await this.patient(() => this.json('POST', `scenario?upload=${upload}&cancel=1`), ['busy', 'memory']); } catch (e) { /* bounded controller expiry remains the fallback */ }
    }
  }
};
// One way into the pult for every lamp version. The lamp decides the flow:
// current lamps ask the phone to approve this browser (the browser shows a
// short code to compare), older lamps accept the 4-digit code shown in the
// Android app. Either way the lamp sets one HttpOnly cookie that the whole
// app uses; nothing secret is kept in page storage except a pending request.
const Access = {
  pendingKey: 'br.access.proof', token: '',
  async call(fields) {
    const control = new AbortController(), deadline = setTimeout(() => control.abort(), 4000);
    try {
      const r = await fetch('/arena/api/v2/pair', { method: 'POST', credentials: 'same-origin', cache: 'no-store', signal: control.signal,
        headers: { 'X-BrainRing': '1', 'Content-Type': 'application/x-www-form-urlencoded' },
        body: Object.entries(fields).map(([k, v]) => k + '=' + encodeURIComponent(v)).join('&') });
      let data = {}; try { data = await r.json(); } catch (e) { /* empty or HTML error page */ }
      if (r.status === 200 && data && typeof data.token === 'string') this.token = data.token;
      return Object.assign({}, data && typeof data === 'object' ? data : {}, { status: r.status });
    } finally { clearTimeout(deadline); }
  },
  // Owner approval still belongs to this tab when storage is blocked or full.
  // An explicit empty value also masks stale storage after a failed removal.
  pendingProof: undefined,
  proof() {
    if (this.pendingProof !== undefined) return this.pendingProof;
    try { return sessionStorage.getItem(this.pendingKey) || ''; } catch (e) { return ''; }
  },
  setProof(value) {
    this.pendingProof = value;
    try { if (value) sessionStorage.setItem(this.pendingKey, value); else sessionStorage.removeItem(this.pendingKey); }
    catch (e) { /* keep this document's pending request only */ }
  },
  // Returns {done} | {mode:'code'} | {mode:'request', message} | {mode:'waiting', code} | {mode:'offline'}.
  async resume() {
    const proof = this.proof();
    let r;
    try { r = await this.call(proof ? { mode: 'claim', proof } : { mode: 'session' }); } catch (e) { return { mode: 'offline' }; }
    if (r.status === 200 && r.token) { this.setProof(''); return { done: true }; }
    if (r.status === 400 && !r.res && !proof) return { mode: 'code' };
    if (r.res === 'waiting') return { mode: 'waiting', code: r.code };
    if (r.res === 'denied' || r.res === 'expired') { this.setProof(''); return { mode: 'request', message: r.res === 'denied' ? 'Доступ відхилено на телефоні.' : 'Запит більше не діє: минуло 3 хвилини або лампа перезапустилася. Надішліть запит ще раз.' }; }
    if (r.status === 400) this.setProof('');
    if (r.status === 401 || r.status === 400) return { mode: 'request' };
    return { mode: 'offline' };
  },
  async request() {
    let proof = this.proof();
    // The lamp accepts exactly 32 lowercase hex digits (16 bytes, OperatorApi::TokenBytes); anything else is 400.
    if (!/^[0-9a-f]{32}$/.test(proof)) { proof = accessProof(); this.setProof(proof); }
    let r;
    try { r = await this.call({ mode: 'request', proof }); } catch (e) { return { mode: 'request', message: 'Немає зв’язку з лампою. Перевірте Wi‑Fi і спробуйте ще раз.' }; }
    if (r.res === 'waiting') return { mode: 'waiting', code: r.code };
    this.setProof('');
    if (r.status === 429) return { mode: 'request', message: 'Забагато запитів. Спершу дайте відповідь на попередні на телефоні.' };
    if (r.res === 'denied') return { mode: 'request', message: 'Доступ відхилено на телефоні.' };
    return { mode: 'request', message: 'Лампа не прийняла запит. Спробуйте ще раз.' };
  },
  async code(digits) {
    let r;
    try { r = await this.call({ code: digits }); } catch (e) { return { message: 'Немає зв’язку з лампою.' }; }
    if (r.status === 200 && r.token) return { done: true };
    return { message: r.status === 429 ? 'Забагато спроб. Зачекайте хвилину.' : 'Код не підходить. Перевірте його в застосунку BrainRing.' };
  }
};
// The classic controller API (button check and in-place continuation). It authorizes by
// a session token, which the lamp issues for this browser's cookie.
const Classic = {
  cid: requestIdentity().slice(0, 16), n: 0,
  async call(method, path, fields) {
    if (!Access.token) await Access.resume();
    const controller = new AbortController(), deadline = setTimeout(() => controller.abort(), 5000);
    try {
      const send = () => fetch('/arena/api/v2/' + path, { method, credentials: 'same-origin', cache: 'no-store', signal: controller.signal,
        headers: Object.assign({ 'X-BrainRing': '1' }, Access.token ? { 'X-BR-Token': Access.token } : {}, fields ? { 'Content-Type': 'application/x-www-form-urlencoded' } : {}),
        body: fields ? Object.entries(fields).map(([k, v]) => k + '=' + encodeURIComponent(v)).join('&') : undefined });
      let r = await send();
      // A new login may refer to a different lamp boot. Never replay a bound
      // game action with a refreshed credential; re-read the game first.
      if (r.status === 401 && fields?.g === undefined) { Access.token = ''; await Access.resume(); r = await send(); }
      const data = await r.json();
      return Object.assign({}, data, { status: r.status });
    } finally { clearTimeout(deadline); }
  },
  state() { return this.call('GET', 'state'); },
  cmd(op) { return this.call('POST', 'cmd', { cid: this.cid, n: ++this.n, op }); }
};
// F11 fills the screen without telling the page. Then no browser bar takes height, so
// the window is the size of the screen and scales the same both ways at any zoom.
function fillsScreen(w) {
  const s = w.screen, near = (a, b, d) => Math.abs(a - b) <= d;
  return s.width > 0 && s.height > 0 && (near(w.innerWidth, s.width, 4) && near(w.innerHeight, s.height, 4) ||
    w.outerWidth >= s.width - 4 && w.outerHeight >= s.height - 4 && near(w.outerWidth / w.innerWidth, w.outerHeight / w.innerHeight, .008));
}
function sleep(ms) { return new Promise(r => setTimeout(r, ms)); }
// The same competition ranking as the controller, including ties (1, 2, 2, 4).
function rankedTeams(teams) {
  let place = 0;
  return teams.filter(t => t && t.active !== false).sort((a, b) => b.score - a.score).map((t, i, sorted) => {
    if (!i || sorted[i - 1].score !== t.score) place = i + 1;
    return { ...t, place };
  });
}
// Old lamps omit the cue. Reject zero, fractions and strings instead of
// interpreting malformed identities as real commands.
function showCueId(stage) {
  const id = stage?.cueId;
  return Number.isInteger(id) && id > 0 && id <= 0xffffffff ? id : null;
}
function el(tag, attrs, ...children) {
  const e = document.createElement(tag);
  for (const [k, v] of Object.entries(attrs || {})) {
    if (v === undefined || v === null || v === false) continue;
    if (k === 'class') e.className = v;
    else if (k === 'style' && typeof v === 'object') { for (const [sk, sv] of Object.entries(v)) if (sk.startsWith('--')) e.style.setProperty(sk, sv); else e.style[sk] = sv; }
    else if (k.startsWith('on')) e.addEventListener(k.slice(2), v);
    else if (k === 'value') e.value = v;
    else if (v === true) e.setAttribute(k, '');
    else e.setAttribute(k, v);
  }
  for (const c of children.flat()) if (c !== null && c !== undefined && c !== false) e.append(c instanceof Node ? c : String(c));
  return e;
}
function toast(text, ms, kind) {
  let box = document.getElementById('toasts');
  if (!box) { box = el('div', { id: 'toasts', 'aria-live': 'polite' }); document.body.append(box); }
  // The same message twice in a row restarts its timer instead of stacking.
  const last = box.lastElementChild;
  if (last && last.textContent === text) { clearTimeout(last._t); last._t = setTimeout(() => last.remove(), ms || 2600); return; }
  const t = el('div', { class: 'toast' + (kind ? ' ' + kind : ''), role: 'status' }, text);
  box.append(t); while (box.children.length > 2) box.firstChild.remove();
  t._t = setTimeout(() => t.remove(), ms || 2600);
}
// In-page dialog instead of confirm()/alert(): same look everywhere, works in the
// Android app, Escape cancels, a click outside does not close it by accident.
function ask(title, text, okLabel, opts) {
  opts = opts || {};
  return new Promise(done => {
    const prev = document.activeElement, prevKey = prev?.dataset?.focus;
    const close = v => {
      m.remove(); document.removeEventListener('keydown', key, true);
      // The screen behind may have been rebuilt meanwhile: find the same control.
      const back = prev?.isConnected ? prev : prevKey && [...document.querySelectorAll('[data-focus]')].find(e => e.dataset.focus === prevKey);
      if (back && back.focus) back.focus();
      done(v);
    };
    const key = e => {
      if ([...document.querySelectorAll('.modal')].pop() !== m) return;
      if (e.key === 'Escape') { e.preventDefault(); e.stopPropagation(); close(false); }
      else if (e.key === 'Tab') {
        const controls = [...m.querySelectorAll('button:not([disabled]),input:not([disabled]),select:not([disabled]),a[href]')];
        const at = controls.indexOf(document.activeElement); e.preventDefault(); e.stopPropagation();
        controls[(at + (e.shiftKey ? -1 : 1) + controls.length) % controls.length].focus();
      }
    };
    const ok = el('button', { class: opts.danger ? 'bad' : 'primary',
      onclick: () => { if (!opts.validate || opts.validate()) close(true); } }, okLabel || 'Гаразд');
    const cancel = opts.alert ? null : el('button', { class: 'ghost', onclick: () => close(false) }, opts.cancel || 'Скасувати');
    const m = el('div', { class: 'modal', role: 'dialog', 'aria-modal': 'true', 'aria-label': title }, el('div', {},
      el('h2', {}, title), text ? el('p', {}, text) : null,
      el('div', { class: 'row' }, cancel, ok)));
    m.addEventListener('dismiss', () => close(false), { once: true });
    document.body.append(m); document.addEventListener('keydown', key, true); (opts.focus || (opts.danger && cancel ? cancel : ok)).focus();
  });
}
function notify(title, text) { return ask(title, text, 'Зрозуміло', { alert: true }); }
function fmtTime(ms) { const s = Math.ceil(ms / 1000); return s >= 60 ? `${Math.floor(s / 60)}:${String(s % 60).padStart(2, '0')}` : String(s); }
const ERR = {
  timer_unsaved: 'Залишок часу ще не збережено. Залиште гру на паузі й перевірте повідомлення над грою.',
  source_unavailable: 'Рахунок не змінився. Перевірте вільне місце й оригінал гри в розділі «Ігри». Інша версія не підійде.',
  stale: 'Стан змінився (інший оператор або кнопка вже діяли). Дія не виконана.',
  bad_phase: 'Зараз ця дія недоступна.', paused: 'Гра на паузі.', not_running: 'Сценарій не запущено.',
  locked: 'Зараз ця дія недоступна: її вже виконано або скасовано.', limit: 'Ліміт досягнуто.', bad_arg: 'Невірні дані.', funds: 'Недостатньо балів.', waiting: 'Очікування дії гравців.', bad_request: 'Невірний запит.', forbidden: 'Заборонено.', storage: 'Помилка сховища лампи.', conflict: 'Сценарій змінено на іншому пристрої.', invalid: 'Сценарій не пройшов перевірку.', tie: 'Нічия: оберіть команду.',
  other_mode_active: 'На лампі триває інша гра. Дочекайтеся її завершення.',
  network: 'Немає зв\'язку з лампою.', busy: 'Лампа зайнята, повторіть.', unauthorized: 'Цей комп\'ютер не авторизовано.', upload_conflict: 'Завантаження перервано або замінено іншою спробою. Чернетка збережена — повторіть збереження.'
};
const WHY = {
  other_mode: 'На лампі зараз інший режим. Завершіть його й повторіть.',
  buttons: 'Кількість команд змінює прив’язані кнопки. Перевірте кнопки в застосунку BrainRing.'
};
function explain(r) { return (r && (r.message || WHY[r.why] || ERR[r.err])) || (r && r.err) || 'Помилка'; }

// Media live only on computers (IndexedDB by SHA-256). The controller never
// stores them; it only passes a missing file from one computer to another (Relay).
const Media = {
  db: null,
  opening: null,
  open() {
    if (this.db) return Promise.resolve(this.db);
    if (this.opening) return this.opening;
    this.opening = new Promise((ok, fail) => {
      const r = indexedDB.open('brainring-media', 1);
      r.onupgradeneeded = () => r.result.createObjectStore('files');
      r.onsuccess = () => { this.db = r.result; this.db.onversionchange = () => { this.db.close(); this.db = null; }; ok(this.db); };
      r.onerror = () => fail(r.error);
      r.onblocked = () => fail(Error('Закрийте старі вкладки BrainRing й повторіть відкриття медіасховища.'));
    }).finally(() => { this.opening = null; });
    return this.opening;
  },
  async put(blob, alias = true, accept) {
    const hash = await hashBlob(blob);
    if (accept && !accept(hash)) return null;
    const db = await this.open();
    await new Promise((ok, fail) => {
      const t = db.transaction('files', 'readwrite'), files = t.objectStore('files');
      // Avoid rewriting large videos on repeat imports. A new MIME type may
      // repair a generic archive entry. Read and write in the same transaction.
      const current = files.get(hash);
      current.onsuccess = () => {
        const prior = current.result;
        if (!(prior instanceof Blob) || prior.size !== blob.size || prior.type !== blob.type) files.put(blob, hash);
      };
      const name = this.filename(blob.name); if (alias && name) files.put({ sha256: hash }, 'name:' + name);
      t.oncomplete = ok; t.onerror = t.onabort = () => fail(t.error || Error('Локальне сховище недоступне'));
    });
    return hash;
  },
  async get(hash) {
    if (!hash) return null;
    const db = await this.open();
    return new Promise(ok => { const t = db.transaction('files').objectStore('files').get(hash); t.onsuccess = () => ok(t.result || null); t.onerror = () => ok(null); });
  },
  // A small copy from the lamp stands in until the original arrives. It has
  // its own key: only the original answers for the digest itself.
  async best(m) {
    const original = await this.resolve(m).catch(() => null);
    if (original || !m.sha256) return original;
    const copy = await this.get('copy:' + m.sha256).catch(() => null);
    if (!(copy instanceof Blob) || !copy.size) return null;
    Relay.get(m, true);
    return copy;
  },
  async keep(key, blob) {
    const db = await this.open();
    await new Promise((ok, fail) => { const t = db.transaction('files', 'readwrite'); t.objectStore('files').put(blob, key); t.oncomplete = ok; t.onerror = t.onabort = () => fail(t.error); });
  },
  async url(m) {
    const blob = await this.best(m).catch(() => null);
    if (blob) return URL.createObjectURL(blob);
    return null;
  },
  filename(value) {
    if (typeof value !== 'string') return '';
    const name = value.replace(/\\/g, '/').split('/').pop().split(/[?#]/)[0];
    return name && name !== '.' && name !== '..' && name.length <= 260 ? name : '';
  },
  async resolve(m) {
    // A declared digest must match exactly. Filename aliases are only for
    // hand-authored packages whose original file hash is not known yet.
    if (m.sha256) return this.get(m.sha256);
    const name = this.filename(m.src); if (!name) return null;
    const alias = await this.get('name:' + name);
    return alias && typeof alias.sha256 === 'string' ? this.get(alias.sha256) : null;
  },
  async text(m) {
    const blob = await this.best(m);
    if (!blob) return null;
    if (blob.size > 1024 * 1024) throw Error('Текстовий медіафайл більший за 1 МБ');
    return blob.text();
  }
};
function gameMediaRefs(pkg) {
  const refs = [];
  for (const b of pkg.blocks || []) for (const q of b.questions || []) for (const m of q.media || []) refs.push(m);
  for (const key of ['logo', 'intro']) if (pkg[key] && typeof pkg[key] === 'object') refs.push(pkg[key]);
  for (const t of pkg.teams || []) {
    if (!t || typeof t !== 'object') continue;
    for (const ref of [t.photo, t.video, t.mentor?.photo]) if (ref && typeof ref === 'object') refs.push(ref);
    for (const member of t.members || []) if (member?.photo && typeof member.photo === 'object') refs.push(member.photo);
  }
  for (const prize of pkg.final?.prizes || []) if (prize?.image && typeof prize.image === 'object') refs.push(prize.image);
  return refs;
}
const mediaPath = m => String(m.src || '').replace(/\\/g, '/').replace(/^\.\//, '').replace(/^media\//i, '');
function mediaNames(pkg) {
  const names = new Map();
  for (const m of gameMediaRefs(pkg)) {
    const name = Media.filename(m.src), path = mediaPath(m);
    if (name) names.set(name, names.has(name) && names.get(name) !== path ? null : path);
  }
  return names;
}
function requireUniqueMedia(pkg) {
  const names = mediaNames(pkg);
  for (const m of gameMediaRefs(pkg)) if (!m.sha256 && names.get(Media.filename(m.src)) === null)
    throw Error(`Кілька різних файлів мають однакову назву. Додайте «${m.src}» до гри або вкажіть його sha256.`);
}
// Archive preparation is local: a projector never uploads a scenario or
// requests private lamp data. Only the referenced files belong on this screen.
async function prepareArchive(file, publicOnly) {
  const entries = await BRZip.read(file);
  const main = BRZip.gameEntry(entries);
  if (!main) {
    // A plain ZIP of media also works on older projectors. New exports
    // encode only an expected digest and a type, never the original name.
    const roots = new Set(), files = [];
    for (const entry of entries) {
      const match = !entry.dir && entry.name.match(/^((?:[^/]+\/)*?)media\/(.+)$/i);
      if (!match) continue;
      roots.add(match[1]);
      const digest = /^([a-f0-9]{64})\.[a-z0-9]+$/i.exec(match[2])?.[1].toLowerCase();
      files.push({ entry, digest, alias: !digest && !match[2].includes('/') });
    }
    if (roots.size !== 1) throw Error('Виберіть архів гри або ZIP з однією папкою media.');
    return { files };
  }
  const pkg = BRPack.parse(await (await main.blob()).text());
  if (BROriginal.isOriginal(pkg)) return { files: BROriginal.archiveMedia(pkg, entries, main) };
  if (pkg.format !== BRPack.FORMAT || BRPack.validate(pkg).errors.length) throw Error('Перевірте файл гри на пульті.');
  const base = main.name.slice(0, main.name.lastIndexOf('/') + 1);
  const refs = gameMediaRefs(pkg).filter(m => !publicOnly || !m.show || m.show === 'question' || m.show === 'answer');
  const needed = new Set(refs.map(m => m.sha256 || 'name:' + mediaPath(m)));
  const files = [], names = mediaNames(pkg), paths = new Set();
  for (const entry of entries) {
    if (entry.dir || !entry.name.startsWith(base)) continue;
    const path = entry.name.slice(base.length);
    if (!/^media\//i.test(path)) continue;
    const relative = path.slice(6), key = 'name:' + relative, requested = needed.has(key);
    // Distinct folders are unambiguous: the host pins their bytes by digest.
    // Only a unique basename can also become a local loose-file alias.
    if (requested && paths.has(key)) throw Error('В архіві двічі записано той самий шлях медіа.');
    if (requested) paths.add(key);
    files.push({ entry, key, alias: requested && names.get(Media.filename(relative)) === relative });
  }
  return { files, needed };
}
async function prepareMediaFiles(files, progress, publicOnly = false) {
  let added = 0; const failed = [];
  for (const source of Array.from(files || [])) {
    let group;
    try {
      if (source.size > 512 * 1024 * 1024) throw Error('допустимо до 512 МБ на файл');
      group = window.BRZip && /\.(brainring|zip)$/i.test(source.name) ? await prepareArchive(source, publicOnly) : { files: [{ alias: true }] };
    } catch (e) { failed.push(`${source.name}: ${e.message}`); continue; }
    const { files: items, needed } = group;
    let n = 0;
    for (const item of items) {
      if (needed && !needed.size) break;
      if (progress) progress(`Підготовка медіа: ${++n} з ${items.length}…`);
      if (item.error) { failed.push(item.error); continue; }
      const name = item.entry ? item.entry.name.split('/').pop() : source.name;
      try {
        const file = item.entry ? new File([await item.entry.blob()], name, { type: mimeOf(name) }) : source;
        if (!file.size || file.size > 512 * 1024 * 1024) throw Error('допустимо до 512 МБ на файл');
        if (!/^(image|audio|video)\//.test(file.type) && file.type !== 'text/plain' && mimeOf(file.name) === 'application/octet-stream') throw Error('не медіафайл');
        if (file.type === 'text/plain' && file.size > 1024 * 1024) throw Error('текстовий файл більший за 1 МБ');
        // A renamed asset may match by digest. Filter before persisting any
        // bytes, aliases or private filenames on an independent projector.
        const data = publicOnly && !item.alias ? file.slice(0, file.size, file.type) : file;
        const hash = await Media.put(data, item.alias === true, h =>
          item.digest ? h === item.digest : !needed || needed.has(h) || needed.has(item.key));
        if (!hash && item.digest) throw Error('вміст не збігається з контрольним відбитком');
        if (hash) { needed?.delete(hash); needed?.delete(item.key); added++; }
      } catch (e) { failed.push(`${name}: ${e.message || 'немає місця у сховищі'}`); }
    }
    if (needed?.size) failed.push(`Бракує медіафайлів: ${needed.size}. Виберіть повний архів гри.`);
  }
  if (added && BR.channel) BR.channel.postMessage({ media: Date.now() });
  return { added, failed };
}
const MEDIA_TYPES = { jpg: 'image/jpeg', jpeg: 'image/jpeg', png: 'image/png', gif: 'image/gif', webp: 'image/webp',
  svg: 'image/svg+xml', avif: 'image/avif', mp3: 'audio/mpeg', m4a: 'audio/mp4', ogg: 'audio/ogg', wav: 'audio/wav',
  mp4: 'video/mp4', webm: 'video/webm', mov: 'video/quicktime', mkv: 'video/x-matroska', txt: 'text/plain' };
function mimeOf(name) {
  const ext = (String(name).split('.').pop() || '').toLowerCase();
  return Object.prototype.hasOwnProperty.call(MEDIA_TYPES, ext) ? MEDIA_TYPES[ext] : 'application/octet-stream';
}
// crypto.subtle exists only in secure contexts; plain http://lamp uses the JS fallback.
async function sha256(buffer) {
  if (window.crypto && crypto.subtle) {
    const d = await crypto.subtle.digest('SHA-256', buffer);
    return Array.from(new Uint8Array(d)).map(b => b.toString(16).padStart(2, '0')).join('');
  }
  return sha256js(new Uint8Array(buffer));
}
const SHA256_K = new Uint32Array([0x428a2f98,0x71374491,0xb5c0fbcf,0xe9b5dba5,0x3956c25b,0x59f111f1,0x923f82a4,0xab1c5ed5,0xd807aa98,0x12835b01,0x243185be,0x550c7dc3,0x72be5d74,0x80deb1fe,0x9bdc06a7,0xc19bf174,0xe49b69c1,0xefbe4786,0x0fc19dc6,0x240ca1cc,0x2de92c6f,0x4a7484aa,0x5cb0a9dc,0x76f988da,0x983e5152,0xa831c66d,0xb00327c8,0xbf597fc7,0xc6e00bf3,0xd5a79147,0x06ca6351,0x14292967,0x27b70a85,0x2e1b2138,0x4d2c6dfc,0x53380d13,0x650a7354,0x766a0abb,0x81c2c92e,0x92722c85,0xa2bfe8a1,0xa81a664b,0xc24b8b70,0xc76c51a3,0xd192e819,0xd6990624,0xf40e3585,0x106aa070,0x19a4c116,0x1e376c08,0x2748774c,0x34b0bcb5,0x391c0cb3,0x4ed8aa4a,0x5b9cca4f,0x682e6ff3,0x748f82ee,0x78a5636f,0x84c87814,0x8cc70208,0x90befffa,0xa4506ceb,0xbef9a3f7,0xc67178f2]);
class IncrementalSha256 {
  constructor() {
    this.h = new Uint32Array([0x6a09e667,0xbb67ae85,0x3c6ef372,0xa54ff53a,0x510e527f,0x9b05688c,0x1f83d9ab,0x5be0cd19]);
    this.w = new Uint32Array(64); this.tail = new Uint8Array(64); this.used = 0; this.length = 0;
  }
  block(data, offset) {
    const view = new DataView(data.buffer, data.byteOffset + offset, 64), w = this.w, h = this.h;
    const r = (x, n) => (x >>> n) | (x << (32 - n));
    for (let i = 0; i < 16; i++) w[i] = view.getUint32(4 * i);
    for (let i = 16; i < 64; i++) w[i] = (w[i-16] + (r(w[i-15],7) ^ r(w[i-15],18) ^ (w[i-15] >>> 3)) + w[i-7] + (r(w[i-2],17) ^ r(w[i-2],19) ^ (w[i-2] >>> 10))) >>> 0;
    let [a, b, c, d, e, f, g, hh] = h;
    for (let i = 0; i < 64; i++) {
      const t1 = (hh + (r(e,6) ^ r(e,11) ^ r(e,25)) + ((e & f) ^ (~e & g)) + SHA256_K[i] + w[i]) >>> 0;
      const t2 = ((r(a,2) ^ r(a,13) ^ r(a,22)) + ((a & b) ^ (a & c) ^ (b & c))) >>> 0;
      hh = g; g = f; f = e; e = (d + t1) >>> 0; d = c; c = b; b = a; a = (t1 + t2) >>> 0;
    }
    h[0] += a; h[1] += b; h[2] += c; h[3] += d; h[4] += e; h[5] += f; h[6] += g; h[7] += hh;
  }
  update(data) {
    this.length += data.length; let offset = 0;
    if (this.used) {
      const count = Math.min(64 - this.used, data.length);
      this.tail.set(data.subarray(0, count), this.used); this.used += count; offset += count;
      if (this.used === 64) { this.block(this.tail, 0); this.used = 0; }
    }
    while (offset + 64 <= data.length) { this.block(data, offset); offset += 64; }
    if (offset < data.length) { this.tail.set(data.subarray(offset), 0); this.used = data.length - offset; }
    return this;
  }
  digest() {
    const tail = new Uint8Array(this.used < 56 ? 64 : 128); tail.set(this.tail.subarray(0, this.used)); tail[this.used] = 0x80;
    const bits = this.length * 8, view = new DataView(tail.buffer);
    view.setUint32(tail.length - 8, Math.floor(bits / 4294967296)); view.setUint32(tail.length - 4, bits >>> 0);
    for (let offset = 0; offset < tail.length; offset += 64) this.block(tail, offset);
    return Array.from(this.h, n => n.toString(16).padStart(8, '0')).join('');
  }
}
function sha256js(data) { return new IncrementalSha256().update(data).digest(); }
async function hashBlob(blob) {
  if (blob.size <= 4 * 1024 * 1024) return sha256(await blob.arrayBuffer());
  const hash = new IncrementalSha256(), chunk = 256 * 1024;
  for (let offset = 0; offset < blob.size; offset += chunk) {
    hash.update(new Uint8Array(await blob.slice(offset, offset + chunk).arrayBuffer()));
    await sleep(0); // keep controls responsive while hashing a large local video
  }
  return hash.digest();
}
async function saveText(name, text, type) {
  const a = el('a', { href: URL.createObjectURL(new Blob([text], { type: type || 'application/json' })), download: name });
  document.body.append(a); a.click(); setTimeout(() => { URL.revokeObjectURL(a.href); a.remove(); }, 500);
  return true;
}

// The lamp keeps a small copy of each picture (MediaShelf.h). Originals travel
// from the computer that has them to every other one through the lamp's memory
// (MediaRelay.h). The game is loaded once, on one computer.
// This file is both ends: get() copies a missing file into this browser's own
// store, serve() answers other screens while a pult is open here.
const Relay = {
  CHUNK: 16384, MAX: 64 * 1024 * 1024, STALL: 5000,
  jobs: new Map(), blobs: new Map(), quiet: new Map(), off: false, pumping: false, serving: false, restUntil: 0, seq: 0, done: 0,
  screen: window.crypto?.getRandomValues ? crypto.getRandomValues(new Uint32Array(1))[0] : Math.floor(Math.random() * 0xffffffff),
  onfile: null,
  can(m) { return !this.off && !!m && /^[0-9a-f]{64}$/.test(m.sha256 || ''); },
  // Resolves with the verified file once it is here. It may never arrive:
  // callers keep their own fallback on screen. Videos never outrank buttons.
  get(m, background = false) {
    if (!this.can(m)) return Promise.resolve(null);
    background = background || m.type === 'video';
    const now = performance.now();
    let job = this.jobs.get(m.sha256);
    if (!job) {
      job = { sha: m.sha256, kind: m.type, rank: { image: 0, text: 1, audio: 2 }[m.type] ?? 3, name: Media.filename(m.src), background,
        parts: [], offset: 0, total: 0, copied: false, retryAt: 0, pause: 15000, since: 0, seq: ++this.seq, at: now };
      job.promise = new Promise(ok => { job.ok = ok; });
      this.jobs.set(job.sha, job);
    }
    if (!background) {
      // Pictures of the previous question finish later, in the background.
      for (const other of this.jobs.values()) if (other !== job && !other.background && now - other.at > 1000) other.background = true;
      Object.assign(job, { background: false, at: now, seq: ++this.seq, retryAt: 0 });
    }
    this.pump();
    return job.promise;
  },
  late(job) { return job.copied || job.kind === 'video' ? 1 : 0; }, // small copies of everything come first
  pick(now) {
    let best = null;
    for (const job of this.jobs.values()) {
      if (job.retryAt > now) continue;
      if (!best || (best.background - job.background || this.late(best) - this.late(job) || best.rank - job.rank || (job.background ? best.seq - job.seq : job.seq - best.seq)) > 0) best = job;
    }
    return best;
  },
  async pump() {
    if (this.pumping || this.off) return;
    this.pumping = true;
    let wait = 60;
    try {
      while (this.jobs.size) {
        const job = this.pick(performance.now());
        if (!job) { await sleep(500); continue; }
        if (!job.since) {
          // The file may have been added by hand or by another window meanwhile.
          const local = await Media.get(job.sha).catch(() => null);
          if (local instanceof Blob && local.size) { this.finish(job, local); continue; }
          if (!job.copied && job.kind !== 'video') {
            const copy = await this.copy(job).catch(() => null);
            if (copy === 'hold') { await sleep(4000); continue; }
            // Good enough for the screen; the original follows in the background.
            if (copy) { Object.assign(job, { copied: true, background: true, offset: 0, total: 0, waiting: false }); job.ok(copy); this.onfile?.(job.sha); continue; }
          }
          job.since = performance.now(); wait = 60;
        }
        let r;
        try { r = await BR.request('GET', `media?sha=${job.sha}&offset=${job.offset}&r=${this.screen}${job.background ? '&bg=1' : ''}`); }
        catch (e) { job.since = 0; await sleep(1000); continue; }
        if (r.status === 200 && /octet-stream/.test(r.headers.get('Content-Type') || '')) {
          const data = new Uint8Array(await r.arrayBuffer()), total = Number(r.headers.get('X-Total'));
          if (!data.length || !Number.isSafeInteger(total) || total > this.MAX || job.total && total !== job.total ||
              data.length !== Math.min(this.CHUNK, total - job.offset)) { this.restart(job); continue; }
          Object.assign(job, { total, waiting: false, since: performance.now(), pause: 15000 });
          job.parts.push(data); job.offset += data.length; wait = 30;
          if (job.offset === total) await this.verify(job); else this.paint(job);
          continue;
        }
        if (r.status === 202) {
          const reply = await r.json().catch(() => ({}));
          if (reply.hold) { job.since = 0; await sleep(4000); continue; }
          if (performance.now() - job.since > this.STALL) {
            job.waiting = true; job.since = 0;
            job.retryAt = performance.now() + (job.background ? job.pause : 2000);
            if (job.background) job.pause = Math.min(60000, job.pause * 2);
            this.paint(job); continue;
          }
          await sleep(wait); wait = Math.min(700, wait * 1.4);
          continue;
        }
        if (r.status === 503) { await sleep(400); continue; }
        // An older lamp or the Bluetooth link: files are added by hand there.
        this.off = true;
        for (const other of this.jobs.values()) { this.paint(other); other.ok(null); }
        this.jobs.clear();
      }
    } finally { this.pumping = false; }
  },
  async copy(job) {
    const kept = await Media.get('copy:' + job.sha).catch(() => null);
    if (kept instanceof Blob && kept.size) return kept;
    const bg = job.background ? '&bg=1' : '';
    const info = await BR.patient(() => BR.json('GET', `media-copy?sha=${job.sha}${bg}`));
    if (info.status === 202) return 'hold';
    if (info.status !== 200 || !(info.size > 0) || info.size > 2 * 1024 * 1024) return null;
    const parts = [];
    for (let at = 0; at < info.size;) {
      const r = await BR.patient(() => BR.request('GET', `media?copy=1&sha=${job.sha}&offset=${at}${bg}`));
      if (r.status === 202) return 'hold';
      if (r.status !== 200) return null;
      const data = new Uint8Array(await r.arrayBuffer()); if (!data.length) return null;
      parts.push(data); at += data.length; Object.assign(job, { offset: at, total: info.size, waiting: false }); this.paint(job);
    }
    const blob = new Blob(parts, { type: job.kind === 'text' ? 'text/plain' : job.kind === 'audio' && job.name ? mimeOf(job.name) : '' });
    Object.assign(job, { offset: 0, total: 0 });
    if ((await hashBlob(blob)).slice(0, 32) !== info.digest) return null;
    await Media.keep('copy:' + job.sha, blob).catch(() => {});
    if (BR.channel) BR.channel.postMessage({ media: Date.now() });
    return blob;
  },
  // Swap the small copy on screen for the original without a blank moment.
  upgrade(job, blob) {
    if (!job.copied || job.kind !== 'image') return;
    for (const node of document.querySelectorAll(`img[data-media="${job.sha}"]`)) {
      const url = URL.createObjectURL(blob), next = new Image();
      next.onload = () => { node.src = url; }; next.src = url;
    }
  },
  restart(job) { Object.assign(job, { parts: [], offset: 0, total: 0, since: 0, retryAt: performance.now() + 8000 }); },
  async verify(job) {
    let type = job.name ? mimeOf(job.name) : ''; if (type === 'application/octet-stream') type = job.kind === 'text' ? 'text/plain' : '';
    const blob = new Blob(job.parts, { type });
    if (await hashBlob(blob) !== job.sha) { this.restart(job); return; }
    // A full or blocked store still shows the picture until the page closes.
    await Media.put(blob, false).catch(() => {});
    this.finish(job, blob);
    if (BR.channel) BR.channel.postMessage({ media: Date.now() });
  },
  finish(job, blob) {
    this.jobs.delete(job.sha); job.parts = []; this.done++;
    job.ok(blob); this.upgrade(job, blob); this.onfile?.(job.sha);
  },
  // Placeholders carry data-relay=<digest>; their text follows the copy.
  label(sha) {
    const job = this.jobs.get(sha);
    if (!job || this.off || job.copied) return '';
    if (job.waiting) return 'Чекаємо на файл. Відкрийте пульт на комп’ютері, де завантажено гру.';
    return job.total ? `Завантажуємо: ${Math.floor(100 * job.offset / job.total)}%` : 'Завантажуємо…';
  },
  paint(job) {
    for (const node of document.querySelectorAll(`[data-relay="${job.sha}"]`)) node.textContent = this.label(job.sha) || 'Медіафайл не підготовлено на цьому пристрої';
  },
  async local(sha) {
    let blob = this.blobs.get(sha);
    if (!blob) {
      blob = await Media.get(sha).catch(() => null);
      if (!(blob instanceof Blob) || !blob.size || blob.size > this.MAX) return null;
      this.blobs.set(sha, blob); if (this.blobs.size > 6) this.blobs.delete(this.blobs.keys().next().value);
    }
    return blob;
  },
  // Called when the state poll says that some screen lacks a picture.
  async serve() {
    if (this.serving || this.off || performance.now() < this.restUntil) return;
    this.serving = true;
    let sentAt = 0;
    try {
      for (;;) {
        const list = await BR.json('GET', 'media-wants');
        if (list.status !== 200 || !Array.isArray(list.wants)) break;
        let sent = 0;
        for (const want of list.wants) {
          if (this.jobs.has(want.sha) || this.quiet.get(want.sha) > performance.now()) continue;
          const blob = await this.local(want.sha); if (!blob) continue;
          for (let offset = want.offset; offset < Math.min(want.end, blob.size); offset += this.CHUNK) {
            const part = await blob.slice(offset, offset + this.CHUNK).arrayBuffer();
            const r = await BR.json('PUT', `media?sha=${want.sha}&offset=${offset}&total=${blob.size}`, part);
            if (!r.ok) break;
            // Another computer is already sending this file: leave it to that one.
            if (!r.stored) { this.quiet.set(want.sha, performance.now() + 600 + Math.random() * 900); break; }
            ++sent; if (list.slow) await sleep(80);
          }
        }
        if (sent) { sentAt = performance.now(); continue; }
        if (performance.now() - sentAt > 1200) break;
        await sleep(50);
      }
    } catch (e) { /* the next state poll asks again */ }
    finally { this.serving = false; if (!sentAt) this.restUntil = performance.now() + 1000; if (this.quiet.size > 64) this.quiet.clear(); }
  }
};
